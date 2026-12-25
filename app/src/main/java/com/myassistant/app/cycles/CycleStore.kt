package com.myassistant.app.cycles

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.DayOfWeek

/** One streak: what the user named it and wants from it. [remindAt] is minutes after midnight; null = no reminder. */
data class Cycle(
    val id: Long,
    val title: String,
    val notes: String = "",
    val remindAt: Int? = null,
    /** How many times in all the user wants to reach. Reaching it stops nothing. */
    val target: Int? = null,
    /** The last reminder shown, and one put off: until when, and for which date. */
    val shownAt: Long = 0,
    val snoozeAt: Long? = null,
    val snoozeDue: Long? = null,
    /** The reminder's own time on the days of [CycleRule.must]; null = [remindAt] there too. */
    val mustAt: Int? = null,
)

/** A streak with its whole history and where it stands. */
data class CycleInfo(val cycle: Cycle, val rules: List<CycleRule>, val events: List<CycleEvent>, val state: CycleState) {
    val token get() = CycleToken(cycle.id, state.due, state.rule.id)
}

/** The date a button was drawn for. An old notification, or one tapped after the page, no longer matches and does nothing. */
data class CycleToken(val id: Long, val due: Long, val rule: Long) {
    /** For the action of a notification's button: each date has its own, so Android never hands an old button a new date. */
    val key get() = "$id:$due:$rule"

    companion object {
        fun of(key: String): CycleToken? = key.split(':').map { it.toLongOrNull() ?: return null }.takeIf { it.size == 3 }?.let { (id, due, rule) -> CycleToken(id, due, rule) }
    }
}

enum class CycleOutcome { SAVED, /** The date changed or was already settled. */ STALE, /** Deleted. */ GONE }

/**
 * Streaks, kept on the phone. What happened is stored; counts and dates are worked out from it ([CycleMath]).
 * Every change checks and writes in one transaction. Blocking: use from IO.
 */
