package com.myassistant.app.cycles

import android.content.Context
import com.myassistant.app.prayer.HabitStore
import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.str
import com.myassistant.app.ui.cycles.CycleDraft
import com.myassistant.app.ui.cycles.CyclesRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

// Streaks from the chat. The same rules and store as the page ([CyclesRules], [Cycles]), so both always agree.

private fun oldHabits(ctx: Context) = runCatching { HabitStore.get(ctx).streaks() }.getOrDefault(emptyList())

/** [CycleTalk.find], and a pointer to the daily habits when the name is one of those. */
private fun find(ctx: Context, name: String): Pair<CycleInfo?, String> {
    val (info, why) = CycleTalk.find(Cycles.all(ctx), name)
    val habit = if (info == null && why.startsWith("No such")) com.myassistant.app.streaks.Streaks.find(ctx, name) else null
    return info to why + if (habit == null) "" else " It is a daily habit though: use habit_goal_report or log_habit."
}

private fun after(ctx: Context, id: Long, said: String): String = said + Cycles.get(ctx, id)?.let { "\n" + CycleTalk.line(it) }.orEmpty()

private const val GONE = "No such streak: it was deleted meanwhile"
private const val STALE = "Error: it changed at the same moment. Look at it with streak_list and try again"

class CycleSaveTool : Tool {
    override val name = "streak_save"
    override val title = "ستريك"
    override val description =
        "Add a streak (ستريك): something the user repeats on any rhythm (every 3 days, every 2 weeks, monthly, on chosen weekdays, daily), " +
            "with a reminder and a count of times in a row. Or change one: give 'streak' and only what changes. " +
            "Call once per thing. Don't also add a reminder: it has its own."
    override val parameters = Schema.obj(
        "streak" to Schema.string("Only to change an existing one: its name now"),
        "title" to Schema.string("Its name in the user's words, e.g. أسقي الزرع"),
        "every" to Schema.integer("Repeat every this many units, e.g. 3"),
        "unit" to Schema.string("day | week | month"),
        "weekdays" to Schema.string("Instead of every/unit: chosen days, e.g. 'sat, wed'"),
        "dates" to Schema.string("from_last (default): the next date counts from the last time it was done | fixed: the dates stand still even if late"),
        "must_days" to Schema.string("With every/unit: weekdays it must also be done on whatever the count, e.g. 'fri' for كل 3 أيام ولازم الجمعة. " +
            "Missing one ends the run, with no grace. 'none' removes them"),
        "must_remind_at" to Schema.string("Reminder time on must_days, 'HH:mm' (24h), or 'same' as remind_at"),
        "start" to Schema.string("First (or next) date, yyyy-MM-dd. Default: today"),
        "remind_at" to Schema.string("Reminder time 'HH:mm' (24h), or 'off'. Default 20:00"),
        "grace" to Schema.integer("Days it may be late without breaking the run (default 1)"),
        "target" to Schema.integer("Optional: how many times in all the user wants to reach; 0 removes it"),
        "notes" to Schema.string("Optional details"),
        "end_run" to Schema.string("yes: only after the user agreed that this change ends the current run"),
    )

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val app = ctx.app
        val today = CycleMath.today()
        val asked = args.str("streak")
        if (asked.isEmpty()) {
            val (d, wrong) = CycleTalk.draft(CycleDraft(start = today), args, today)
            if (d == null) return@withContext wrong
            val (cycle, checked) = CyclesRules.check(d, today)
            val rule = CyclesRules.rule(d, today)
            if (cycle == null || rule == null) return@withContext CycleTalk.problem(checked)
            // Said twice, or a second call for the same request: still one streak.
            CycleTalk.same(Cycles.all(app), cycle.title)?.let {
                return@withContext "Not possible to add, it is already there (to change it, pass its name in 'streak'):\n${CycleTalk.line(it)}"
            }
            return@withContext after(app, Cycles.add(app, cycle, rule), "Added.")
        }
        val (info, why) = find(app, asked)
        if (info == null) return@withContext why
        val opened = CyclesRules.draft(info)
        val (d, wrong) = CycleTalk.draft(opened, args, today)
        if (d == null) return@withContext wrong
        if (d == opened) return@withContext "Missing what to change"
        val (cycle, checked) = CyclesRules.check(d, today)
        if (cycle == null) return@withContext CycleTalk.problem(checked)
        val moved = CyclesRules.fill(d, info, System.currentTimeMillis(), opened = opened).moved
        val rule = CyclesRules.changedRule(d, opened, info)
        if (rule != null && args.str("end_run").lowercase() != "yes" && CycleTalk.endsRun(info, rule)) {
            return@withContext "Which does the user want? Not saved: this change ends the current run (${CycleMath.countText(info.state.count)}). Ask, and if they agree call again with end_run=yes"
        }
        when (Cycles.update(app, cycle, rule)) {
            CycleOutcome.SAVED -> after(app, info.cycle.id, "Changed." + moved?.let { " $it." }.orEmpty())
            CycleOutcome.STALE -> STALE
            CycleOutcome.GONE -> GONE
        }
    }
}

