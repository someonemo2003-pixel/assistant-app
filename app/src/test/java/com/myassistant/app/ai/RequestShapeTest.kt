package com.myassistant.app.ai

import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.core.ToolCall
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RequestShapeTest {
    private fun user(t: String) = ChatMessage(role = Role.USER, text = t)
    private fun calls(vararg ids: String, text: String = "") =
        ChatMessage(role = Role.ASSISTANT, text = text, toolCalls = ids.map { ToolCall(it, "tasks_list", "{}") },
            raw = mapOf(GeminiProvider.RAW_KEY to "{}"))
    private fun result(id: String, t: String = "ok") = ChatMessage(role = Role.TOOL, text = t, toolCallId = id, toolName = "tasks_list")
    private fun reply(t: String) = ChatMessage(role = Role.ASSISTANT, text = t)
    private fun spec(name: String, size: Int = 400) = ToolSpec(name, "d".repeat(size), JSONObject())

    @Test fun unansweredCallsAndStrayResultsAreDropped() {
        val history = listOf(
            result("lost"), // its call fell out of the window
            user("مهامي"), calls("a"), // stopped before the tool ran
            user("تاني"), calls("b", "c", text = "بشوف"), result("b"), reply("تمام"),
            user("كمان"), calls("d"), reply("بين الاتنين"), result("d"), // result not right after its call
            user("مهام النهارده"),
        )
        val out = RequestShape.paired(history)
        assertEquals(listOf("مهامي", "تاني", "بشوف", "ok", "تمام", "كمان", "بين الاتنين", "مهام النهارده"), out.map { it.text })
        val partial = out.single { it.text == "بشوف" }
        assertEquals(listOf("b"), partial.toolCalls.map { it.id })
        assertFalse(GeminiProvider.RAW_KEY in partial.raw)
        assertTrue(out.none { it.role == Role.TOOL && it.toolCallId != "b" })
        // Complete pairs pass through untouched.
        val good = listOf(user("x"), calls("a", "b"), result("a"), result("b"), reply("y"))
        assertEquals(good, RequestShape.paired(good))
    }

    @Test fun readsProviderLimits() {
        val groq = "HTTP 413: Request too large for model `openai/gpt-oss-120b` in organization `org_x` service tier " +
            "`on_demand` on tokens per minute (TPM): Limit 8000, Requested 13443, please reduce your message size"
        assertTrue(RequestShape.tooLarge(groq))
        assertEquals(8000 to 13443, RequestShape.limits(groq))
        assertTrue(RequestShape.tooLarge("HTTP 400: This model's maximum context length is 8192 tokens"))
        assertFalse(RequestShape.tooLarge("HTTP 429 — المزوّد طلب ننتظر شوية"))
        assertFalse(RequestShape.tooLarge("HTTP 400: invalid request"))
    }

    @Test fun compactKeepsCurrentTurnUsedToolsAndFitsBudget() {
        val history = listOf(user("قديم ".repeat(500)), reply("رد قديم"), user("مهامي"), calls("a"), result("a", "x".repeat(5000)))
        val tools = listOf(spec("tasks_list"), spec("find_tools"), spec("alarm"), spec("calendar"), spec("files"))
        val c = RequestShape.compact("sys", history, tools, 4_000)
        assertEquals("مهامي", c.history.first().text)
        assertTrue(c.history.single { it.role == Role.TOOL }.text.length < 2_100)
        assertTrue("tasks_list" in c.tools.map { it.name })
        assertTrue("find_tools" in c.tools.map { it.name })
        assertTrue(c.tools.size < tools.size)
        assertTrue(RequestShape.size("sys", c.history, c.tools) <= 4_000)
    }

    @Test fun shortFollowUpKeepsTheHotelThatTheUserMeans() {
        val history = listOf(user("دور على فندق سيسيل في اسكندرية"), reply("لقيت فندق سيسيل، غرفة الليلة متاحة"), user("طب احجزه"))
        val tools = listOf(spec("find_tools", 100), spec("book_hotel", 100), spec("cancel_reminder", 100))
        val c = RequestShape.compact("sys", history, tools, 1_200)
        assertEquals(listOf("دور على فندق سيسيل في اسكندرية", "لقيت فندق سيسيل، غرفة الليلة متاحة", "طب احجزه"),
            c.history.map { it.text })
        assertEquals("book_hotel", c.tools.first { it.name != "find_tools" }.name)
        assertTrue(RequestShape.size("sys", c.history, c.tools) <= 1_200)
    }

    @Test fun relevantToolSurvivesAnOversizedEarlierDefinition() {
        val tools = listOf(spec("large_unrelated", 2_000), spec("find_tools", 100), spec("cancel_reminder", 180), spec("weather", 180))
        val c = RequestShape.compact("sys", listOf(user("الغي التذكير بتاع بكرة")), tools, 500)
        assertEquals(listOf("find_tools", "cancel_reminder"), c.tools.map { it.name })
        assertTrue(RequestShape.size("sys", c.history, c.tools) <= 500)
    }

    @Test fun impossibleRequiredContextFailsInsteadOfExceedingLimit() {
        try {
            RequestShape.compact("x".repeat(1_000), listOf(user("طب احجزه")), listOf(spec("find_tools", 100)), 500)
            fail("Accepted an over-budget request")
        } catch (e: IllegalArgumentException) {
            assertEquals("Required request context exceeds provider limit", e.message)
        }
    }

    @Test fun providerWithImpossibleRememberedLimitHandsOffToBackup() = runBlocking {
        val health = ProviderHealth()
        health.fit("small", 2_000)
        val small = "small" to object : LlmProvider {
            override val name = "Small"
            override suspend fun listModels() = emptyList<String>()
            override suspend fun complete(system: String, history: List<ChatMessage>, tools: List<ToolSpec>): ChatMessage =
                error("A request above the remembered limit should not be sent")
        }
        val backup = "backup" to object : LlmProvider {
            override val name = "Backup"
            override suspend fun listModels() = emptyList<String>()
            override suspend fun complete(system: String, history: List<ChatMessage>, tools: List<ToolSpec>): ChatMessage = reply("تمام")
        }
        assertEquals("Backup", ProviderRouter(health = health) { listOf(small, backup) }
            .complete("x".repeat(2_100), listOf(user("طب احجزه")), emptyList()).providerName)
    }

    @Test fun tooLargeShrinksOnceThenRemembersAndShowsShortArabic() = runBlocking {
        val health = ProviderHealth()
        val sizes = mutableListOf<Int>()
        val groq = "groq" to object : LlmProvider {
            override val name = "Groq"
            override suspend fun listModels() = emptyList<String>()
            override suspend fun complete(system: String, history: List<ChatMessage>, tools: List<ToolSpec>): ChatMessage {
                val size = RequestShape.size(system, history, tools)
                sizes += size
                if (size > 4_500) throw ProviderException("HTTP 413: Request too large ... (TPM): Limit 8000, Requested 13443")
                return reply("تمام")
            }
        }
        val history = listOf(user("قديم ".repeat(600)), reply("رد"), user("مهام النهارده"))
        val tools = (1..12).map { spec("t$it") }
        val router = ProviderRouter(health = health) { listOf(groq) }
        assertEquals("Groq", router.complete("sys", history, tools).providerName)
        assertEquals(2, sizes.size)
        // The shrink was not counted as a failure, and the next request goes compact straight away.
        assertEquals(1, health["groq"].attempts)
        assertEquals(1, health["groq"].successes)
        assertTrue(health["groq"].fitChars > 0)
        router.complete("sys", history, tools)
        assertEquals(3, sizes.size)

        // When nothing fits, the user sees a short Arabic reason, never the provider's raw error.
        val strict = "cohere" to object : LlmProvider {
            override val name = "Cohere"
            override suspend fun listModels() = emptyList<String>()
            override suspend fun complete(system: String, history: List<ChatMessage>, tools: List<ToolSpec>): ChatMessage =
                throw ProviderException("HTTP 400: invalid request: An assistant message with 'tool_calls' must be followed by tool messages")
        }
        val e = runCatching { ProviderRouter { listOf(strict) }.complete("sys", history, tools) }.exceptionOrNull()
        assertTrue(e is AllProvidersFailedException)
        assertTrue(e!!.message!!.contains("Cohere: رفض الطلب"))
        assertFalse(e.message!!.contains("tool_calls"))
    }
}
