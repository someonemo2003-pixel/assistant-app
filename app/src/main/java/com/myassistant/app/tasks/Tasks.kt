package com.myassistant.app.tasks

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.myassistant.app.memory.ArabicText
import com.myassistant.app.streaks.StreakMath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDate

enum class Priority(val key: String, val ar: String) {
    NONE("none", "عادية"), LOW("low", "قليلة"), MEDIUM("medium", "متوسطة"), HIGH("high", "عالية");

    companion object {
        fun of(s: String): Priority? = ArabicText.fold(s).trim().let { w -> entries.firstOrNull { it.key == w || ArabicText.fold(it.ar) == w } }
    }
}

/** One of Nova's own tasks. [due] is an epoch day. */
data class Task(
    val id: Long,
    val title: String,
    val notes: String = "",
    val due: Long? = null,
    val priority: Priority = Priority.NONE,
    val done: Boolean = false,
    val doneAt: Long? = null,
)

/** Ordering, dates and wording of tasks. No Android here, so it's unit-tested in CI. */
object TaskMath {
    private val iso = Regex("""\d{4}-\d{2}-\d{2}""")
    private val about = Regex("(?<!\\p{L})(?:و|ف)?(?:ال|بال|لل|ل|ب)?(?:مهام|مهمه|مهمات|تاسك|تاسكات)(?:ي|ك)?(?!\\p{L})|\\b(?:tasks?|to-?dos?)\\b")

    /** Today for tasks and habits alike: until 3 AM it's still the day before. */
    fun today(now: Long = System.currentTimeMillis()): Long = StreakMath.day(now)

    fun mentions(text: String): Boolean = about.containsMatchIn(ArabicText.fold(text))

    /** "today", "بكرة" or yyyy-MM-dd as an epoch day; null when it can't be read. */
    fun day(text: String, today: Long): Long? {
        val t = ArabicText.fold(text).trim()
        return when (t) {
            "today", "النهارده", "انهارده", "اليوم" -> today
            "tomorrow", "بكره", "بكرا", "غدا" -> today + 1
            "after tomorrow", "بعد بكره", "بعد بكرا", "بعد غد" -> today + 2
            else -> iso.matchAt(t, 0)?.let { runCatching { LocalDate.parse(it.value).toEpochDay() }.getOrNull() }
        }
    }

    fun overdue(due: Long?, done: Boolean, today: Long) = !done && due != null && due < today

    fun dueText(due: Long, today: Long): String = when (due - today) {
        -1L -> "امبارح"
        0L -> "النهارده"
        1L -> "بكرة"
        2L -> "بعد بكرة"
        else -> LocalDate.ofEpochDay(due).let { d -> if (d.year == LocalDate.ofEpochDay(today).year) "${d.dayOfMonth}/${d.monthValue}" else "${d.dayOfMonth}/${d.monthValue}/${d.year}" }
    }

    /** What to do first: the nearest date, then the higher priority, then the older. Finished ones go last, newest first. */
    fun sorted(tasks: List<Task>): List<Task> {
        val (done, open) = tasks.partition { it.done }
        return open.sortedWith(compareBy<Task>({ it.due ?: Long.MAX_VALUE }, { -it.priority.ordinal }, { it.id })) +
            done.sortedByDescending { it.doneAt ?: 0 }
    }

    private fun name(s: String) = ArabicText.fold(s).trim().replace(Regex("\\s+"), " ")
    fun sameTitle(a: String, b: String) = name(a) == name(b)

    /** The tasks [said] can mean: "#12", the exact title, or titles that contain it. */
    fun match(tasks: List<Task>, said: String): List<Task> {
        val n = name(said)
        if (n.isEmpty()) return emptyList()
        if (n.startsWith("#")) return tasks.filter { it.id == n.drop(1).trim().toLongOrNull() }
        return tasks.filter { name(it.title) == n }.ifEmpty { tasks.filter { n in name(it.title) } }
    }

