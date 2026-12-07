package com.myassistant.app.control

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.myassistant.app.focus.AdultTrigger

/**
 * WhatsApp channels (the Updates tab) are the same open door as Telegram channels: anyone can post anything there.
 * Chats and groups work as usual; a channel, or the channel directory, closes as soon as it opens. Statuses stay.
 * Reads only when WhatsApp's screen changes (it already does for missed messages), never while scrolling or typing.
 */
object WhatsAppChannelGuard {
    val PKGS = setOf("com.whatsapp", "com.whatsapp.w4b")

    private val FOLLOWERS = Regex("\\bfollowers?\\b|متابع|متابعين|متابعون")
    private val DIRECTORY = Regex("find channels|explore channels|channel directory|البحث عن القنوات|ابحث عن قنوات|استكشاف القنوات|اكتشف القنوات|العثور على القنوات")

    private var lastAt = 0L

    fun check(svc: AccessibilityService, root: AccessibilityNodeInfo?) {
        if (root == null) return
        val now = SystemClock.uptimeMillis()
        if (now - lastAt < 700) return
        val h = svc.resources.displayMetrics.heightPixels
        val header = ArrayList<String>()
        val all = ArrayList<String>()
        val r = Rect()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 30 || all.size > 200) return
            val t = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()
            if (t.isNotEmpty()) {
                all += t
                n.getBoundsInScreen(r)
                if (r.bottom in 1..(h * 0.16).toInt()) header += t.lowercase()
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        val head = header.joinToString(" · ")
        val inChannel = FOLLOWERS.containsMatchIn(head)
        val directory = DIRECTORY.containsMatchIn(head) || (all.size < 120 && all.any { DIRECTORY.containsMatchIn(it.lowercase()) } &&
            all.count { FOLLOWERS.containsMatchIn(it.lowercase()) } >= 2)
        if (!inChannel && !directory) return
        if (header.any { AdultTrigger.matches(it) }) AdultTrigger.fire(svc, "whatsapp-channel")
        lastAt = now
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        android.widget.Toast.makeText(svc, "نوفا: قنوات واتساب مقفولة، الشاتات والجروبات شغالة عادي", android.widget.Toast.LENGTH_SHORT).show()
    }
}
