package com.myassistant.app.gtasks

import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.str
import com.myassistant.app.ui.UiRequests
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Runs a Google Tasks call; when not connected, opens the connect screen and says so. */
private suspend fun guarded(block: suspend () -> String): String = try {
    block()
} catch (_: GoogleTasks.NotConnected) {
    UiRequests.open("tasks")
    "Google Tasks isn't connected. I opened the connect screen; tell the user to tap 'اربط' once and try again."
} catch (e: GoogleTasks.ApiError) {
    "Google Tasks error: ${e.message}"
} catch (e: java.io.IOException) {
    "No internet: ${e.message}"
}

class TasksListTool : Tool {
    override val name = "tasks_list"
    override val title = "مهام جوجل"
    override val description =
        "List the user's open tasks in Google Tasks (optionally one list by name, or 'lists' to name the lists). " +
            "Use for 'what are my tasks', 'إيه مهامي', 'ورايا إيه'."
    override val parameters = Schema.obj(
        "list" to Schema.string("List name, empty = all lists"),
        "what" to Schema.string("tasks | lists (default tasks)"),
    )

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = guarded {
        val app = ctx.app
        if (args.str("what").lowercase() == "lists") {
            return@guarded "Lists: " + GoogleTasks.lists(app).joinToString(", ") { it.title }
        }
        val lists = if (args.str("list").isBlank()) GoogleTasks.lists(app) else listOf(GoogleTasks.pickList(app, args.str("list")))
        val out = StringBuilder()
        var n = 0
        for (l in lists) {
            val ts = GoogleTasks.tasks(app, l)
            if (ts.isEmpty()) continue
            out.append("[${l.title}]\n")
            ts.sortedWith(compareBy({ it.due ?: "9999" }, { it.title })).forEach {
                n++
                out.append("- ${it.title}").append(it.due?.let { d -> " (due $d)" } ?: "")
                    .append(if (it.notes.isNotBlank()) " — ${it.notes.take(80)}" else "").append('\n')
            }
        }
        if (n == 0) "No open tasks." else "$n open tasks:\n$out"
    }
}

private val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

internal fun parseDay(s: String): String? {
    val t = s.trim().lowercase()
    if (t.isEmpty()) return null
    val c = Calendar.getInstance()
    return when (t) {
        "today", "النهارده", "اليوم" -> fmt.format(c.time)
        "tomorrow", "بكرة", "بكره", "غدا" -> { c.add(Calendar.DAY_OF_YEAR, 1); fmt.format(c.time) }
        else -> t.takeIf { Regex("""\d{4}-\d{2}-\d{2}""").matches(it) }
    }
}
