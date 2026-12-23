package com.myassistant.app.ui.daily

import androidx.compose.runtime.Immutable
import com.myassistant.app.fast.FastParser
import com.myassistant.app.streaks.Streak
import com.myassistant.app.streaks.StreakDay
import com.myassistant.app.streaks.StreakMath
import com.myassistant.app.streaks.StreakState
import com.myassistant.app.tasks.Priority
import com.myassistant.app.tasks.Task
import com.myassistant.app.tasks.TaskMath

// Everything "العادات والمهام" shows and can do. The page itself (DailyContent) only draws this state and calls the
// actions, so its look can change without touching the behaviour.

@Immutable
data class DailyUiState(
    /** True only until the first load; later refreshes keep what's on screen. */
    val loading: Boolean = true,
    /** The phone's own data couldn't be read; [DailyActions.refresh] tries again. */
    val loadError: String? = null,
    val streaks: List<StreakItem> = emptyList(),
    /** Nova's own tasks: open ones in order, then the recently finished. */
    val tasks: List<TaskItem> = emptyList(),
    val google: GoogleState = GoogleState.Off,
    val reminder: ReminderState = ReminderState(),
    /** Ids with a change still being saved. */
    val pending: Set<String> = emptySet(),
    /** What is open over the page, if anything. */
    val sheet: DailySheet? = null,
)

@Immutable
data class StreakItem(
    val id: String,
    val title: String,
    val goal: Double,
    val unit: String,
    val today: Double,
    val doneToday: Boolean,
    val current: Int,
    val best: Int,
    /** False for prayers: each is confirmed at its own time, not from here. */
    val canLog: Boolean,
    /** The last 7 days, newest first (today is first). */
    val week: List<StreakDay>,
) {
    /** 0..1, for a bar or a ring. */
    val progress: Float get() = if (goal <= 0) 0f else (today / goal).toFloat().coerceIn(0f, 1f)
}

enum class TaskSource { NOVA, GOOGLE }

@Immutable
data class TaskItem(
    val id: String,
    val title: String,
    val notes: String,
    /** Epoch day. */
    val due: Long?,
    /** "النهارده", "بكرة", "12/3"… */
    val dueText: String?,
    val overdue: Boolean,
    val priority: Priority,
    val done: Boolean,
    val source: TaskSource,
    /** The Google list it is in. */
    val list: String? = null,
) {
    val editable: Boolean get() = source == TaskSource.NOVA
}

sealed interface GoogleState {
    data object Off : GoogleState
    data object Loading : GoogleState
    /** [refreshing]: these are from the last load, and new ones are on the way. */
    data class Ready(val tasks: List<TaskItem>, val refreshing: Boolean = false) : GoogleState
    data class Failed(val reason: String) : GoogleState
}

/** The one evening reminder that all the habits share. */
@Immutable
data class ReminderState(
    /** "21:00"; null when it's off. */
    val time: String? = null,
    /** Android doesn't let Nova show notifications, so the reminder can't appear. */
    val blocked: Boolean = false,
)

/** Something open over the page. Drafts live here, so they survive rotation. */
sealed interface DailySheet {
    data class Log(val id: String, val title: String, val unit: String, val today: Double, val left: Double, val text: String, val error: String? = null) : DailySheet

    /** [id] null = a new habit. [unitLocked]: prayers are only counted in prayers. */
    data class EditStreak(
        val id: String?, val title: String = "", val goal: String = "1", val unit: String = StreakMath.TIMES,
        val unitLocked: Boolean = false, val titleError: String? = null, val goalError: String? = null,
    ) : DailySheet

    /** [id] null = a new task. */
    data class EditTask(
        val id: String?, val title: String = "", val notes: String = "", val due: Long? = null, val dueText: String? = null,
        val priority: Priority = Priority.NONE, val titleError: String? = null,
    ) : DailySheet

    /** [days] newest first; null while loading. */
    data class History(val item: StreakItem, val days: List<StreakDay>? = null) : DailySheet
    data class Reminder(val on: Boolean, val time: String, val blocked: Boolean, val error: String? = null) : DailySheet
    data class DeleteStreak(val id: String, val title: String, val current: Int) : DailySheet
    data class DeleteTask(val id: String, val title: String) : DailySheet
}

/** Happens once, after the change is really saved; never sent again after rotation or a reload. For motion and haptics. */
sealed interface DailyEvent {
    data class ProgressLogged(val id: String, val from: Double, val to: Double) : DailyEvent
    data class GoalReached(val id: String) : DailyEvent
    data class StreakMilestone(val id: String, val days: Int) : DailyEvent
    data class TaskCompleted(val id: String) : DailyEvent
    data class ItemCreated(val id: String) : DailyEvent
    data class ItemRemoved(val id: String) : DailyEvent
    /** [id] is empty when it's about the whole page. [reason] is ready to show. */
    data class OperationFailed(val id: String, val reason: String) : DailyEvent
}

interface DailyActions {
    fun refresh()

