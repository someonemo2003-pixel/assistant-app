package com.myassistant.app.ai

import com.myassistant.app.agent.TaskTrace
import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test

class RealityRouterTest {
    private fun model(id: String, answer: suspend () -> String) = id to object : LlmProvider {
        override val name = id
        override suspend fun listModels() = emptyList<String>()
        override suspend fun complete(system: String, history: List<ChatMessage>, tools: List<ToolSpec>) =
            ChatMessage(role = Role.ASSISTANT, text = answer())
    }

    @Test fun temporaryServerFailureCanRecoverLaterInTheSameTask() = runBlocking {
        var aCalls = 0
        var bCalls = 0
        val a = model("a") { if (++aCalls == 1) throw ProviderException("HTTP 500") else "A recovered" }
        val b = model("b") { if (++bCalls == 3) throw ProviderException("HTTP 500") else "B answered" }
        val router = ProviderRouter(20) { listOf(a, b) }
        withContext(TaskTrace()) {
            assertEquals("b", router.complete("", emptyList(), emptyList(), preferred = "a").providerName)
            assertEquals("b", router.complete("", emptyList(), emptyList(), preferred = "b").providerName)
            assertEquals("a", router.complete("", emptyList(), emptyList(), preferred = "b").providerName)
        }
        assertEquals(2, aCalls)
        assertEquals(3, bCalls)
    }

    @Test fun accessFailureIsLastResortForOneTaskAndTriedAgainNextTask() = runBlocking {
        var aCalls = 0
        val a = model("a") { aCalls++; throw ProviderException("HTTP 401") }
        val b = model("b") { "تمام" }
        val router = ProviderRouter(20) { listOf(a, b) }
        withContext(TaskTrace()) {
            repeat(4) { assertEquals("b", router.complete("", emptyList(), emptyList(), preferred = "a").providerName) }
        }
        assertEquals(1, aCalls)
        withContext(TaskTrace()) {
            assertEquals("b", router.complete("", emptyList(), emptyList(), preferred = "a").providerName)
        }
        assertEquals(2, aCalls)
    }

    @Test fun timedOutBrainIsDemotedButKeepsShortDeadlineAsLastResort() = runBlocking {
        var slowCalls = 0
        var backupCalls = 0
        val slow = model("slow") { slowCalls++; delay(100); "late" }
        val backup = model("backup") { if (++backupCalls == 3) throw ProviderException("HTTP 500") else "تمام" }
        val router = ProviderRouter(20) { listOf(slow, backup) }
        withContext(TaskTrace()) {
            assertEquals("backup", router.complete("", emptyList(), emptyList()).providerName)
            assertEquals("backup", router.complete("", emptyList(), emptyList()).providerName)
            runCatching { router.complete("", emptyList(), emptyList()) }
        }
        assertEquals(2, slowCalls)
        assertEquals(3, backupCalls)
    }

    @Test fun targetLanguageAllowsCleanJapaneseOrChineseButNotMixedOutput() = runBlocking {
        val broken = "Truecaller مشasiبه وبيمنع التفاعل مع الأدوات 个案 问题 越"
        val fallback = model("fallback") { "English answer" }
        fun ask(request: String, text: String) = runBlocking {
            ProviderRouter(20) { listOf(model("first") { text }, fallback) }.complete("",
                listOf(ChatMessage(role = Role.USER, text = request)), emptyList()).providerName
        }
        assertEquals("first", ask("قول صباح الخير بالياباني", "こんにちは世界"))
        assertEquals("first", ask("ترجمها للصيني", "你好世界"))
        assertEquals("first", ask("Translate hello into Japanese", "こんにちは"))
        assertEquals("first", ask("ازاي أقول صباح الخير بالياباني؟", "صباح الخير بالياباني: おはようございます (Ohayō gozaimasu)"))
        assertEquals("first", ask("Translate good morning into Japanese", "おはようございます (Ohayou gozaimasu)"))
        assertEquals("first", ask("Translate 'I use LINE' into Japanese", "LINEを使っています"))
        assertEquals("fallback", ask("Translate Japanese into English", "こんにちは世界"))
        assertEquals("fallback", ask("مين رئيس وزراء اليابان؟", "こんにちは世界"))
        assertEquals("fallback", ask("ترجم الكلام الياباني ده للعربي", "こんにちは世界"))
        assertEquals("fallback", ask("قول صباح الخير بالياباني", broken))
    }
}
