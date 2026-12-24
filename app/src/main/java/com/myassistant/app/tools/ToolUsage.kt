package com.myassistant.app.tools

import android.content.Context
import androidx.core.content.edit
import com.myassistant.app.core.Attachments
import com.myassistant.app.core.FILE_MARK
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Which of Nova's tools are really used (from the saved chats), and the ones the user put away. */
object ToolUsage {
    /** Never put away: memory, files, settings and the safety/lock tools. */
    val KEEP = setOf(
        "remember", "forget_memory", "search_memory", "search_chats", "web_search", "open_app", "change_setting", "app_settings", "make_file", "read_attachment",
        "tools_report", "tools_put_away", "lock_full_protection", "block_app", "telegram_allow_chat", "telegram_allowed_chats", "telegram_shield", "strict_mode", "nova_diagnosis",
        "edge_update_extension", "edge_install_crx", "edge_teach_update", "open_setup", "check_update", "remove_extra_users",
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tool_usage", Context.MODE_PRIVATE)
    fun hidden(ctx: Context): Set<String> = prefs(ctx).getStringSet("hidden", emptySet()).orEmpty()

    fun setHidden(ctx: Context, names: Set<String>) {
        prefs(ctx).edit { putStringSet("hidden", names - KEEP) }
        (ctx.applicationContext as? com.myassistant.app.AssistantApp)?.graph?.tools?.hidden = names - KEEP
    }

    data class Row(val name: String, val title: String, val times: Int, val last: Long, val module: Boolean)

    fun rows(ctx: Context, days: Int): Pair<List<Row>, Long> {
        val g = (ctx.applicationContext as com.myassistant.app.AssistantApp).graph
        val since = if (days > 0) System.currentTimeMillis() - days * 86_400_000L else 0L
        val used = g.chats.toolUsage(since)
        val core = g.tools.base.map { it.name }.toSet()
        val rows = g.tools.everything.map { t -> Row(t.name, t.title, used[t.name]?.first ?: 0, used[t.name]?.second ?: 0L, t.name !in core) }
            .sortedWith(compareByDescending<Row> { it.times }.thenBy { it.name })
        return rows to g.chats.firstMessageAt()
    }

    /** The tools report as text, with the rows and the never-used ones (for the tool and for the 3-day report). */
    fun report(ctx: Context, days: Int): Triple<String, List<Row>, List<Row>> {
        val (rows, first) = this.rows(ctx, days)
        val hidden = hidden(ctx)
        val df = SimpleDateFormat("d/M/yyyy", Locale.forLanguageTag("ar"))
        val used = rows.filter { it.times > 0 }
        // Tools of modules the user turned on stay (that's why they're on); only Nova's own unused ones are suggested.
        val never = rows.filter { it.times == 0 && !it.module && it.name !in ToolUsage.KEEP && it.name !in hidden }
        val text = buildString {
            appendLine("تقرير أدوات نوفا — ${df.format(Date())}")
            appendLine(if (days > 0) "آخر $days يوم" else "من أول محادثة (${if (first > 0) df.format(Date(first)) else "—"})")
            appendLine("إجمالي الأدوات: ${rows.size} — اتستخدم منها: ${used.size} — عمرها ما اتستخدمت: ${rows.count { it.times == 0 }}")
            appendLine()
            appendLine("المستخدمة (الأكتر الأول):")
            used.forEach { appendLine("  ${it.times}×  ${it.title} (${it.name}) — آخر مرة ${df.format(Date(it.last))}") }
            appendLine()
            appendLine("عمرها ما اتستخدمت (ممكن تتشال):")
            never.forEach { appendLine("  ${it.title} (${it.name})") }
            if (hidden.isNotEmpty()) {
                appendLine()
                appendLine("متشالة بالفعل (ترجع بـ «رجّع الأدوات»):")
                hidden.sorted().forEach { appendLine("  $it") }
            }
            appendLine()
            appendLine("ملحوظة: العدّ من المحادثات المحفوظة، والأوامر السريعة (⚡ والجمل الجاهزة) مش متحسوبة. الأدوات الأساسية والحماية مش بتتشال.")
        }
        return Triple(text, rows, never)
    }

    fun reportText(ctx: Context, days: Int): String = report(ctx, days).first
}

/** A file listing every tool: how often it ran, when last, and which never ran. */
class ToolsReportTool : Tool {
    override val name = "tools_report"
    override val title = "تقرير الأدوات"
    override val description = "Report of request latency, provider failover and Nova's own tools: how often each one was used in chats (and when last), and which were never used — " +
        "as a file the user can open/share. Use when the user asks which tools are used / to clean up tools. Then offer tools_put_away."
    override val parameters = Schema.obj("days" to Schema.integer("Look back this many days (0 = all history, default)"))

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val (text, rows, never) = ToolUsage.report(ctx.app, args.int("days") ?: 0)
        val used = rows.filter { it.times > 0 }
        val f = Attachments.writeReport(ctx.app, "تقرير-الأدوات.txt", text + com.myassistant.app.control.TaskLog.timings(ctx.app))
        "Tools: ${rows.size}, used: ${used.size}, never used and removable: ${never.size} (e.g. ${never.take(8).joinToString { it.title }}). " +
            "Tell the user briefly in Arabic and offer to put the unused ones away (tools_put_away, reversible).\n$FILE_MARK${f.absolutePath}"
    }
}

/** Puts unused tools away (the model stops seeing them; it can be undone). */
class ToolsPutAwayTool : Tool {
    override val name = "tools_put_away"
    override val title = "شيل الأدوات اللي مش مستخدمة"
    override val description = "Put away Nova's tools that were never used (or the ones named), so the model chooses better and faster; " +
        "core and protection tools always stay. restore=yes brings them all back. Reversible."
    override val parameters = Schema.obj(
        "names" to Schema.string("Comma-separated tool names to put away (optional; default: all never-used ones)"),
        "restore" to Schema.string("yes to bring every put-away tool back"),
    )
    override val requiresConfirmation = true
    override fun describe(args: JSONObject) =
        if (args.str("restore").startsWith("y")) "رجّع كل الأدوات" else "شيل الأدوات اللي عمرها ما اتستخدمت (ترجع في أي وقت)"

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        if (args.str("restore").startsWith("y")) { ToolUsage.setHidden(ctx.app, emptySet()); return@withContext "All tools are back." }
        val named = args.str("names").split(',').map { it.trim() }.filter { it.isNotBlank() }.toSet()
        val (rows, _) = ToolUsage.rows(ctx.app, 0)
        val pick = if (named.isNotEmpty()) named else rows.filter { it.times == 0 && !it.module }.map { it.name }.toSet()
        val now = ToolUsage.hidden(ctx.app) + (pick - ToolUsage.KEEP)
        ToolUsage.setHidden(ctx.app, now)
        "Put away ${(pick - ToolUsage.KEEP).size} tools (total away: ${now.size}). The model now sees ${rows.size - now.size} tools. " +
            "Say they come back any time with «رجّع الأدوات»."
    }
}
