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

    // Enough to follow a live chat, still stops two auto-repliers from looping forever.
    private const val MIN_GAP_MS = 12_000L
    private const val MAX_PER_HOUR = 30

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", false) &&
        com.myassistant.app.core.DevIsolation.allowed(com.myassistant.app.core.DevIsolation.Feature.AUTO_REPLY)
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

    // ---------- ready-made replies at set times ("away") ----------

    /** Rules: {from:"23:00", to:"07:00", days:["sat",…] (empty = every day), text:"…", scope:"list"|"all"}. */
    fun awayRules(ctx: Context): List<JSONObject> =
        runCatching { JSONArray(prefs(ctx).getString("away", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it) } } }.getOrDefault(emptyList())

    fun setAwayRules(ctx: Context, rules: List<JSONObject>) = prefs(ctx).edit().putString("away", JSONArray(rules).toString()).apply()

    private val DAY_KEYS = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat") // Calendar.SUNDAY = 1

    private fun minutes(hhmm: String): Int? {
        val p = hhmm.trim().split(':')
        val h = p.getOrNull(0)?.toIntOrNull() ?: return null
        val m = p.getOrNull(1)?.toIntOrNull() ?: 0
        return if (h in 0..23 && m in 0..59) h * 60 + m else null
    }

    /** The rule active now and when its current window started, or null. */
    fun activeAway(ctx: Context, now: Long = System.currentTimeMillis()): Pair<JSONObject, Long>? {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
        val nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        val today = DAY_KEYS[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1]
        val yesterday = DAY_KEYS[(cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7]
        for (r in awayRules(ctx)) {
            val text = r.optString("text").trim()
            // "While I'm asleep": no times, Nova knows (SleepDetector); once per chat per night.
            if (r.optString("when") == "sleep") {
                if (text.isEmpty()) continue
                val since = SleepDetector.asleepSince(ctx, now) ?: continue
                val days = r.optJSONArray("days")?.let { a -> (0 until a.length()).map { a.optString(it).lowercase() } }.orEmpty()
                if (days.isNotEmpty() && today !in days && yesterday !in days) continue
                return r to since
            }
            val from = minutes(r.optString("from")) ?: continue
            val to = minutes(r.optString("to")) ?: continue
            if (text.isEmpty() || from == to) continue
            val days = r.optJSONArray("days")?.let { a -> (0 until a.length()).map { a.optString(it).lowercase() } }.orEmpty()
            fun dayOk(d: String) = days.isEmpty() || d in days
            val (inside, startDay, startOffset) = if (from < to) {
                Triple(nowMin in from until to && dayOk(today), 0, from)
            } else if (nowMin >= from) {
                Triple(dayOk(today), 0, from) // e.g. 23:00 → midnight, started today
            } else {
                Triple(nowMin < to && dayOk(yesterday), -1, from) // after midnight, started yesterday
            }
            if (!inside) continue
            val start = (cal.clone() as java.util.Calendar).apply {
                add(java.util.Calendar.DAY_OF_MONTH, startDay)
                set(java.util.Calendar.HOUR_OF_DAY, startOffset / 60); set(java.util.Calendar.MINUTE, startOffset % 60)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            return r to start
        }
        return null
    }

    /** The ready-made reply to send to this chat now, or null (once per chat per time window). */
    fun awayReply(ctx: Context, conversation: String, group: Boolean): String? {
        if (!enabled(ctx) || group) return null
        val (rule, start) = activeAway(ctx) ?: return null
        if (rule.optString("scope", "list") != "all" && !listed(ctx, conversation)) return null
        if (prefs(ctx).getLong("away_" + norm(conversation), 0) >= start) return null
        return rule.optString("text").trim()
    }

    /** Whether a reply to this chat would be allowed right now (and why not). */
    fun check(ctx: Context, conversation: String, group: Boolean, text: String? = null, ignoreGap: Boolean = true): String? {
        if (!enabled(ctx)) return "auto replies are off"
        // A ready-made "away" reply may go to anyone the rule covers — but only its exact text, once per window.
        val away = awayReply(ctx, conversation, group)
        if (away != null && text != null && text.trim() == away) return null
        if (!listed(ctx, conversation)) return "this chat isn't on the user's list"
        if (group && people(ctx).none { norm(it) == norm(conversation) }) return "groups need to be listed by their exact name"
        val p = prefs(ctx)
        val key = norm(conversation)
        val now = System.currentTimeMillis()
        val times = p.getString("t_$key", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }.filter { now - it < 3_600_000L }
        // A reply a few seconds after the last one waits its turn (see sendInner) instead of being dropped.
        if (!ignoreGap && times.isNotEmpty() && now - times.max() < MIN_GAP_MS) return "replied to this chat a few seconds ago"
        if (times.size >= MAX_PER_HOUR) return "too many replies to this chat this hour"
        return null
    }

    /** Sends through the notification's Reply box. Returns a result line. */
    /**
     * [inApp]: when the notification is gone, a way to send inside WhatsApp itself (opens the chat and presses
     * Send). Only used when the phone is unlocked; if the user is using the phone it waits for a pause in their
     * typing, then puts them back where they were.
     */
    fun send(
        ctx: Context, conversation: String, text: String, group: Boolean, appHint: String = "whatsapp", key: String? = null,
        inApp: ((String, String) -> String)? = null, delaySeconds: Int = 0,
    ): String {
        if (!com.myassistant.app.core.DevIsolation.allowed(com.myassistant.app.core.DevIsolation.Feature.AUTO_REPLY)) {
            return "Not sent: automatic replies are off in Nova Dev (build with -PnovaDevOptIns=autoreply)"
        }
        val r = sendInner(ctx, conversation, text, group, appHint, key, inApp, delaySeconds.coerceIn(0, 60))
        if (r.startsWith("Not sent")) logFailure(ctx, conversation, r)
        return r
    }

    private fun logFailure(ctx: Context, conversation: String, why: String) {
        val p = prefs(ctx)
        val log = JSONArray(p.getString("log", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .plus(JSONObject().put("to", conversation).put("failed", why).put("at", System.currentTimeMillis())).takeLast(40)
        p.edit().putString("log", JSONArray(log).toString()).apply()
    }

    private fun sendInner(
        ctx: Context, conversation: String, text: String, group: Boolean, appHint: String, key: String?,
        inApp: ((String, String) -> String)?, delaySeconds: Int,
    ): String {
        check(ctx, conversation, group, text)?.let { return "Not sent: $it." }
        val last = prefs(ctx).getString("t_" + norm(conversation), "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }.maxOrNull() ?: 0L
        val wait = MIN_GAP_MS - (System.currentTimeMillis() - last)
        if (wait > 0) Thread.sleep(wait) // runs on a module's background thread
        val isAway = awayReply(ctx, conversation, group) == text.trim()
        val msg = text.trim().take(600)
        if (msg.isEmpty()) return "Not sent: empty."
        val reader = NotificationReader.current ?: return "Not sent: notification access is off."
        // A few seconds to cancel, from a notification, before anything goes out.
        if (delaySeconds > 0 && !waitForCancel(ctx, conversation, msg, delaySeconds)) return "Not sent: cancelled by the user."

        // Several short lines = several messages, like the user types (max 3).
        val parts = if (isAway) listOf(msg) else msg.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.take(3).ifEmpty { listOf(msg) }
        parts.forEachIndexed { i, part ->
            if (i > 0) Thread.sleep(1_300)
            deliver(ctx, reader, conversation, part, appHint, if (i == 0) key else null, inApp)?.let { why ->
                return if (i == 0) "Not sent: $why." else "Not sent (only $i of ${parts.size} parts went): $why."
            }
        }
        val p = prefs(ctx)
        val key = norm(conversation)
        val now = System.currentTimeMillis()
        val times = (p.getString("t_$key", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }.filter { now - it < 3_600_000L } + now)
        val log = JSONArray(p.getString("log", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .plus(JSONObject().put("to", conversation).put("text", msg).put("at", now)).takeLast(40)
        p.edit().putString("t_$key", times.joinToString(",")).putString("log", JSONArray(log).toString())
            .apply { if (isAway) putLong("away_$key", now) }.apply()
        return "Sent to $conversation."
    }

    /** True while this chat still has an unread notification (the user hasn't opened it). */
    fun isLive(conversation: String, appHint: String = "whatsapp"): Boolean {
        val c = norm(conversation).ifEmpty { return false }
        return NotificationReader.current?.live().orEmpty().any { sbn ->
            val ex = sbn.notification.extras
            val title = norm(ex.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty())
            val conv = norm(ex.getCharSequence(android.app.Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty())
            sbn.packageName.contains(appHint.lowercase().removeSuffix("app")) && (title.contains(c) || conv.contains(c))
        }
    }

    /** Sends one message to the chat; null when it went, else why not. */
    private fun deliver(
        ctx: Context, reader: NotificationReader, conversation: String, msg: String, appHint: String, key: String?,
        inApp: ((String, String) -> String)?,
    ): String? {
        val c = norm(conversation)
        val live = reader.live()
        fun replyable(sbn: android.service.notification.StatusBarNotification) =
            sbn.notification.actions?.any { a -> a.remoteInputs?.isNotEmpty() == true } == true
        // The exact notification the message came in (most reliable), else the newest one for this chat.
        val byKey = key?.let { k -> live.firstOrNull { it.key == k && replyable(it) } }
        val target = byKey ?: live.filter { sbn ->
            val ex = sbn.notification.extras
            val title = norm(ex.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty())
            val conv = norm(ex.getCharSequence(android.app.Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty())
            (title.contains(c) || conv.contains(c) || (c.isNotEmpty() && c.contains(title) && title.isNotEmpty())) &&
                sbn.packageName.contains(appHint.lowercase().removeSuffix("app")) && replyable(sbn)
        }.maxByOrNull { it.postTime }
        if (target != null && reader.reply(target, msg)) return null
        val why = if (target == null) "the message notification is gone" else "the reply box didn't accept it"
        if (inApp == null || !appHint.contains("whats")) return why
        val locked = ctx.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true
        if (locked) return "$why, and the phone is locked"
        val s = ScreenService.current ?: return "$why, and screen control is off"
        // The user is using the phone: don't grab the screen mid-sentence, wait for a pause in their typing (≤ 30 s).
        val giveUp = android.os.SystemClock.uptimeMillis() + 30_000
        fun typing() = android.os.SystemClock.uptimeMillis() - s.lastTypedAt < 4_000
        while (typing() && android.os.SystemClock.uptimeMillis() < giveUp) Thread.sleep(500)
        if (typing()) return "$why, and the user kept typing"
        val before = s.rootInActiveWindow?.packageName?.toString().orEmpty()
        val r = runCatching { inApp(conversation, msg) }.getOrElse { "failed: ${it.message}" }
        if (!r.startsWith("Sent")) return "$why, and sending inside WhatsApp failed ($r)"
        runCatching { backTo(ctx, s, before) }
        return null
    }

    /** After sending inside WhatsApp, puts the user back where they were (their app, their WhatsApp screen, or home). */
    private fun backTo(ctx: Context, s: ScreenService, before: String) {
        Thread.sleep(400)
        val home = ctx.packageManager.resolveActivity(
            android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0,
        )?.activityInfo?.packageName
        when {
            before.startsWith("com.whatsapp") -> s.global("back")
            before.isEmpty() || before == home -> s.global("home")
            before == "com.android.systemui" || before == ctx.packageName -> s.global("back")
            else -> {
                val open = ctx.packageManager.getLaunchIntentForPackage(before)?.addFlags(
                    android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
                )
                if (open == null || runCatching { s.startActivity(open) }.isFailure) s.global("back")
            }
        }
    }

    // ---------- a few seconds to cancel ----------

    private const val CANCEL_CHANNEL = "auto_reply_cancel"
    const val ACTION_CANCEL = "com.myassistant.app.AUTO_REPLY_CANCEL"
    private val cancelled: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    fun cancel(id: Int) { cancelled += id }

    /** Shows "sending to X… [إلغاء]" for [seconds]; false if the user cancelled. */
    private fun waitForCancel(ctx: Context, conversation: String, msg: String, seconds: Int): Boolean {
        val id = 7000 + ((conversation.hashCode() xor System.nanoTime().toInt()) and 0xffff)
        val canNotify = android.os.Build.VERSION.SDK_INT < 33 ||
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!canNotify) return true
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CANCEL_CHANNEL) == null) {
            nm.createNotificationChannel(
                android.app.NotificationChannel(CANCEL_CHANNEL, "الرد التلقائي قبل ما يتبعت", android.app.NotificationManager.IMPORTANCE_HIGH),
            )
        }
        val cancelIntent = android.app.PendingIntent.getBroadcast(
            ctx, id, android.content.Intent(ACTION_CANCEL).setPackage(ctx.packageName).putExtra("id", id),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = androidx.core.app.NotificationCompat.Builder(ctx, CANCEL_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_send)
            .setContentTitle("هيتبعت لـ $conversation خلال $seconds ثواني")
            .setContentText(msg.replace('\n', ' '))
            .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(msg))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إلغاء", cancelIntent)
            .setOngoing(true)
            .setTimeoutAfter(seconds * 1000L + 2000)
            .build()
        runCatching { androidx.core.app.NotificationManagerCompat.from(ctx).notify(id, n) }
        val until = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < until && id !in cancelled) Thread.sleep(250)
        runCatching { nm.cancel(id) }
        return !cancelled.remove(id)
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
                    log.forEach {
                        val what = if (it.has("failed")) "(${it.optString("failed")})" else it.optString("text")
                        appendLine("- ${f.format(java.util.Date(it.optLong("at")))} → ${it.optString("to")}: $what")
                    }
                }
            }
        }
    }
}

/** The "إلغاء" button on the "about to send" notification. */
class AutoReplyCancelReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: android.content.Intent) {
        if (intent.action == AutoReply.ACTION_CANCEL) AutoReply.cancel(intent.getIntExtra("id", -1))
    }
}
