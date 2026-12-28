package com.myassistant.app.prayer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import com.myassistant.app.AssistantApp
import com.myassistant.app.core.Notices
import com.myassistant.app.core.wakeAt
import com.myassistant.app.places.PlaceTracker
import com.myassistant.app.streaks.HabitRow
import com.myassistant.app.streaks.Streak
import com.myassistant.app.streaks.StreakMath
import com.myassistant.app.update.Reporter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** How a prayer went. */
object PrayerStatus {
    const val ON_TIME = "on_time"   // confirmed within its time
    const val MOSQUE = "mosque"     // was at a saved mosque at prayer time
    const val LATE = "late"         // confirmed after its time ended
    const val UNSURE = "unsure"     // lock ended by itself, no confirmation
    fun ar(s: String?) = when (s) {
        ON_TIME -> "في وقتها"; MOSQUE -> "في الجامع"; LATE -> "متأخرة"; UNSURE -> "مش متأكد"; else -> "لسه"
    }
}

/** Log of prayers + habits (kept on the phone, no screen — Nova reads it). Blocking. */
class HabitStore private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "habits.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE prayers (day TEXT NOT NULL, prayer TEXT NOT NULL, status TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY(day, prayer))")
        db.execSQL("CREATE TABLE habits (id INTEGER PRIMARY KEY AUTOINCREMENT, habit TEXT NOT NULL, amount REAL NOT NULL, unit TEXT, at INTEGER NOT NULL, note TEXT)")
        db.execSQL("CREATE INDEX habits_at ON habits(at)")
        createStreaks(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createStreaks(db)
    }

    /** Daily goals, and the days (epoch days) each was reached. */
    private fun createStreaks(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE streaks (habit TEXT PRIMARY KEY, title TEXT NOT NULL, goal REAL NOT NULL, unit TEXT NOT NULL, created INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE streak_days (habit TEXT NOT NULL, day INTEGER NOT NULL, PRIMARY KEY(habit, day))")
    }

    @Synchronized // two at once (the lock screen and a mosque stay) must not undo each other
    fun mark(day: String, p: Prayer, status: String, at: Long = System.currentTimeMillis()) {
        // a better status never gets downgraded (e.g. mosque → unsure)
        val old = status(day, p)
        val rank = listOf(PrayerStatus.UNSURE, PrayerStatus.LATE, PrayerStatus.ON_TIME, PrayerStatus.MOSQUE)
        if (old != null && rank.indexOf(old) > rank.indexOf(status)) return
        writableDatabase.insertWithOnConflict("prayers", null, ContentValues().apply {
            put("day", day); put("prayer", p.key); put("status", status); put("at", at)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        // The prayers streak keeps the days that reached its goal, like every other streak.
        streaks().firstOrNull { it.habit == StreakMath.PRAYERS }?.let { s ->
            val d = java.time.LocalDate.parse(day).toEpochDay()
            // A new prayer only adds, so it never takes back a day reached under a smaller goal.
            if (StreakMath.reached((prayedPerDay()[d] ?: 0).toDouble(), s.goal)) setStreakDay(s.habit, d, true)
        }
        changed()
    }

    fun status(day: String, p: Prayer): String? =
        readableDatabase.rawQuery("SELECT status FROM prayers WHERE day = ? AND prayer = ?", arrayOf(day, p.key)).use { if (it.moveToFirst()) it.getString(0) else null }

    fun prayers(fromDay: String, toDay: String): List<Triple<String, Prayer, String>> =
        readableDatabase.rawQuery("SELECT day, prayer, status FROM prayers WHERE day >= ? AND day <= ? ORDER BY day", arrayOf(fromDay, toDay)).use { c ->
            buildList { while (c.moveToNext()) Prayer.of(c.getString(1))?.let { add(Triple(c.getString(0), it, c.getString(2))) } }
        }

    fun log(habit: String, amount: Double, unit: String?, note: String?, at: Long = System.currentTimeMillis()) =
        writableDatabase.insert("habits", null, ContentValues().apply {
            put("habit", habit.trim().lowercase()); put("amount", amount); put("unit", unit); put("at", at); put("note", note)
        }).also { changed() }

    /** (habit, total, unit, entries) between [from, to). */
    fun totals(from: Long, to: Long, habit: String? = null): List<Triple<String, Double, String?>> =
        readableDatabase.rawQuery(
            "SELECT habit, SUM(amount), MAX(unit) FROM habits WHERE at >= ? AND at < ?" + (if (habit != null) " AND habit = ?" else "") + " GROUP BY habit",
            listOfNotNull(from.toString(), to.toString(), habit?.trim()?.lowercase()).toTypedArray(),
        ).use { c -> buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getDouble(1), c.getString(2))) } }

    fun rowsSince(from: Long): List<HabitRow> =
        readableDatabase.rawQuery("SELECT habit, amount, unit, at FROM habits WHERE at >= ?", arrayOf(from.toString())).use { c ->
            buildList { while (c.moveToNext()) add(HabitRow(c.getString(0), c.getDouble(1), c.getString(2), c.getLong(3))) }
        }

    // ---------- streaks (see streaks/Streaks) ----------

    fun streaks(): List<Streak> =
        readableDatabase.rawQuery("SELECT habit, title, goal, unit FROM streaks ORDER BY created", null).use { c ->
            buildList { while (c.moveToNext()) add(Streak(c.getString(0), c.getString(1), c.getDouble(2), c.getString(3))) }
        }

    fun saveStreak(s: Streak) {
        val values = ContentValues().apply { put("title", s.title); put("goal", s.goal); put("unit", s.unit) }
        if (writableDatabase.update("streaks", values, "habit = ?", arrayOf(s.habit)) == 0) {
            values.put("habit", s.habit); values.put("created", System.currentTimeMillis())
            writableDatabase.insertOrThrow("streaks", null, values)
        }
        changed()
    }

    fun removeStreak(habit: String) {
        writableDatabase.delete("streaks", "habit = ?", arrayOf(habit))
        writableDatabase.delete("streak_days", "habit = ?", arrayOf(habit))
        changed()
    }

    fun streakDays(habit: String): Set<Long> =
        readableDatabase.rawQuery("SELECT day FROM streak_days WHERE habit = ?", arrayOf(habit)).use { c ->
            buildSet { while (c.moveToNext()) add(c.getLong(0)) }
        }

    fun setStreakDay(habit: String, day: Long, done: Boolean) {
        if (!done) writableDatabase.delete("streak_days", "habit = ? AND day = ?", arrayOf(habit, day.toString()))
        else writableDatabase.insertWithOnConflict("streak_days", null, ContentValues().apply {
            put("habit", habit); put("day", day)
        }, SQLiteDatabase.CONFLICT_IGNORE)
        changed()
    }

    /** Prayers confirmed on each day (epoch day → count); "unsure" ones don't count. */
    fun prayedPerDay(): Map<Long, Int> =
        readableDatabase.rawQuery("SELECT day, COUNT(*) FROM prayers WHERE status != ? GROUP BY day", arrayOf(PrayerStatus.UNSURE)).use { c ->
            buildMap { while (c.moveToNext()) put(java.time.LocalDate.parse(c.getString(0)).toEpochDay(), c.getInt(1)) }
        }

    companion object {
        private val _changes = MutableStateFlow(0)
        /** Moves on every change, from the chat, a notification or the page, so an open page shows it. */
        val changes: StateFlow<Int> = _changes.asStateFlow()
        private fun changed() = _changes.update { it + 1 }

        @Volatile private var instance: HabitStore? = null
        fun get(ctx: Context) = instance ?: synchronized(this) { instance ?: HabitStore(ctx.applicationContext).also { instance = it } }
    }
}

