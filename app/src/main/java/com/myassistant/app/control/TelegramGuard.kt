package com.myassistant.app.control

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.edit
import com.myassistant.app.focus.AdultTrigger

/**
 * No 18+ on Telegram, without getting in the way of the user's own chats and groups (the owner's goal):
 * - chats, groups and channels work as usual, unless the name is adult, Telegram marks the chat/media as sensitive, or
 *   it's a chat Telegram restricted for porn: those close and start the strict mode;
 * - Telegram's own "show sensitive content" switch is turned back off whenever it's seen on;
 * - bots close (porn bots are the common way in), except ones on a short allow list;
 * - global search and "similar channels" close (how new channels get found), and so do sticker/emoji packs with
 *   adult names.
 * The DNS filter can't see inside Telegram, so this is the wall there.
 *
 * The bot allow list: names added in the first 2 hours after this guard first ran count at once (the setup window);
 * after that a new name only counts 24 hours later (a cooling-off, so it can't be used in a weak moment).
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
        p.edit { putLong("first", now) }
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
        prefs(ctx).edit { putStringSet("allow", e.map { "${it.key}|${it.value}" }.toSet()) }
        return if (inSetup) "$n can be opened in Telegram from now on."
        else "$n will open in Telegram after 24 hours (new names always wait a day, so a weak moment can't use it)."
    }

    fun remove(ctx: Context, name: String): String {
        val e = entries(ctx).filterKeys { !it.equals(name.trim(), true) }
        prefs(ctx).edit { putStringSet("allow", e.map { "${it.key}|${it.value}" }.toSet()) }
        return "${name.trim()} isn't allowed in Telegram any more."
    }

    fun listText(ctx: Context): String {
        firstRun(ctx)
        val now = System.currentTimeMillis()
        val e = entries(ctx)
        if (e.isEmpty()) return "No bots are allowed in Telegram (chats, groups and channels work unless they are 18+)."
        return "Allowed in Telegram:\n" + e.entries.joinToString("\n") { (n, at) ->
            "- $n" + if (at > now) " (starts in ${(at - now) / 3_600_000 + 1} h)" else ""
        }
    }

    private val BOT = Regex("\\bbot\\b|بوت|monthly users|مستخدم شهري|مستخدمين شهريًا")
    private val DISCOVER = Regex("global search|بحث عام|البحث العام|similar channels|قنوات مشابهة|recommended channels|قنوات مقترحة|public channels")
    /** Telegram's own marks on 18+ chats and media. */
    private val SENSITIVE = Regex("sensitive content|محتوى حساس|المحتوى الحساس|may contain sensitive|pornographic|إباحي|can.t be displayed because|لا يمكن عرض")
    /** Telegram's switch that shows 18+ content (Privacy and Security). */
    private val FILTER_SWITCH = Regex("disable filtering|show sensitive content|show 18\\+|إيقاف التصفية|تعطيل التصفية|عرض المحتوى الحساس|إظهار المحتوى الحساس")
    private val PACK = Regex("stickers?|emoji pack|ملصق|ملصقات|حزمة")

    private var lastAt = 0L

    /** From the screen watcher, for Telegram's windows. */
    fun check(svc: AccessibilityService, root: AccessibilityNodeInfo?) {
        if (root == null) return
        val now = SystemClock.uptimeMillis()
        if (now - lastAt < 700) return
        firstRun(svc)
        // A relink of the shield is running: Telegram only runs so its login code can arrive; its screens stay closed.
        if (com.myassistant.app.telegram.TgShield.relinking(svc)) { close(svc, "استنى، نوفا بيرجّع حماية تليجرام"); return }
        // The account-level sweep too, when Telegram is in use (at most every 10 minutes).
        if (com.myassistant.app.telegram.TgShield.linked(svc)) runCatching {
            com.myassistant.app.telegram.TgShieldWorker.runNow(svc, 10 * 60_000L)
        }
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

        // Telegram's own 18+ switch: always back off.
        if (turnOffSensitiveSwitch(svc, root)) return

        // Discovery screens: global search results, similar/recommended channels.
        if (all.any { DISCOVER.containsMatchIn(it.lowercase()) }) {
            if (all.any { AdultTrigger.matches(it) }) AdultTrigger.fire(svc, "telegram-search")
            close(svc, "البحث العام والقنوات المقترحة مقفولين في تليجرام")
            return
        }
        // Content Telegram itself marks as 18+ (or a chat it restricted for porn).
        if (all.any { SENSITIVE.containsMatchIn(it.lowercase()) }) {
            AdultTrigger.fire(svc, "telegram-sensitive")
            close(svc, "")
            return
        }
        // A sticker or emoji pack with an adult name.
        if (all.any { PACK.containsMatchIn(it.lowercase()) } && all.take(12).any { AdultTrigger.matches(it) }) {
            AdultTrigger.fire(svc, "telegram-stickers")
            close(svc, "")
            return
        }
        if (head.isEmpty()) return
        if (AdultTrigger.matches(head)) {
            AdultTrigger.fire(svc, "telegram-chat")
            close(svc, "")
            return
        }
        if (!BOT.containsMatchIn(head)) return
        // Bots: closed unless on the list.
        val allowed = activeNames(svc)
        if (allowed.isNotEmpty() && header.any { t -> allowed.any { a -> t.lowercase().contains(a) } }) return
        close(svc, "البوتات مقفولة في تليجرام، إلا اللي في قايمتك")
    }

    /** Finds Telegram's "show sensitive content" switch; if it's on, turns it off. True when it acted. */
    private fun turnOffSensitiveSwitch(svc: AccessibilityService, root: AccessibilityNodeInfo): Boolean {
        val hits = ArrayList<AccessibilityNodeInfo>()
        fun find(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 30 || hits.size > 3) return
            val t = (n.text ?: n.contentDescription)?.toString()?.lowercase().orEmpty()
            if (t.isNotEmpty() && FILTER_SWITCH.containsMatchIn(t)) hits += n
            for (i in 0 until n.childCount) find(n.getChild(i), depth + 1)
        }
        find(root, 0)
        for (h in hits) {
            var n: AccessibilityNodeInfo? = h
            var steps = 0
            while (n != null && steps < 4 && !n.isCheckable) { n = n.parent; steps++ }
            val target = n ?: continue
            if (target.isCheckable && target.isChecked) {
                lastAt = SystemClock.uptimeMillis()
                target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                android.widget.Toast.makeText(svc, "نوفا: فلتر المحتوى الحساس في تليجرام لازم يفضل شغال", android.widget.Toast.LENGTH_SHORT).show()
                return true
            }
        }
        return false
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
