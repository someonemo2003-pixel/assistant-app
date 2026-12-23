package com.myassistant.app.ui.daily

import com.myassistant.app.streaks.StreakDay
import com.myassistant.app.streaks.StreakMath
import com.myassistant.app.tasks.Priority
import com.myassistant.app.tasks.Task

/** Made-up data for every state of "العادات والمهام", for designing it. Debug builds only. */
object DailySamples {
    const val TODAY = 20_000L
    private fun week(vararg reached: Boolean) = reached.mapIndexed { i, r -> StreakDay(TODAY - i, if (r) 1.0 else 0.0, r) }

    val streaks = listOf(
        StreakItem("reading", "قراية", 20.0, "pages", 12.0, false, 6, 21, true, week(false, true, true, true, true, true, true)),
        StreakItem("prayers", "الصلاة", 5.0, StreakMath.PRAYERS, 3.0, false, 0, 0, false, week(false, false, false, false, false, false, false)),
        StreakItem("water", "شرب المية", 8.0, "cups", 8.0, true, 100, 100, true, week(true, true, true, true, true, true, true)),
        StreakItem("study", "مذاكرة English و Kotlin كل يوم قبل النوم من غير ما أفتح الموبايل خالص", 1.5, "hours", 0.5, false, 0, 4, true, week(false, false, true, true, false, false, true)),
    )
    val tasks = listOf(
        Task(1, "أدفع فاتورة النت", due = TODAY - 1, priority = Priority.HIGH),
        Task(2, "أبعت الـ report لأحمد", "النسخة الأخيرة PDF", TODAY, Priority.MEDIUM),
        Task(3, "أرتب الأوضة وأفرز الهدوم القديمة وأشوف إيه اللي ينفع يتبرع بيه قبل الشتا", due = TODAY + 9, priority = Priority.LOW),
        Task(4, "أجيب عيش"),
        Task(5, "أكلم الدكتور", done = true, doneAt = 1),
    ).map { DailyRules.item(it, TODAY) }
    val google = listOf(TaskItem("google-a-1", "Team meeting notes", "", TODAY + 1, "بكرة", false, Priority.NONE, false, TaskSource.GOOGLE, "Work"))

    private val full = DailyUiState(false, null, streaks, tasks, GoogleState.Ready(google), ReminderState("21:00"))

    val states: Map<String, DailyUiState> = linkedMapOf(
        "loading" to DailyUiState(),
        "empty" to DailyUiState(loading = false),
        "no habits" to full.copy(streaks = emptyList()),
        "no tasks" to full.copy(tasks = emptyList(), google = GoogleState.Ready(emptyList())),
        "all tasks done" to full.copy(tasks = tasks.filter { it.done }),
        "full" to full,
        "long" to full.copy(tasks = List(200) { DailyRules.item(Task(it + 10L, "مهمة رقم ${it + 1}", due = TODAY + it / 5), TODAY) }),
        "read error" to DailyUiState(loading = false, loadError = "مقدرتش أقرا العادات والمهام من الموبايل"),
        "google off" to full.copy(google = GoogleState.Off),
        "google loading" to full.copy(google = GoogleState.Loading),
        "google refreshing" to full.copy(google = GoogleState.Ready(google, refreshing = true)),
        "google failed" to full.copy(google = GoogleState.Failed("مفيش نت، فمهام جوجل مظهرتش")),
        "saving" to full.copy(pending = setOf("reading", "nova-1")),
        "reminder off" to full.copy(reminder = ReminderState(null)),
        "notifications blocked" to full.copy(reminder = ReminderState("21:00", blocked = true)),
        "log" to full.copy(sheet = DailySheet.Log("reading", "قراية", "pages", 12.0, 8.0, "8")),
        "log error" to full.copy(sheet = DailySheet.Log("reading", "قراية", "pages", 12.0, 8.0, "", "اكتب رقم أكبر من صفر")),
        "new habit" to full.copy(sheet = DailySheet.EditStreak(null)),
        "habit errors" to full.copy(sheet = DailySheet.EditStreak(null, goal = "0", titleError = "اكتب اسم العادة", goalError = "اكتب رقم أكبر من صفر")),
        "edit prayers" to full.copy(sheet = DailySheet.EditStreak("prayers", "الصلاة", "5", StreakMath.PRAYERS, unitLocked = true)),
        "new task" to full.copy(sheet = DailySheet.EditTask(null)),
        "edit task" to full.copy(sheet = DailySheet.EditTask("nova-2", "أبعت الـ report لأحمد", "النسخة الأخيرة PDF", TODAY, "النهارده", Priority.MEDIUM)),
        "task error" to full.copy(sheet = DailySheet.EditTask(null, titleError = "اكتب المهمة")),
        "history" to full.copy(sheet = DailySheet.History(streaks[0], List(35) { StreakDay(TODAY - it, if (it % 6 == 5) 0.0 else 20.0, it % 6 != 5) })),
        "history loading" to full.copy(sheet = DailySheet.History(streaks[0])),
        "reminder" to full.copy(sheet = DailySheet.Reminder(true, "21:00", false)),
        "delete habit" to full.copy(sheet = DailySheet.DeleteStreak("water", "شرب المية", 100)),
        "delete task" to full.copy(sheet = DailySheet.DeleteTask("nova-1", "أدفع فاتورة النت")),
    )
}
