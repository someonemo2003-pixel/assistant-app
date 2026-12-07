package com.myassistant.app.control

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.myassistant.app.focus.AdultTrigger

/**
 * Telegram stays for people, not for content: chats with persons work as usual, but any channel, group or bot closes
 * at once unless the user put its name on a short allow list (college groups…). Global search and "similar channels"
 * close too. The DNS filter can't see inside Telegram, so this is the only wall there.
 *
 * The allow list: names added in the first 2 hours after this guard first ran count at once (the setup window); after
 * that a new name only counts 24 hours later (a cooling-off, so it can't be used in a weak moment). Names with adult
 * words and bots are never accepted.
 */
object TelegramGuard {
    val PKGS = setOf("org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.messenger.beta")

    private const val SETUP_WINDOW_MS = 2 * 3_600_000L
    private const val COOLING_MS = 24 * 3_600_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("telegram_guard", Context.MODE_PRIVATE)

    private fun firstRun(ctx: Context): Long {
        val p = prefs(ctx)
        val t = p.getLong("first", 0L)
        if (t > 0) return t
        val now = System.currentTimeMillis()
        p.edit().putLong("first", now).apply()
        return now
    }

    /** name → the time it starts counting. */
    private fun entries(ctx: Context): Map<String, Long> =
        prefs(ctx).getStringSet("allow", emptySet()).orEmpty().mapNotNull {
            val i = it.lastIndexOf('|'); if (i <= 0) null else it.substring(0, i) to (it.substring(i + 1).toLongOrNull() ?: 0L)
        }.toMap()

    private fun activeNames(ctx: Context): List<String> {
        val now = System.currentTimeMillis()
        return entries(ctx).filter { it.value <= now }.keys.map { it.lowercase() }
    }

    fun allow(ctx: Context, name: String): String {
        val n = name.trim().take(60)
        if (n.length < 2) return "The name is too short."
        if (AdultTrigger.matches(n)) return "REFUSED: that name isn't allowed. Tell the user kindly in one line."
        val now = System.currentTimeMillis()
        val inSetup = now - firstRun(ctx) < SETUP_WINDOW_MS
        val from = if (inSetup) now else now + COOLING_MS
        val e = entries(ctx).toMutableMap()
        if (e.keys.any { it.equals(n, true) }) return "$n is already on the list."
        e[n] = from
        prefs(ctx).edit().putStringSet("allow", e.map { "${it.key}|${it.value}" }.toSet()).apply()
        return if (inSetup) "$n can be opened in Telegram from now on."
        else "$n will open in Telegram after 24 hours (new names always wait a day, so a weak moment can't use it)."
    }

    fun remove(ctx: Context, name: String): String {
        val e = entries(ctx).filterKeys { !it.equals(name.trim(), true) }
        prefs(ctx).edit().putStringSet("allow", e.map { "${it.key}|${it.value}" }.toSet()).apply()
        return "${name.trim()} isn't allowed in Telegram any more."
    }

    fun listText(ctx: Context): String {
        firstRun(ctx)
        val now = System.currentTimeMillis()
        val e = entries(ctx)
        if (e.isEmpty()) return "No channels or groups are allowed in Telegram (chats with people work)."
        return "Allowed in Telegram:\n" + e.entries.joinToString("\n") { (n, at) ->
            "- $n" + if (at > now) " (starts in ${(at - now) / 3_600_000 + 1} h)" else ""
        }
    }

    private val CHANNEL = Regex("subscriber|مشترك|مشتركين")
    private val GROUP = Regex("\\bmembers?\\b|عضو|أعضاء|اعضاء")
    private val BOT = Regex("\\bbot\\b|بوت|monthly users|مستخدم شهري|مستخدمين شهريًا")
    private val DISCOVER = Regex("global search|بحث عام|البحث العام|similar channels|قنوات مشابهة|recommended channels|قنوات مقترحة|public channels")

    private var lastAt = 0L

    /** From the screen watcher, for Telegram's windows. */
    fun check(svc: AccessibilityService, root: AccessibilityNodeInfo?) {
        if (root == null) return
        val now = SystemClock.uptimeMillis()
        if (now - lastAt < 700) return
        firstRun(svc)
        val h = svc.resources.displayMetrics.heightPixels
        val header = ArrayList<String>()
        val all = ArrayList<String>()
        val r = Rect()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 30 || all.size > 250) return
            val t = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()
            if (t.isNotEmpty()) {
                all += t
                n.getBoundsInScreen(r)
                if (r.bottom in 1..(h * 0.16).toInt()) header += t
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        val head = header.joinToString(" · ").lowercase()

        // Discovery screens: global search results, similar/recommended channels.
        if (all.any { DISCOVER.containsMatchIn(it.lowercase()) }) {
            if (all.any { AdultTrigger.matches(it) }) AdultTrigger.fire(svc, "telegram-search")
            close(svc, "البحث العام والقنوات المقترحة مقفولين في تليجرام")
            return
        }
        if (head.isEmpty()) return
        val kind = when {
            BOT.containsMatchIn(head) -> "bot"
            CHANNEL.containsMatchIn(head) -> "channel"
            GROUP.containsMatchIn(head) -> "group"
            else -> return
        }
        if (AdultTrigger.matches(head)) {
            AdultTrigger.fire(svc, "telegram-$kind")
            close(svc, "")
            return
        }
        if (kind != "bot") {
            val allowed = activeNames(svc)
            if (allowed.isNotEmpty() && header.any { t -> allowed.any { a -> t.lowercase().contains(a) } }) return
        }
        close(svc, when (kind) {
            "bot" -> "البوتات مقفولة في تليجرام"
            "channel" -> "القنوات مقفولة في تليجرام، إلا اللي في قايمتك"
            else -> "الجروبات مقفولة في تليجرام، إلا اللي في قايمتك"
        })
    }

    private fun close(svc: AccessibilityService, msg: String) {
        lastAt = SystemClock.uptimeMillis()
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        }, 250)
        if (msg.isNotEmpty()) android.widget.Toast.makeText(svc, "نوفا: $msg", android.widget.Toast.LENGTH_SHORT).show()
    }
}