class CycleStore(ctx: Context) : SQLiteOpenHelper(ctx, "cycles.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE cycles (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '', remind_at INTEGER, " +
                "target INTEGER, created INTEGER NOT NULL, shown_at INTEGER NOT NULL DEFAULT 0, snooze_at INTEGER, snooze_due INTEGER, must_at INTEGER)",
        )
        db.execSQL(
            "CREATE TABLE cycle_rules (id INTEGER PRIMARY KEY AUTOINCREMENT, cycle_id INTEGER NOT NULL, from_day INTEGER NOT NULL, kind TEXT NOT NULL, " +
                "every INTEGER NOT NULL, weekdays TEXT NOT NULL DEFAULT '', fixed INTEGER NOT NULL, start INTEGER NOT NULL, grace INTEGER NOT NULL, at INTEGER NOT NULL, " +
                "must TEXT NOT NULL DEFAULT '')",
        )
        db.execSQL(
            "CREATE TABLE cycle_events (id INTEGER PRIMARY KEY AUTOINCREMENT, cycle_id INTEGER NOT NULL, day INTEGER NOT NULL, kind TEXT NOT NULL, " +
                "due INTEGER, at INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX cycle_rules_of ON cycle_rules(cycle_id)")
        db.execSQL("CREATE INDEX cycle_events_of ON cycle_events(cycle_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 2: days a streak must also be done on. The ones already there have none, so nothing in them changes.
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE cycle_rules ADD COLUMN must TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE cycles ADD COLUMN must_at INTEGER")
        }
    }

    // ---------- reading ----------

    private fun Cursor.long(i: Int) = if (isNull(i)) null else getLong(i)

    private fun <T> rows(sql: String, id: Long?, column: String, order: String, read: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql + (if (id == null) "" else " WHERE $column = ?") + order, id?.let { arrayOf(it.toString()) })
            .use { c -> buildList { while (c.moveToNext()) add(read(c)) } }

    private fun load(id: Long?, today: Long): List<CycleInfo> {
        val rules = rows("SELECT cycle_id, id, from_day, kind, every, weekdays, fixed, start, grace, at, must FROM cycle_rules", id, "cycle_id", " ORDER BY id") { c ->
            c.getLong(0) to CycleRule(
                CycleKind.of(c.getString(3)), c.getInt(4), days(c.getString(5)), c.getInt(6) == 1, c.getLong(7), c.getInt(8), c.getLong(2), c.getLong(9), c.getLong(1), days(c.getString(10)),
            )
        }.groupBy({ it.first }, { it.second })
        val events = rows("SELECT cycle_id, id, day, kind, due, at FROM cycle_events", id, "cycle_id", " ORDER BY day, at") { c ->
            CycleEventKind.of(c.getString(3))?.let { c.getLong(0) to CycleEvent(c.getLong(1), c.getLong(2), it, c.long(4), c.getLong(5)) }
        }.filterNotNull().groupBy({ it.first }, { it.second })
        return rows("SELECT id, title, notes, remind_at, target, shown_at, snooze_at, snooze_due, must_at FROM cycles", id, "id", " ORDER BY id") { c ->
            Cycle(c.getLong(0), c.getString(1), c.getString(2), c.long(3)?.toInt(), c.long(4)?.toInt(), c.getLong(5), c.long(6), c.long(7), c.long(8)?.toInt())
        }.mapNotNull { cycle ->
            val r = rules[cycle.id] ?: return@mapNotNull null
            val e = events[cycle.id].orEmpty()
            CycleInfo(cycle, r, e, CycleMath.state(r, e, today))
        }
    }

    fun all(today: Long): List<CycleInfo> = load(null, today)
    fun get(id: Long, today: Long): CycleInfo? = load(id, today).firstOrNull()

    /** Just the names, for telling whether a message is about one of them. */
    fun titles(): List<String> = rows("SELECT title FROM cycles", null, "id", " ORDER BY id") { it.getString(0) }

    // ---------- writing ----------

    private fun <T> write(block: SQLiteDatabase.() -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        return try { db.block().also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }

    private fun values(c: Cycle) = ContentValues().apply {
        put("title", c.title.trim()); put("notes", c.notes.trim()); put("remind_at", c.remindAt); put("target", c.target); put("must_at", c.mustAt)
    }

    private fun SQLiteDatabase.addRule(id: Long, r: CycleRule, from: Long, now: Long) {
        insertOrThrow("cycle_rules", null, ContentValues().apply {
            put("cycle_id", id); put("from_day", from); put("kind", r.kind.key); put("every", r.every)
            put("weekdays", r.weekdays.sorted().joinToString(",") { it.value.toString() }); put("fixed", if (r.fixed) 1 else 0)
            put("start", r.start); put("grace", r.grace); put("at", now); put("must", r.must.sorted().joinToString(",") { it.value.toString() })
        })
    }

    private fun SQLiteDatabase.addEvent(id: Long, day: Long, kind: CycleEventKind, due: Long?, now: Long) {
        insertOrThrow("cycle_events", null, ContentValues().apply {
            put("cycle_id", id); put("day", day); put("kind", kind.key); put("due", due); put("at", now)
        })
    }

    /** After a corrected record, the later ones may have been for other dates. */
    private fun SQLiteDatabase.relink(id: Long, today: Long) {
        val info = get(id, today) ?: return
        val dues = CycleMath.run(info.rules, info.events, today).dues
        for (e in info.events) if (e.id in dues && dues[e.id] != e.due) {
            update("cycle_events", ContentValues().apply { put("due", dues[e.id]) }, "id = ?", arrayOf(e.id.toString()))
        }
    }

    /** A reminder time that has already passed today isn't shown the moment it is saved. */
    fun add(c: Cycle, rule: CycleRule, today: Long, now: Long): Long = write {
        val id = insertOrThrow("cycles", null, values(c).apply { put("created", now); put("shown_at", now) })
        addRule(id, rule, minOf(today, rule.start), now)
        id
    }.also { changed() }

    /** [rule] null keeps the schedule; otherwise it holds from [today] on. */
    fun update(c: Cycle, rule: CycleRule?, today: Long, now: Long): CycleOutcome = write {
        val before = get(c.id, today) ?: return@write CycleOutcome.GONE
        val v = values(c)
        if (rule != null || before.cycle.remindAt != c.remindAt || before.cycle.mustAt != c.mustAt) { v.put("shown_at", now); v.put("snooze_at", null as Long?); v.put("snooze_due", null as Long?) }
        update("cycles", v, "id = ?", arrayOf(c.id.toString()))
        if (rule != null) addRule(c.id, rule, today, now)
        CycleOutcome.SAVED
    }.also { if (it == CycleOutcome.SAVED) changed() }

    /**
     * Done or skipped, for the date the user was looking at. [early]: may be ahead of it. Only the page allows that, after
     * showing what it changes; a notification can be ahead of its date only when the phone's clock went back.
     */
    fun settle(t: CycleToken, kind: CycleEventKind, today: Long, now: Long, early: Boolean = true): CycleOutcome = write {
        val info = get(t.id, today) ?: return@write CycleOutcome.GONE
        if (info.token != t || info.state.paused || (!early && t.due > today) || (kind == CycleEventKind.DONE && !info.state.canDo)) return@write CycleOutcome.STALE
        addEvent(t.id, today, kind, t.due, now)
        relink(t.id, today) // ahead of a must day it isn't for that one
        clearSnooze(t.id)
        CycleOutcome.SAVED
    }.also { if (it == CycleOutcome.SAVED) changed() }

    fun pause(id: Long, today: Long, now: Long): CycleOutcome = write {
        val info = get(id, today) ?: return@write CycleOutcome.GONE
        if (info.state.paused) return@write CycleOutcome.STALE
        addEvent(id, today, CycleEventKind.PAUSE, null, now)
        clearSnooze(id)
        CycleOutcome.SAVED
    }.also { if (it == CycleOutcome.SAVED) changed() }

    /** [due]: the first date to ask for again. */
    fun resume(id: Long, due: Long, today: Long, now: Long): CycleOutcome = write {
        val info = get(id, today) ?: return@write CycleOutcome.GONE
        if (!info.state.paused) return@write CycleOutcome.STALE
        addEvent(id, today, CycleEventKind.RESUME, due, now)
        update("cycles", ContentValues().apply { put("shown_at", now) }, "id = ?", arrayOf(id.toString()))
        CycleOutcome.SAVED
    }.also { if (it == CycleOutcome.SAVED) changed() }

    /** Changes the record itself: a day added, moved or taken out ([CycleEdits] says what may be). */
    fun correct(id: Long, edit: CycleEdit, today: Long, now: Long): CycleOutcome = write {
        val info = get(id, today) ?: return@write CycleOutcome.GONE
        if (CycleEdits.apply(info.events, edit, today) == null) return@write CycleOutcome.STALE
        when (edit) {
            is CycleEdit.Add -> addEvent(id, edit.day, CycleEventKind.DONE, null, now)
            is CycleEdit.Move -> update("cycle_events", ContentValues().apply { put("day", edit.day) }, "id = ? AND cycle_id = ?", arrayOf(edit.event.toString(), id.toString()))
            is CycleEdit.Remove -> delete("cycle_events", "id = ? AND cycle_id = ?", arrayOf(edit.event.toString(), id.toString()))
        }
        relink(id, today)
        CycleOutcome.SAVED
    }.also { if (it == CycleOutcome.SAVED) changed() }

    /** The streak and its whole record. */
    fun delete(id: Long) {
        write {
            for (t in listOf("cycle_events", "cycle_rules")) delete(t, "cycle_id = ?", arrayOf(id.toString()))
            delete("cycles", "id = ?", arrayOf(id.toString()))
        }
        changed()
    }

    // ---------- reminders (none of these change what a page shows) ----------

    private fun SQLiteDatabase.clearSnooze(id: Long) =
        update("cycles", ContentValues().apply { put("snooze_at", null as Long?); put("snooze_due", null as Long?) }, "id = ?", arrayOf(id.toString()))

    /** The phone's clock was ahead and went back: what was shown "later" must not keep the coming reminders quiet. */
    fun forgetFuture(now: Long) {
        writableDatabase.update("cycles", ContentValues().apply { put("shown_at", now) }, "shown_at > ?", arrayOf(now.toString()))
    }

    fun snooze(t: CycleToken, until: Long, today: Long): CycleOutcome = write {
        val info = get(t.id, today) ?: return@write CycleOutcome.GONE
        if (info.token != t || info.state.paused || t.due > today) return@write CycleOutcome.STALE
        update("cycles", ContentValues().apply { put("snooze_at", until); put("snooze_due", t.due) }, "id = ?", arrayOf(t.id.toString()))
        CycleOutcome.SAVED
    }

    /** True for only one caller per reminder, so an alarm and Nova's start-up can't both show it. */
    fun claim(id: Long, at: Long): Boolean = write {
        val mine = update("cycles", ContentValues().apply { put("shown_at", at) }, "id = ? AND shown_at < ?", arrayOf(id.toString(), at.toString())) > 0
        if (mine) clearSnooze(id)
        mine
    }

    companion object {
        private val _changes = MutableStateFlow(0)
        /** Moves on every change, from the page, a notification or the chat, so an open page shows it. */
        val changes: StateFlow<Int> = _changes.asStateFlow()
        private fun changed() = _changes.update { it + 1 }

        private fun days(s: String): Set<DayOfWeek> = s.split(',').mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 1..7 }?.let(DayOfWeek::of) }.toSet()

        @Volatile private var instance: CycleStore? = null
        fun get(ctx: Context) = instance ?: synchronized(this) { instance ?: CycleStore(ctx.applicationContext).also { instance = it } }
    }
}

