package com.myassistant.app.control

import android.content.Context
import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.str
import org.json.JSONArray
import org.json.JSONObject

/**
 * Automatic replies on the user's behalf, only to people the user chose. The rules live here in the core, so no
 * module can widen them: off by default, only listed chats, never a group unless that group is listed, a pause
 * between replies and an hourly cap per chat, and only through the notification's own Reply box (nothing opens
 * on screen). Every reply is logged for the user.
 */
object AutoReply {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("auto_reply", Context.MODE_PRIVATE)

    private const val MIN_GAP_MS = 90_000L
    private const val MAX_PER_HOUR = 8

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", false)
    fun setEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("on", on).apply()

    fun people(ctx: Context): List<String> = prefs(ctx).getStringSet("people", emptySet()).orEmpty().sorted()

    fun add(ctx: Context, name: String) {
        val n = name.trim().takeIf { it.isNotEmpty() } ?: return
        prefs(ctx).edit().putStringSet("people", people(ctx).toSet() + n).apply()
    }

    fun remove(ctx: Context, name: String): Boolean {
        val cur = people(ctx)
        val hit = cur.firstOrNull { norm(it) == norm(name) } ?: return false
        prefs(ctx).edit().putStringSet("people", cur.toSet() - hit).apply()
        return true
    }

    fun norm(s: String) = s.lowercase().replace(Regex("[\\u064B-\\u0652\\u0640]"), "")
        .replace(Regex("[إأآا]"), "ا").replace('ى', 'ي').replace('ة', 'ه')
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** True if this chat is on the user's list ("أحمد" matches "أحمد علي"). */
    fun listed(ctx: Context, conversation: String): Boolean {
        val c = norm(conversation)
        if (c.isEmpty()) return false
        val words = c.split(' ').toSet()
        // Every word of the listed name must be a whole word of the chat name ("أحمد" matches "أحمد علي", not "أحمدي").
        return people(ctx).any { p -> val n = norm(p).split(' ').filter { it.isNotEmpty() }; n.isNotEmpty() && words.containsAll(n) }
    }

    /** Whether a reply to this chat would be allowed right now (and why not). */
    fun check(ctx: Context, conversation: String, group: Boolean): String? {
        if (!enabled(ctx)) return "auto replies are off"
        if (!listed(ctx, conversation)) return "this chat isn't on the user's list"
        if (group && people(ctx).none { norm(it) == norm(conversation) }) return "groups need to be listed by their exact name"
        val p = prefs(ctx)
        val key = norm(conversation)
        val now = System.currentTimeMillis()
        val times = p.getString("t_$key", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }.filter { now - it < 3_600_000L }
        if (times.isNotEmpty() && now - times.max() < MIN_GAP_MS) return "replied to this chat less than 90 seconds ago"
        if (times.size >= MAX_PER_HOUR) return "too many replies to this chat this hour"
        return null
    }

    /** Sends through the notification's Reply box. Returns a result line. */
    fun send(ctx: Context, conversation: String, text: String, group: Boolean, appHint: String = "whatsapp"): String {
        check(ctx, conversation, group)?.let { return "Not sent: $it." }
        val msg = text.trim().take(600)
        if (msg.isEmpty()) return "Not sent: empty."
        val reader = NotificationReader.current ?: return "Not sent: notification access is off."
        val c = norm(conversation)
        val target = reader.live().filter { sbn ->
            val ex = sbn.notification.extras
            val title = norm(ex.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty())
            val conv = norm(ex.getCharSequence(android.app.Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty())
            (title.contains(c) || conv.contains(c) || (c.isNotEmpty() && c.contains(title) && title.isNotEmpty())) &&
                sbn.packageName.contains(appHint.lowercase().removeSuffix("app")) &&
                sbn.notification.actions?.any { a -> a.remoteInputs?.isNotEmpty() == true } == true
        }.maxByOrNull { it.postTime } ?: return "Not sent: the message notification is gone (the user may have opened the chat)."
        if (!reader.reply(target, msg)) return "Not sent: the reply box didn't accept it."
        val p = prefs(ctx)
        val key = norm(conversation)
        val now = System.currentTimeMillis()
        val times = (p.getString("t_$key", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }.filter { now - it < 3_600_000L } + now)
        val log = JSONArray(p.getString("log", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .plus(JSONObject().put("to", conversation).put("text", msg).put("at", now)).takeLast(40)
        p.edit().putString("t_$key", times.joinToString(",")).putString("log", JSONArray(log).toString()).apply()
        return "Sent to $conversation."
    }

    fun log(ctx: Context): List<JSONObject> = JSONArray(prefs(ctx).getString("log", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
}

class AutoReplyTool : Tool {
    override val name = "auto_reply"
    override val title = "الرد التلقائي"
    override val description =
        "Automatic WhatsApp replies in the user's style to people the user chose (done by the auto-reply module). " +
            "Actions: 'status' (on/off, people, last replies), 'on', 'off', 'add' (people: comma-separated names as they " +
            "appear in WhatsApp), 'remove' (people). Only add people the user named."
    override val parameters = Schema.obj(
        "action" to Schema.string("status | on | off | add | remove"),
        "people" to Schema.string("Comma-separated names for add/remove"),
    )
    override fun needsConfirmation(args: JSONObject, ctx: ToolContext) = args.str("action").lowercase() in setOf("on", "add")
    override fun describe(args: JSONObject) = when (args.str("action").lowercase()) {
        "on" -> "تشغيل الرد التلقائي على الواتساب للناس اللي في القايمة"
        "add" -> "نوفا يرد بنفسه على: ${args.str("people")}"
        else -> title
    }

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val c = ctx.app
        val names = args.str("people").split(',', '،').map { it.trim() }.filter { it.isNotEmpty() }
        return when (args.str("action").lowercase()) {
            "on" -> { AutoReply.setEnabled(c, true); "On. People: ${AutoReply.people(c).joinToString().ifBlank { "(none yet — add some)" }}" }
            "off" -> { AutoReply.setEnabled(c, false); "Off." }
            "add" -> { names.forEach { AutoReply.add(c, it) }; AutoReply.setEnabled(c, true); "On for: ${AutoReply.people(c).joinToString()}" }
            "remove" -> names.map { if (AutoReply.remove(c, it)) "removed $it" else "$it wasn't on the list" }.joinToString("; ")
            else -> buildString {
                appendLine("Auto replies: ${if (AutoReply.enabled(c)) "on" else "off"}")
                appendLine("People: ${AutoReply.people(c).joinToString().ifBlank { "none" }}")
                val log = AutoReply.log(c).takeLast(8)
                if (log.isNotEmpty()) {
                    appendLine("Last replies:")
                    val f = java.text.SimpleDateFormat("d/M HH:mm", java.util.Locale.US)
                    log.forEach { appendLine("- ${f.format(java.util.Date(it.optLong("at")))} → ${it.optString("to")}: ${it.optString("text")}") }
                }
            }
        }
    }
}