    /** One line for the model. */
    fun line(t: Task, today: Long): String = buildString {
        append('#').append(t.id).append(' ').append(t.title)
        val facts = listOfNotNull(
            if (t.done) "done" else null,
            t.due?.let { (if (overdue(it, t.done, today)) "OVERDUE " else "due ") + LocalDate.ofEpochDay(it) },
            t.priority.takeIf { it != Priority.NONE }?.let { "${it.key} priority" },
        )
        if (facts.isNotEmpty()) append(facts.joinToString(", ", " (", ")"))
        if (t.notes.isNotBlank()) append(" — ").append(t.notes.replace('\n', ' ').take(80))
    }

    /** What is waiting now, short enough to go with every request; null when nothing is. */
    fun contextLine(tasks: List<Task>, today: Long): String? {
        val open = sorted(tasks).filter { !it.done }
        if (open.isEmpty()) return null
        val now = open.filter { it.due != null && it.due <= today }
        return "${open.size} open" + if (now.isEmpty()) "" else
            ", due by today: " + now.take(5).joinToString("; ") { it.title.replace('\n', ' ').take(60) } + if (now.size > 5) "; …" else ""
    }
}

/** Nova's own tasks, kept on the phone so they work with no internet. Blocking: use from IO. */
class TaskStore private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "tasks.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE tasks (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '', due INTEGER, " +
                "priority TEXT NOT NULL DEFAULT 'none', done INTEGER NOT NULL DEFAULT 0, done_at INTEGER, created INTEGER NOT NULL)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun read(c: Cursor) = Task(
        c.getLong(0), c.getString(1), c.getString(2), if (c.isNull(3)) null else c.getLong(3),
        Priority.of(c.getString(4)) ?: Priority.NONE, c.getInt(5) == 1, if (c.isNull(6)) null else c.getLong(6),
    )

    private fun query(rest: String, args: Array<String>? = null): List<Task> =
        readableDatabase.rawQuery("SELECT id, title, notes, due, priority, done, done_at FROM tasks $rest", args).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }

    fun get(id: Long): Task? = query("WHERE id = ?", arrayOf(id.toString())).firstOrNull()
    fun open(): List<Task> = TaskMath.sorted(query("WHERE done = 0"))
    fun recentlyDone(limit: Int = 30): List<Task> = query("WHERE done = 1 ORDER BY done_at DESC LIMIT $limit")

    private fun values(t: Task) = ContentValues().apply {
        put("title", t.title.trim()); put("notes", t.notes.trim()); put("due", t.due); put("priority", t.priority.key)
    }

    fun add(t: Task): Task {
        val id = writableDatabase.insertOrThrow("tasks", null, values(t).apply { put("created", System.currentTimeMillis()) })
        changed()
        return t.copy(id = id)
    }

    /** Title, notes, date and priority. False when the task is gone. */
    fun update(t: Task): Boolean = (writableDatabase.update("tasks", values(t), "id = ?", arrayOf(t.id.toString())) > 0).also { if (it) changed() }

    fun setDone(id: Long, done: Boolean): Boolean = (writableDatabase.update("tasks", ContentValues().apply {
        put("done", if (done) 1 else 0); put("done_at", if (done) System.currentTimeMillis() else null)
    }, "id = ?", arrayOf(id.toString())) > 0).also { if (it) changed() }

    fun delete(id: Long): Boolean = (writableDatabase.delete("tasks", "id = ?", arrayOf(id.toString())) > 0).also { if (it) changed() }

    companion object {
        private val _changes = MutableStateFlow(0)
        /** Moves on every change, from the chat or the page, so an open page shows it. */
        val changes: StateFlow<Int> = _changes.asStateFlow()
        private fun changed() = _changes.update { it + 1 }

        @Volatile private var instance: TaskStore? = null
        fun get(ctx: Context) = instance ?: synchronized(this) { instance ?: TaskStore(ctx.applicationContext).also { instance = it } }
    }
}
