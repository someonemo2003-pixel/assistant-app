package com.myassistant.app.control

import android.content.Context
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

/**
 * While the user is inside WhatsApp, WhatsApp shows no notification for new messages, so auto-reply never hears
 * about them. This reads the chat list on screen: a listed person's row with an unread badge = a new message,
 * handed to the modules exactly like one from a notification (without a notification key).
 */
object WhatsAppWatcher {

    private var lastScanAt = 0L
    /** "chat|last text" already handled, so a row isn't answered twice. */
    private val seen = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 200
    }

    fun onScreen(ctx: Context, root: AccessibilityNodeInfo?) {
        val pkg = root?.packageName?.toString() ?: return
        if (!pkg.startsWith("com.whatsapp")) return
        val now = SystemClock.uptimeMillis()
        if (now - lastScanAt < 1200) return
        lastScanAt = now
        if (!AutoReply.enabled(ctx) || AutoReply.people(ctx).isEmpty()) return
        runCatching { scan(ctx, root, pkg) }
    }

    private fun scan(ctx: Context, root: AccessibilityNodeInfo, pkg: String) {
        val names = root.findAccessibilityNodeInfosByViewId("$pkg:id/conversations_row_contact_name")
        for (nameNode in names) {
            if (!nameNode.isVisibleToUser) continue
            val name = nameNode.text?.toString()?.trim().orEmpty()
            if (name.isEmpty() || !AutoReply.listed(ctx, name)) continue
            val row = rowOf(nameNode, pkg) ?: continue
            val unread = row.findAccessibilityNodeInfosByViewId("$pkg:id/conversations_row_message_count")
                .firstOrNull()?.text?.toString()?.trim()?.toIntOrNull() ?: 0
            if (unread <= 0) continue
            val text = row.findAccessibilityNodeInfosByViewId("$pkg:id/single_msg_tv").firstOrNull()?.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) continue
            val mark = AutoReply.norm(name) + "|" + text
            val fresh = synchronized(seen) { (seen.put(mark, System.currentTimeMillis()) == null) }
            if (!fresh) continue
            // A notification may already have brought it in: then it's been handled.
            val store = NotificationStore.get(ctx)
            val known = store.query(System.currentTimeMillis() - 15 * 60_000L, onlyMessages = true, limit = 200)
                .any { AutoReply.norm(it.conversation.ifBlank { it.sender }) == AutoReply.norm(name) && it.text.trim() == text }
            if (known) continue
            val item = SavedNotification(0, "", pkg, "WhatsApp", name, name, text.take(1500), System.currentTimeMillis(), false, true)
            if (store.save(item)) com.myassistant.app.modules.ModuleEvents.message(ctx, item, false)
        }
    }

    /** The chat-list row around a name (the nearest parent that also holds the unread badge or last message). */
    private fun rowOf(n: AccessibilityNodeInfo, pkg: String): AccessibilityNodeInfo? {
        var p = n.parent
        repeat(4) {
            val cur = p ?: return null
            if (cur.findAccessibilityNodeInfosByViewId("$pkg:id/single_msg_tv").isNotEmpty()) return cur
            p = cur.parent
        }
        return null
    }
}