class CycleMarkTool : Tool {
    override val name = "streak_mark"
    override val title = "تسجيل ستريك"
    override val description =
        "Record what happened with a streak: the user did it (done), " +
            "takes back what was recorded (undo), stops it for a while (pause) or goes on (resume). One time can't be skipped: offer pause instead."
    override val parameters = Schema.obj(
        "streak" to Schema.string("The streak's name"),
        "action" to Schema.string("done | undo | pause | resume"),
        "day" to Schema.string("done/undo: today (default) | yesterday | yyyy-MM-dd. resume: the first date to ask for again"),
        "ahead_of" to Schema.string("Only after the user agreed to record it before its date: that date, as the first try named it"),
        required = listOf("streak", "action"),
    )

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val (info, why) = find(ctx.app, args.str("streak"))
        if (info == null) return@withContext why
        val day = CycleTalk.day(args.str("day"), info.state.today) ?: return@withContext "Invalid day: today, yesterday or yyyy-MM-dd"
        when (val plan = CycleTalk.plan(info, args.str("action").lowercase(), day, args.str("day").isNotEmpty(), args.str("ahead_of"))) {
            is CyclePlan.Say -> plan.text
            is CyclePlan.Do -> when (plan.act(ctx.app)) {
                CycleOutcome.SAVED -> after(ctx.app, info.cycle.id, plan.said)
                CycleOutcome.STALE -> STALE
                CycleOutcome.GONE -> GONE
            }
        }
    }
}

class CycleListTool : Tool {
    override val name = "streak_list"
    override val title = "الستريكات"
    override val description =
        "The user's streaks (ستريكات): what is due, times in a row and the last time each was done. With 'streak': that one's whole record. " +
            "Use it for 'آخر مرة سقيت الزرع إمتى' and 'الستريك بتاعي كام'."
    override val parameters = Schema.obj("streak" to Schema.string("Optional: one streak's name"))
    override val readOnly = true

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val asked = args.str("streak")
        if (asked.isEmpty()) return@withContext CycleTalk.report(Cycles.all(ctx.app), oldHabits(ctx.app).isNotEmpty())
        val (info, why) = find(ctx.app, asked)
        info?.let(CycleTalk::details) ?: why
    }
}

class CycleDeleteTool : Tool {
    override val name = "streak_delete"
    override val title = "حذف ستريك"
    override val description = "Delete a streak and its whole record for good. To stop it for a while use streak_mark with pause instead."
    override val parameters = Schema.obj("title" to Schema.string("The streak's full name, exactly as it is saved"), required = listOf("title"))
    override val requiresConfirmation = true
    override fun describe(args: JSONObject) = "حذف ستريك «${args.str("title")}» وسجله كله، ومش هيرجع"

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        // Only the very name the user just read in the question.
        val all = Cycles.all(ctx.app)
        if (all.count { CycleTalk.same(listOf(it), args.str("title")) != null } > 1) {
            return@withContext "Which one? Two streaks share this name, so the user has to delete it from the Streaks page"
        }
        val info = CycleTalk.same(all, args.str("title"))
            ?: return@withContext "No such streak by that exact name. " + if (all.isEmpty()) "There are none." else "There are: ${CycleTalk.which(all)}."
        Cycles.delete(ctx.app, info.cycle.id)
        "Deleted: ${info.cycle.title}"
    }
}