/** A correction to the record. */
sealed interface CycleEdit {
    data class Add(val day: Long) : CycleEdit
    data class Move(val event: Long, val day: Long) : CycleEdit
    data class Remove(val event: Long) : CycleEdit
}

object CycleEdits {
    /** The record after [edit], or null if it can't be: a day still to come, one already recorded, or an entry that is gone. */
    fun apply(events: List<CycleEvent>, edit: CycleEdit, today: Long): List<CycleEvent>? {
        fun free(day: Long, except: Long = -1) = day <= today && events.none { it.id != except && it.kind == CycleEventKind.DONE && it.day == day }
        fun entry(id: Long) = events.firstOrNull { it.id == id && (it.kind == CycleEventKind.DONE || it.kind == CycleEventKind.SKIP) }
        return when (edit) {
            is CycleEdit.Add -> if (free(edit.day)) events + CycleEvent(Long.MAX_VALUE, edit.day, CycleEventKind.DONE) else null
            // A skipped time from before can be taken out, not moved: that would skip another date.
            is CycleEdit.Move -> entry(edit.event)?.takeIf { it.kind == CycleEventKind.DONE && free(edit.day, it.id) }?.let { e -> events.map { if (it.id == e.id) it.copy(day = edit.day) else it } }
            is CycleEdit.Remove -> entry(edit.event)?.let { e -> events.filter { it.id != e.id } }
        }
    }
}
