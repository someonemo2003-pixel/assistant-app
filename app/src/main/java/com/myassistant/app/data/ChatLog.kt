package com.myassistant.app.data

import android.content.Context
import com.myassistant.app.AssistantApp
import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.update.reportTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/**
 * Writes into Nova's one chat from anywhere (a notification Nova showed, the 3-day report, a proactive note), as if it
 * were part of the conversation. Saved first, then shown live if the chat is open. Never blocks the caller.
 */
object ChatLog {
    /** Put on a notification (extras) that its text is already in the chat, so it isn't written twice. */
    const val IN_CHAT = "com.myassistant.app.IN_CHAT"

    /** The label of the morning list of updated apps. It stays on the phone: never sent to a model or used for memory. */
    const val APP_UPDATES = "🔄 تحديث التطبيقات"

    fun isLocalOnly(m: ChatMessage) = m.providerName == APP_UPDATES

    private val _added = MutableSharedFlow<ChatMessage>(extraBufferCapacity = 64)
    /** Messages added from outside the chat screen, for the open chat to show. */
    val added: SharedFlow<ChatMessage> = _added.asSharedFlow()

    /**
     * Adds [text] to the chat as a message from Nova; [from] is the small label under it (e.g. "🔔 تذكير"), and
     * [files] are shown under it as file cards (open / share).
     */
    fun post(ctx: Context, text: String, from: String, role: Role = Role.ASSISTANT, files: List<java.io.File> = emptyList()) {
        val t = text.trim()
        if (t.isEmpty()) return
        val g = (ctx.applicationContext as? AssistantApp)?.graph ?: return
        val raw = if (files.isEmpty()) emptyMap() else mapOf(
            com.myassistant.app.core.FILES_KEY to com.myassistant.app.core.Attachments.filesJson(
                files.map { com.myassistant.app.core.Attachment(it.name, it.absolutePath, "text/plain", it.length()) },
            ),
        )
        val m = ChatMessage(role = role, text = t.take(4000), providerName = from, raw = raw)
        g.appScope.launch(Dispatchers.IO) {
            runCatching { g.chats.addMessage(g.chats.mainConversation(), m) }.onSuccess { _added.tryEmit(m) }
                .reportTo(ctx.applicationContext, "رسالة ما اتحفظتش في الشات")
        }
    }

    // ---------- Nova's own notifications ----------

    private val lastText = LastTexts()

    /**
     * One of Nova's own notifications was shown (seen by the notification listener): its title and text go in the
     * chat once. Updates of the same notification with the same words are skipped.
     */
    fun fromNotification(ctx: Context, key: String, title: String, text: String) {
        val body = listOf(title.trim(), text.trim()).filter { it.isNotEmpty() }.distinct().joinToString("\n")
        if (!lastText.isNew(key, body)) return
        post(ctx, body, "🔔 إشعار")
    }
}