    fun newStreak()
    fun editStreak(id: String)
    fun askDeleteStreak(id: String)
    fun openHistory(id: String)
    /** Asks how much. */
    fun openLog(id: String)
    /** Logs what is left of today's goal at once. */
    fun completeToday(id: String)
    fun openReminder()

    fun newTask()
    fun editTask(id: String)
    fun askDeleteTask(id: String)
    fun setTaskDone(id: String, done: Boolean)

    /** Typing in the open sheet: the whole draft, changed. */
    fun draft(sheet: DailySheet)
    /** Saves the open sheet, or confirms the deletion it asks about. */
    fun confirm()
    /** In [DailySheet.Log]: takes the amount off instead of adding it. */
    fun subtractLogged()
    fun dismiss()

    fun connectGoogle()
    fun openPermissions()
}

/** Pure rules of the page, unit-tested. */
object DailyRules {
    const val TITLE_MAX = 120
    private const val GOAL_MAX = 100_000.0
    val units = listOf(StreakMath.TIMES, "minutes", "hours", "pages", "cups")
    private val milestones = setOf(3, 7, 14, 21, 30, 40, 60, 90, 100)

    fun unitName(unit: String) = when (unit) {
        StreakMath.TIMES -> "مرات"; "minutes" -> "دقايق"; "hours" -> "ساعات"; "pages" -> "صفحات"; "cups" -> "كوبايات"
        StreakMath.PRAYERS -> "صلوات"; else -> unit
    }

    /** "٢٫٥", "2,5" and "2.5" are all 2.5; null when it isn't a positive number. */
    fun amount(text: String): Double? =
        digits(text).trim().replace('٫', '.').replace(',', '.').replace('،', '.').takeIf { Regex("""\d{1,7}(\.\d{1,3})?|\.\d{1,3}""").matches(it) }
            ?.toDoubleOrNull()?.takeIf { it > 0 && it <= GOAL_MAX }

    /** [n] for a field, not rounded to one place like the display: saving an untouched 2.25 must keep 2.25. */
    fun exact(n: Double): String = java.math.BigDecimal(n).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    fun digits(text: String): String = buildString {
        for (c in text) append(when (c) { in '٠'..'٩' -> '0' + (c - '٠'); in '۰'..'۹' -> '0' + (c - '۰'); else -> c })
    }

    /** "9:05" and "٢١:٠٠" as "HH:mm"; null when it isn't a time. */
    fun time(text: String): String? {
        val (h, m) = Regex("""(\d{1,2}):(\d{2})""").matchEntire(digits(text).trim())?.destructured ?: return null
        return if (h.toInt() < 24 && m.toInt() < 60) "%02d:%s".format(java.util.Locale.US, h.toInt(), m) else null
    }

    fun milestone(before: Int, after: Int): Int? = after.takeIf { it > before && (it in milestones || it % 100 == 0) }

    fun item(s: StreakState, week: List<StreakDay>) = StreakItem(
        id = s.streak.habit, title = s.streak.title, goal = s.streak.goal, unit = s.streak.unit, today = s.today, doneToday = s.doneToday,
        current = s.current, best = s.best, canLog = s.streak.habit != StreakMath.PRAYERS, week = week,
    )

    fun taskId(id: Long) = "nova-$id"
    fun taskNumber(id: String): Long? = id.removePrefix("nova-").toLongOrNull()

    fun item(t: Task, today: Long) = TaskItem(
        id = taskId(t.id), title = t.title, notes = t.notes, due = t.due, dueText = t.due?.let { TaskMath.dueText(it, today) },
        overdue = TaskMath.overdue(t.due, t.done, today), priority = t.priority, done = t.done, source = TaskSource.NOVA,
    )

    /** Checks a habit's draft: the habit to save, or the draft with what's wrong in it. [existing] = habit keys already followed. */
    fun check(d: DailySheet.EditStreak, existing: Set<String>): Pair<Streak?, DailySheet.EditStreak> {
        val title = d.title.trim()
        val goal = amount(d.goal)
        val key = d.id ?: StreakMath.key(title)
        val prayers = key == StreakMath.PRAYERS
        val titleError = when {
            FastParser.normalize(title).isBlank() -> "اكتب اسم العادة"
            title.length > TITLE_MAX -> "الاسم طويل"
            d.id == null && key in existing -> "العادة دي موجودة عندك"
            else -> null
        }
        val goalError = when {
            goal == null -> "اكتب رقم أكبر من صفر"
            prayers && (goal > 5 || goal % 1.0 != 0.0) -> "من ١ لـ٥ صلوات"
            else -> null
        }
        val draft = d.copy(titleError = titleError, goalError = goalError)
        if (titleError != null || goalError != null || goal == null) return null to draft
        return Streak(key, title, goal, if (prayers) StreakMath.PRAYERS else d.unit) to draft
    }

    fun check(d: DailySheet.EditTask): DailySheet.EditTask = d.copy(
        titleError = when {
            d.title.isBlank() -> "اكتب المهمة"
            d.title.trim().length > TITLE_MAX -> "الاسم طويل. حط التفاصيل في الملاحظات"
            else -> null
        },
    )
}
