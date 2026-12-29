package com.myassistant.app.agent

import com.myassistant.app.ai.ProviderRouter
import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.core.SHOWN_KEY
import com.myassistant.app.memory.ArabicText
import com.myassistant.app.memory.MemoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Gives new messages to [extract] a bit at a time: only those after [readTo], once the user wrote enough of them.
 * One run at a time: two answers close together used to read the same messages twice (two model calls, double facts).
 */
class MemoryCatchUp(
    private val since: (convId: Long, after: Long) -> List<ChatMessage>,
    private val readTo: kotlin.reflect.KMutableProperty0<Long>,
    private val extract: suspend (List<ChatMessage>) -> Int,
) {
    private val oneRun = Mutex()

    /** Returns how many facts were saved. */
    suspend fun run(convId: Long): Int = oneRun.withLock {
        val fresh = since(convId, readTo.get())
        if (fresh.count { it.role == Role.USER } < MIN_USER_MESSAGES) return 0
        val saved = extract(fresh)
        readTo.set(fresh.last().createdAt)
        saved
    }

    private companion object { const val MIN_USER_MESSAGES = 6 }
}

/**
 * When a conversation ends, asks the big brain (one request) which lasting facts about the user
 * it contained, and stores the new ones in local memory.
 */
class MemoryExtractor(private val router: ProviderRouter, private val memory: MemoryStore) {

    /** Returns how many new facts were saved. */
    suspend fun extract(messages: List<ChatMessage>): Int {
        val lines = messages
            .filter { (it.role == Role.USER || it.role == Role.ASSISTANT) && it.text.isNotBlank() }
            .filterNot { com.myassistant.app.data.ChatLog.isLocalOnly(it) }
            .filterNot { it.role == Role.ASSISTANT && com.myassistant.app.ai.EmptyAnswer.matches(it.text) }
            .takeLast(40)
            // What the user typed, without the text of files they attached or a message they quoted: that isn't about them.
            .joinToString("\n") { (if (it.role == Role.USER) "User: " else "Assistant: ") + (it.raw[SHOWN_KEY] ?: it.text).take(500) }
            .takeLast(8000)
        if (messages.count { it.role == Role.USER } < 2 || lines.isBlank()) return 0

        val knownItems = withContext(Dispatchers.IO) { memory.recent(80) }
        val known = knownItems.joinToString("\n") { "- #${it.id} ${it.text}" }
        val system = buildString {
            appendLine("You extract lasting personal facts about the user from a conversation.")
            appendLine("Keep only durable facts the user stated: their name, people in their life, preferences,")
            appendLine("work, routines, important dates, ongoing plans. Skip small talk, one-off requests, and anything")
            appendLine("already known. Skip their streaks (ستريك), daily habits, reminders and tasks, and when they did them: Nova keeps those")
            appendLine("in their own place, and a copy here would soon be wrong. Never include passwords, card numbers, or ID numbers.")
            appendLine("The Assistant lines are only context: what they say about a file, an email, a page or another person is not a fact about the user.")
            appendLine("If the user asked to forget something, never write it again.")
            appendLine("Write each fact as one short sentence in the user's language, one per line, starting with '- [category] '.")
            appendLine("category is one of: " + com.myassistant.app.memory.MemoryCategories.all.keys.joinToString(", ") + ".")
            appendLine("If the conversation shows that a known fact is no longer true (moved, changed job, new phone number, changed")
            appendLine("their mind), write the corrected fact as a new line AND add a line 'REMOVE #id' for the outdated one.")
            appendLine("Only remove facts the user clearly contradicted.")
            appendLine("If there is nothing new, reply exactly: NONE")
            if (known.isNotBlank()) {
                appendLine()
                appendLine("Already known:")
                appendLine(known)
            }
        }
        val reply = router.complete(system, listOf(ChatMessage(role = Role.USER, text = lines)), emptyList(), background = true)
        val catRegex = Regex("^\\[([a-zA-Z]+)]\\s*")
        val facts = reply.text.lines()
            .map { it.trim() }
            .filter { it.startsWith("- ") || it.startsWith("• ") }
            .map { it.drop(2).trim() }
            .filterNot { it.startsWith("REMOVE", ignoreCase = true) }
            .map { it.replace(Regex("^#\\d+\\s*"), "") }
            .map { line ->
                val m = catRegex.find(line)
                (m?.groupValues?.get(1)) to (if (m != null) line.removeRange(m.range).trim() else line)
            }
            .filter { it.second.length in 4..300 }
            .take(10)

        val knownIds = knownItems.map { it.id }.toSet()
        val removals = Regex("REMOVE\\s*#(\\d+)", RegexOption.IGNORE_CASE).findAll(reply.text)
            .mapNotNull { it.groupValues[1].toLongOrNull() }.filter { it in knownIds }.toSet().take(5)

        return withContext(Dispatchers.IO) {
            removals.forEach { runCatching { memory.delete(it) } }
            val existing = memory.recent(2000).map { ArabicText.normalizeForIndex(it.text) }.toHashSet()
            var saved = 0
            for ((cat, f) in facts) {
                if (existing.add(ArabicText.normalizeForIndex(f))) {
                    memory.add(f, com.myassistant.app.memory.MemoryCategories.normalize(cat))
                    saved++
                }
            }
            saved
        }
    }
}