/**
 * At each adhan: lock the phone (Nova's prayer screen) until you confirm you prayed.
 * - min 7 / max 20 minutes (Friday Dhuhr: 25 / 60)
 * - in a known mosque → no lock; counted as prayed there after a few minutes (see [MosqueWatch]), or at the adhan itself
 *   when the phone gives no location readings
 * - driving → waits until you stop
 * - screen off (sleeping, phone in pocket) → locks when you next unlock the phone, if the prayer's time hasn't ended
 * - one reminder halfway through the prayer's time if it isn't confirmed
 */
object Prayers {
    internal const val CHANNEL = "prayer"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("prayer", Context.MODE_PRIVATE)
    private val dayFmt get() = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    fun dayKey(t: Long) = dayFmt.format(Date(t))

    /** Where to compute times for: last tracked position, else Cairo. */
    private fun latLng(ctx: Context): Pair<Double, Double> = PlaceTracker.lastFix(ctx) ?: (30.0444 to 31.2357)

    fun times(ctx: Context, daysFromToday: Int = 0): DayTimes {
        val (lat, lng) = latLng(ctx)
        return PrayerTimes.forDay(Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, daysFromToday) }, lat, lng)
    }

    private fun isFriday(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY

    /** Saved places where the prayer lock works. Empty = everywhere (default). */
    fun lockPlaces(ctx: Context): Set<String> = prefs(ctx).getStringSet("lock_places", emptySet()).orEmpty()
    fun setLockPlaces(ctx: Context, names: Set<String>) = prefs(ctx).edit { putStringSet("lock_places", names) }

    /** Whether the lock applies where the user is now: anywhere when no places are set, else only at those places. */
    fun lockHere(ctx: Context): Boolean {
        val only = lockPlaces(ctx)
        if (only.isEmpty()) return true
        val here = PlaceTracker.currentPlace(ctx) ?: return false
        return only.any { it.equals(here, ignoreCase = true) }
    }

    /** Outside the lock places: a plain adhan notification instead of the lock. */
    private fun notifyOnly(ctx: Context, p: Prayer) {
        if (!Notices.ready(ctx, CHANNEL, "الصلاة", high = true)) return
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("أذان ${p.ar}")
            .setContentText("مفيش قفل هنا. قول لـ Nova \"صليت\" لما تصلي.")
            .setAutoCancel(true)
            .build()
        Notices.post(ctx, 7150, n)
    }

    /** The prayer whose time we're in now (adhan, end), if any. */
    fun current(ctx: Context, now: Long = System.currentTimeMillis()): Triple<Prayer, Long, Long>? {
        for (off in listOf(0, -1)) {
            val d = times(ctx, off)
            val nextFajr = times(ctx, off + 1).fajr
            for (p in Prayer.entries) {
                val a = d.at(p); val e = d.end(p, nextFajr)
                if (now in a until e) return Triple(p, a, e)
            }
        }
        return null
    }

    // ---------- alarms ----------

    private fun pi(ctx: Context, action: String, p: Prayer, adhan: Long, end: Long, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, code,
            Intent(ctx, PrayerReceiver::class.java).setAction(action).putExtra("p", p.key).putExtra("adhan", adhan).putExtra("end", end),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun alarm(ctx: Context, at: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        runCatching {
            am.wakeAt(at, pi)
        }
    }

    /** Schedules the next adhan (each adhan schedules the one after it). */
    fun scheduleNext(ctx: Context) {
        val now = System.currentTimeMillis()
        for (off in 0..1) {
            val d = times(ctx, off)
            val nextFajr = times(ctx, off + 1).fajr
            val p = Prayer.entries.firstOrNull { d.at(it) > now + 5_000 } ?: continue
            alarm(ctx, d.at(p), pi(ctx, ACTION_ADHAN, p, d.at(p), d.end(p, nextFajr), 7100))
            runCatching { MosqueWatch.arm(ctx, p, d.at(p), d.end(p, nextFajr), isFriday(d.at(p))) }
            return
        }
    }

    fun onAdhan(ctx: Context, p: Prayer, adhan: Long, end: Long) {
        // First of all, whatever is decided below: the next adhan and the halfway reminder.
        scheduleNext(ctx)
        alarm(ctx, adhan + (end - adhan) / 2, pi(ctx, ACTION_HALF, p, adhan, end, 7101))
        synchronized(turn) {
            if (recorded(ctx, p, adhan)) return
            when (val a = decide(ctx, PrayerMoment.ADHAN, p, adhan)) {
                null -> Unit // recorded meanwhile
                PrayerAction.Mosque -> HabitStore.get(ctx).mark(dayKey(adhan), p, PrayerStatus.MOSQUE)
                PrayerAction.Stay -> Unit // MosqueWatch records it; if it can't, the halfway reminder asks
                PrayerAction.Notify -> notifyOnly(ctx, p)
                else -> lockOrWait(ctx, a, p, adhan, end)
            }
        }
    }

    /** A lock that had to wait (driving → checked again after a few minutes; screen off → at the next unlock). */
    private fun tryLock(ctx: Context, p: Prayer, adhan: Long, end: Long, moment: PrayerMoment) = synchronized(turn) {
        if (System.currentTimeMillis() >= end || recorded(ctx, p, adhan)) clearPending(ctx, adhan)
        else lockOrWait(ctx, decide(ctx, moment, p, adhan) ?: PrayerAction.Nothing, p, adhan, end)
    }

    fun onRecheck(ctx: Context, p: Prayer, adhan: Long, end: Long) = tryLock(ctx, p, adhan, end, PrayerMoment.RECHECK)

    private fun lockOrWait(ctx: Context, a: PrayerAction, p: Prayer, adhan: Long, end: Long) {
        val now = System.currentTimeMillis()
        if (now >= end) { clearPending(ctx, adhan); return }
        when (a) {
            is PrayerAction.Wait -> alarm(ctx, now + a.minutes * 60_000L, pi(ctx, ACTION_RECHECK, p, adhan, end, 7102))
            PrayerAction.Hold -> prefs(ctx).edit { putString("pending", p.key).putLong("pAdhan", adhan).putLong("pEnd", end) }
            is PrayerAction.Lock -> {
                clearPending(ctx, adhan)
                // An unlock and a recheck can come together: one lock screen per adhan while the first is still up.
                val up = SystemClock.elapsedRealtime()
                if (lockedAdhan == adhan && up < lockedUntil) return
                PrayerLockActivity.start(ctx, p, adhan, end, a.min, a.max)
                lockedAdhan = adhan; lockedUntil = up + a.max * 60_000L
            }
            else -> clearPending(ctx, adhan)
        }
    }

    /** One decision at a time, so two of them can't both lock or record. Also guards the two fields below. */
    private val turn = Any()
    private var lockedAdhan = 0L
    private var lockedUntil = 0L

    private fun recorded(ctx: Context, p: Prayer, adhan: Long) = HabitStore.get(ctx).status(dayKey(adhan), p) != null

    private fun facts(ctx: Context, moment: PrayerMoment, p: Prayer, adhan: Long): PrayerFacts {
        val seen = MosqueWatch.seen(ctx, adhan) // null = this adhan isn't followed: everything as before
        return PrayerFacts(
            moment, p, isFriday(adhan),
            atMosque = PrayerPolicy.atMosque(moment, seen != null, seen?.mosque, PlaceTracker.isMosque(PlaceTracker.currentPlace(ctx))),
            lockHere = lockHere(ctx),
            moving = PlaceTracker.movingFast(ctx) || seen?.driving == true,
            screenOn = ctx.getSystemService(PowerManager::class.java).isInteractive,
            detect = seen != null,
        )
    }

    private fun choose(ctx: Context, f: PrayerFacts): PrayerAction = PrayerPolicy.choose(
        f, refused = { Reporter.report(ctx, "قطعة prayer: قرار مرفوض", "${f.moment.key}: ${it.take(100)}") }, // never where or which prayer
    ) { (ctx.applicationContext as? AssistantApp)?.graph?.modules?.ask("prayer", "prayer", it, ASK_MS) }

    /** Before an adhan: may [MosqueWatch] follow this prayer? */
    fun follow(ctx: Context, p: Prayer, adhan: Long): Boolean =
        choose(ctx, PrayerFacts(PrayerMoment.WATCH, p, isFriday(adhan), atMosque = false, lockHere = true, moving = false, screenOn = true)) == PrayerAction.Watch

    /** The user has been in a known mosque for [stayed] minutes since this adhan. */
    fun onStay(ctx: Context, p: Prayer, adhan: Long, end: Long, stayed: Int, arriveAt: Long) {
        fun may() = System.currentTimeMillis() < end && PrayerPolicy.mayRecordStay(HabitStore.get(ctx).status(dayKey(adhan), p), arriveAt - adhan)
        if (!may()) return
        val f = PrayerFacts(
            PrayerMoment.STAY, p, isFriday(adhan), atMosque = true, lockHere = true, moving = false, screenOn = true,
            detect = true, stayed = stayed, arrivedAfter = ((arriveAt - adhan) / 60_000L).toInt(), minStay = MosqueWatch.minStay(ctx),
        )
        if (choose(ctx, f) != PrayerAction.Mosque) return
        // The user may have confirmed it while the module was answering.
        synchronized(turn) { if (may()) recordMosque(ctx, p, adhan) }
    }

    /** Also lifts "unsure" and "on time" to "in the mosque", and closes this prayer's lock screen if it's up. */
    fun recordMosque(ctx: Context, p: Prayer, adhan: Long) = synchronized(turn) {
        HabitStore.get(ctx).mark(dayKey(adhan), p, PrayerStatus.MOSQUE)
        clearPending(ctx, adhan)
        unremind(ctx, p, adhan)
        inMosque = adhan
    }

    /** The last adhan recorded as prayed in the mosque; an open lock screen for it closes itself. */
    @Volatile var inMosque = 0L
        private set

    /** The module's decision, or the built-in one. Null = the prayer was recorded while waiting for the answer. */
    private fun decide(ctx: Context, moment: PrayerMoment, p: Prayer, adhan: Long): PrayerAction? {
        val before = facts(ctx, moment, p, adhan)
        val a = choose(ctx, before)
        if (recorded(ctx, p, adhan)) return null
        // The phone may have been locked, or the user left, while the module was answering.
        val now = facts(ctx, moment, p, adhan)
        return if (now == before) a else PrayerPolicy.native(now)
    }

    /** Only this adhan's waiting lock: a late recheck of the last prayer must not drop the new one's. */
    private fun clearPending(ctx: Context, adhan: Long) {
        if (prefs(ctx).getLong("pAdhan", 0) == adhan) prefs(ctx).edit { remove("pending") }
    }

    /** Takes back "you haven't prayed yet" once the prayer is recorded. */
    private fun unremind(ctx: Context, p: Prayer, adhan: Long) {
        // By day: yesterday's answer must not take back today's reminder, and moving town shifts the adhan a little.
        if (prefs(ctx).getString("reminded_${p.key}", null) == dayKey(adhan)) ctx.getSystemService(android.app.NotificationManager::class.java).cancel(7200 + p.ordinal)
    }

    /** The phone was just unlocked: show a waiting prayer lock, if any. */
    fun onUserPresent(ctx: Context) {
        val pr = prefs(ctx)
        val p = Prayer.of(pr.getString("pending", null) ?: return) ?: return
        tryLock(ctx, p, pr.getLong("pAdhan", 0), pr.getLong("pEnd", 0), PrayerMoment.UNLOCK)
    }

    fun onHalf(ctx: Context, p: Prayer, adhan: Long) {
        if (recorded(ctx, p, adhan) || decide(ctx, PrayerMoment.HALF, p, adhan) != PrayerAction.Remind) return
        if (!Notices.ready(ctx, CHANNEL, "الصلاة", high = true)) return
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("لسه مصليتش ${p.ar}")
            .setAutoCancel(true)
            .build()
        synchronized(turn) {
            if (recorded(ctx, p, adhan)) return // confirmed meanwhile
            prefs(ctx).edit { putString("reminded_${p.key}", dayKey(adhan)) }
            Notices.post(ctx, 7200 + p.ordinal, n)
        }
    }

    /** "I prayed X" from chat or the lock screen. */
    fun confirm(ctx: Context, p: Prayer, now: Long = System.currentTimeMillis()): String {
        // which day's prayer: today's if its adhan already came, else yesterday's (e.g. Isha after midnight)
        val today = times(ctx, 0)
        val adhan = if (today.at(p) <= now) today.at(p) else times(ctx, -1).at(p)
        val end = if (today.at(p) <= now) today.end(p, times(ctx, 1).fajr) else times(ctx, -1).end(p, today.fajr)
        val status = if (now < end) PrayerStatus.ON_TIME else PrayerStatus.LATE
        synchronized(turn) {
            HabitStore.get(ctx).mark(dayKey(adhan), p, status, now)
            unremind(ctx, p, adhan)
        }
        return PrayerStatus.ar(status)
    }

    /** The lock ended by itself, without "I prayed". */
    fun unsure(ctx: Context, p: Prayer, adhan: Long) = synchronized(turn) { HabitStore.get(ctx).mark(dayKey(adhan), p, PrayerStatus.UNSURE) }

    /** One line for Nova's context: today's prayers and the next one. */
    fun contextLine(ctx: Context): String {
        val now = System.currentTimeMillis()
        val d = times(ctx, 0)
        val day = dayKey(now)
        val store = HabitStore.get(ctx)
        val tf = SimpleDateFormat("HH:mm", Locale.US)
        val parts = Prayer.entries.map { p ->
            "${p.ar} ${tf.format(Date(d.at(p)))}: " + if (d.at(p) > now) "لسه مدخلش" else PrayerStatus.ar(store.status(day, p))
        }
        return parts.joinToString(" · ")
    }

    /** The module's time to answer before the built-in rules are used. */
    private const val ASK_MS = 2_000L

    const val ACTION_ADHAN = "com.myassistant.app.ADHAN"
    const val ACTION_HALF = "com.myassistant.app.PRAYER_HALF"
    const val ACTION_RECHECK = "com.myassistant.app.PRAYER_RECHECK"
}

class PrayerReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        com.myassistant.app.core.Background.finish(ctx, "منبّه الصلاة", pending) {
                val p = Prayer.of(intent.getStringExtra("p") ?: "")
                val adhan = intent.getLongExtra("adhan", 0); val end = intent.getLongExtra("end", 0)
                when (intent.action) {
                    Prayers.ACTION_ADHAN -> if (p != null) Prayers.onAdhan(ctx, p, adhan, end)
                    Prayers.ACTION_RECHECK -> if (p != null) Prayers.onRecheck(ctx, p, adhan, end)
                    Prayers.ACTION_HALF -> if (p != null) Prayers.onHalf(ctx, p, adhan)
                    MosqueWatch.ACTION_WATCH -> if (p != null) MosqueWatch.onAlarm(ctx, p, adhan, end, intent.getBooleanExtra("start", false))
                    MosqueWatch.ACTION_YES -> MosqueWatch.onAnswer(ctx, adhan, yes = true)
                    MosqueWatch.ACTION_NO -> MosqueWatch.onAnswer(ctx, adhan, yes = false)
                    else -> Prayers.scheduleNext(ctx)
                }
        }
    }
}
