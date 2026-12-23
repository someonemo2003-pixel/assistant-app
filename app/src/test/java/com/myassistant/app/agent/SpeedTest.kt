package com.myassistant.app.agent

import com.myassistant.app.agent.Dispatcher.Kind
import com.myassistant.app.ai.LlmProvider
import com.myassistant.app.ai.ModelAttempt
import com.myassistant.app.ai.ProviderRouter
import com.myassistant.app.ai.ToolSpec
import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.semantic.EmbedKind
import com.myassistant.app.semantic.Vectors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class SpeedTest {
    private fun model(id: String, respond: suspend () -> String) = id to object : LlmProvider {
        override val name = id
        override suspend fun listModels() = emptyList<String>()
        override suspend fun complete(system: String, history: List<ChatMessage>, tools: List<ToolSpec>) =
            ChatMessage(role = Role.ASSISTANT, text = respond())
    }

    @Test fun silentAttemptIsCancelledBeforeBackup() = runBlocking {
        var stopped = false
        val first = model("stall") { try { awaitCancellation() } finally { stopped = true } }
        val backup = model("next") { assertTrue(stopped); "تمام" }
        val router = ProviderRouter(200) { listOf(first, backup) }
        val attempts = mutableListOf<String?>()
        val answer = withTimeout(3000) {
            router.complete("", emptyList(), emptyList()) { _, failed -> attempts += failed }
        }
        assertEquals("next", answer.providerName)
        assertEquals(listOf(null, "stall"), attempts)
    }

    @Test fun streamingCanOutliveStartupBudget() = runBlocking {
        val stream = model("stream") {
            checkNotNull(kotlinx.coroutines.currentCoroutineContext()[ModelAttempt]).token()
            delay(350)
            "تمام"
        }
        val router = ProviderRouter(200) { listOf(stream) }
        assertEquals("stream", router.complete("", emptyList(), emptyList()).providerName)
    }

    @Test fun lastProviderIsNotCutAtStartupBudget() = runBlocking {
        val slow = model("slow") { delay(350); "تمام" }
        val router = ProviderRouter(200) { listOf(slow) }
        assertEquals("slow", router.complete("", emptyList(), emptyList()).providerName)
    }

    @Test fun userCancellationDoesNotTryAnotherProvider() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val first = model("stall") { started.complete(Unit); awaitCancellation() }
        var retried = false
        val router = ProviderRouter { listOf(first, model("next") { retried = true; "ok" }) }
        val job = launch { router.complete("", emptyList(), emptyList()) }
        withTimeout(3000) { started.await() }
        job.cancelAndJoin()
        assertFalse(retried)
    }

    @Test fun intentAndExplicitSelectionBeatLengthAndSpeed() {
        val greeting = "ممكن يا نوفا تقولي صباح الخير النهارده"
        assertEquals(Kind.CHAT, Dispatcher.byWords(greeting))
        assertEquals(Kind.PHONE, Dispatcher.byWords("فكرني بكرة الساعة 5"))
        assertEquals(Kind.HARD, Dispatcher.byWords("اشرحلي النسبية ببساطة"))
        for (t in listOf("رد عليه وقوله تمام", "رد على أحمد وقوله جاي", "انهي المكالمة", "إتصل بماما", "امسح التذكير بتاع بكرة", "الغي المنبه", "صحّيني بدري",
            "ابعت إيميل لـ sara@example.com وقولها الاجتماع اتأجل", "ابعت إيميل لـ plan@example.com وقولهم تمام", "ممكن تصحيني الساعة 7", "رد على بابا"))
            assertEquals(t, Kind.PHONE, Dispatcher.byWords(t))
        for (t in listOf("رد عليا يا نوفا", "رد على سؤالي", "شكل الغيوم حلو", "رد عليّ بالعربي", "رد عليّ بسرعة", "رد علي يا نوفا", "شكراً إنك بتنصحيني"))
            assertEquals(t, Kind.CHAT, Dispatcher.byWords(t))
        assertTrue("add_reminder" in Dispatcher.simpleTools("فكرني بكرة الساعة 5").orEmpty())
        assertNull(Dispatcher.simpleTools("فكرني بكرة الساعة 5 وافتح واتساب"))
        val ids = listOf("nvidia-kimi", "groq", "gemini")
        fun route(kind: Kind, chat: String = "") = Dispatcher.preferred(kind, chat, "", ids) {
            if (it == "gemini") 400f else 700f
        }
        assertEquals("groq", Dispatcher.preferred(Kind.CHAT, "", "", ids).first())
        assertEquals("gemini", route(Kind.CHAT).first())
        assertEquals("gemini", route(Kind.PHONE).first())
        assertEquals("nvidia-kimi", route(Kind.HARD).first())
        assertEquals("nvidia-kimi", route(Kind.CHAT, "nvidia-kimi").first())
        assertEquals(ids.toSet(), route(Kind.CHAT).toSet())
    }

    @Test fun cachedToolVectorsSurviveRestartAndInvalidateOnChange() = runBlocking {
        val dir = Files.createTempDirectory("dispatch").toFile()
        try {
            val v = FloatArray(Vectors.DIM) { it.toFloat() }
            val key = DispatchVectors.key("tool", "old", EmbedKind.DOCUMENT)
            DispatchVectors(dir).warm(key) { v }
            val restarted = DispatchVectors(dir)
            restarted.warm(key) { error("unexpected inference") }
            assertArrayEquals(v, restarted.get(key), 0f)
            assertNull(restarted.get(DispatchVectors.key("tool", "new", EmbedKind.DOCUMENT)))
        } finally {
            dir.deleteRecursively()
        }
    }
}
