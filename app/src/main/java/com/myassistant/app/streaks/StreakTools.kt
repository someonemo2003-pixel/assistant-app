package com.myassistant.app.streaks

import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class StreakSetTool : Tool {
    override val name = "habit_goal_set"
    override val title = "عادة يومية"
    override val description =
        "Follow a daily habit (عادة يومية) with an amount to reach every day, or change its goal: e.g. walking 60 minutes, " +
            "quran 5 pages, water 8 cups, prayers. Not for ستريك: that is streak_save. " +
            "Call once per thing. Also sets the evening reminder (remind_at) for all daily habits. " +
            "What the user does is then recorded with log_habit."
    override val parameters = Schema.obj(
        "habit" to Schema.string("Short English name, the same one used in log_habit: walking | exercise | quran | reading | study | sleep | water | prayers | …"),
        "title" to Schema.string("Its name in the user's words, e.g. المشي"),
        "goal" to Schema.number("How much counts as a done day (default: once)"),
        "unit" to Schema.string("minutes | hours | pages | cups | times"),
        "remind_at" to Schema.string("Optional: evening reminder time 'HH:mm' (24h) for all daily habits, or 'off'"),
    )

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val remind = args.str("remind_at")
        if (remind.isNotEmpty() && !Streaks.setReminder(ctx.app, remind)) return@withContext "Error: remind_at must be HH:mm or off"
        val reminder = Streaks.reminderTime(ctx.app).let { if (it == "off") "Reminder off." else "Reminder at $it if something is left." }
        val name = args.str("habit").ifEmpty { args.str("title") }
        if (name.isEmpty()) return@withContext if (remind.isEmpty()) "Missing habit" else reminder
        val old = Streaks.find(ctx.app, name)
        val habit = old?.habit ?: StreakMath.key(name)
        val title = args.str("title").ifEmpty { old?.title ?: name }
        val asked = args.optDouble("goal").takeIf { it > 0 && it.isFinite() }
        val streak = if (habit == StreakMath.PRAYERS) {
            Streak(habit, title, (asked ?: old?.goal ?: 5.0).coerceIn(1.0, 5.0), StreakMath.PRAYERS)
        } else {
            Streak(habit, title, asked ?: old?.goal ?: 1.0, StreakMath.unit(args.str("unit")) ?: old?.unit ?: StreakMath.TIMES)
        }
        Streaks.save(ctx.app, streak)
        "Saved. Goal every day: ${StreakMath.amountText(streak.goal, streak.unit)}. $reminder\n" +
            StreakMath.line(Streaks.state(ctx.app, streak))
    }
}

class StreakReportTool : Tool {
    override val name = "habit_goal_report"
    override val title = "العادات اليومية"
    override val description =
        "The user's daily habits with a goal (العادات اليومية): days in a row, today's progress and the best run for each. ستريكات are in streak_list."
    override val parameters = Schema.obj()

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String =
        withContext(Dispatchers.IO) { Streaks.report(ctx.app) }
}

class StreakRemoveTool : Tool {
    override val name = "habit_goal_remove"
    override val title = "إلغاء عادة يومية"
    override val description = "Stop following a daily habit the user no longer wants. What was logged stays in the habit log. A ستريك is deleted with streak_delete."
    override val parameters = Schema.obj("habit" to Schema.string("The habit or its title"), required = listOf("habit"))
    override val requiresConfirmation = true
    override fun describe(args: JSONObject) = "إلغاء العادة اليومية ${args.str("habit")} وعدد أيامها"

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val s = Streaks.find(ctx.app, args.str("habit").ifEmpty { return@withContext "Missing habit" })
            ?: return@withContext "Error: no such daily habit. Daily habits:\n${Streaks.report(ctx.app)}"
        Streaks.remove(ctx.app, s.habit)
        "Stopped the daily habit: ${s.title}"
    }
}
