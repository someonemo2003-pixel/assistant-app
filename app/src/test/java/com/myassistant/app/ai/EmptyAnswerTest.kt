package com.myassistant.app.ai

import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.core.ToolCall
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmptyAnswerTest {
    private fun user(t: String) = ChatMessage(role = Role.USER, text = t)
    private fun nova(t: String, calls: List<ToolCall> = emptyList()) = ChatMessage(role = Role.ASSISTANT, text = t, toolCalls = calls)

    private class Fake(override val name: String, val answer: ChatMessage) : LlmProvider {
        var seen: List<ChatMessage> = emptyList()
        override suspend fun listModels() = emptyList<String>()
        override suspend fun complete(system: String, history: List<ChatMessage>, tools: List<ToolSpec>): ChatMessage {
            seen = history
            return answer
        }
    }

    private val walk = listOf(user("عاوز streak"), nova("**NONE**"), user("السير يوميا لمدة ساعة"))

    @Test fun matchesOnlyTheLoneWord() {
        listOf("NONE", "**NONE**", " None.\n", "\"none\"", "[NONE]").forEach { assertTrue(it, EmptyAnswer.matches(it)) }
        listOf("", "None of them", "تمام", "NONE تمام", "Nonetheless").forEach { assertFalse(it, EmptyAnswer.matches(it)) }
    }

    @Test fun chatGoesToTheNextBrainAndForgetsOldOnes() = runBlocking {
        val cohere = Fake("Cohere", nova("**NONE**"))
        val gemini = Fake("Gemini", nova("تمام، ساعة مشي كل يوم."))
        val router = ProviderRouter { listOf("cohere" to cohere, "gemini" to gemini) }
        val reply = withContext(StreamNow) { router.complete("sys", walk, emptyList()) }
        assertEquals("Gemini", reply.providerName)
        assertEquals("تمام، ساعة مشي كل يوم.", reply.text)
        assertEquals(listOf("عاوز streak", "السير يوميا لمدة ساعة"), gemini.seen.map { it.text })
    }

    @Test fun toolCallsAreKeptWithoutTheWord() = runBlocking {
        val cohere = Fake("Cohere", nova("NONE", listOf(ToolCall("1", "log_habit", "{}"))))
        val reply = withContext(StreamNow) { ProviderRouter { listOf("cohere" to cohere) }.complete("sys", walk, emptyList()) }
        assertEquals("", reply.text)
        assertEquals(1, reply.toolCalls.size)
    }

    @Test fun realUsesOfTheWordStillWork() = runBlocking {
        val brain = Fake("Cohere", nova("NONE"))
        val router = ProviderRouter { listOf("cohere" to brain) }
        // A background job that asked for the word.
        assertEquals("NONE", router.complete("reply exactly: NONE", walk, emptyList(), background = true).text)
        // The user asked about the word itself.
        assertEquals("NONE", withContext(StreamNow) { router.complete("sys", listOf(user("اكتب كلمة none")), emptyList()) }.text)
    }
}
