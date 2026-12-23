package com.myassistant.app.ai

import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role

/**
 * A reply that is only the word "NONE" (also "**NONE**", "None."): some models write it when they mean "nothing to say".
 * Background jobs ask for exactly that word, but in the chat it is no answer: the next brain is tried, and old ones
 * are kept out of what the models see, because a model that sees them in the chat writes more of them.
 */
internal object EmptyAnswer {
    private val none = Regex("""[\s*_`"'\[(<]*none[\s*_`"'\])>.!]*""", RegexOption.IGNORE_CASE)
    private val word = Regex("""\bnone\b""", RegexOption.IGNORE_CASE)

    fun matches(text: String): Boolean = none.matches(text)

    /** The user's own message has the word, so it can be a real answer. */
    fun expected(history: List<ChatMessage>): Boolean =
        history.lastOrNull { it.role == Role.USER }?.let { word.containsMatchIn(it.text) } == true

    /** [history] without such replies (their tool calls stay). */
    fun without(history: List<ChatMessage>): List<ChatMessage> = history.mapNotNull { m ->
        when {
            m.role != Role.ASSISTANT || !matches(m.text) -> m
            m.toolCalls.isEmpty() -> null
            else -> m.copy(text = "")
        }
    }
}
