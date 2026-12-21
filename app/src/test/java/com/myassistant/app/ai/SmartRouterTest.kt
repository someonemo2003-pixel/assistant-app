package com.myassistant.app.ai

import com.myassistant.app.agent.BrainQuestions
import com.myassistant.app.agent.Dispatcher
import com.myassistant.app.agent.Dispatcher.Kind
import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class SmartRouterTest {
    private fun model(id: String, respond: suspend () -> Unit = {}) = id to object : LlmProvider {
        override val name = id
        override suspend fun listModels() = listOf(id)
        override suspend fun complete(system: String, history: List<ChatMessage>, tools: List<ToolSpec>): ChatMessage {
            respond()
            return ChatMessage(role = Role.ASSISTANT, text = "تمام")
        }
    }

    @Test fun respectsRetryAfterDateSecondsAndResetWindows() {
        fun quota(code: Int, vararg h: String) = Quota.read(Headers.headersOf(*h), code, 1000)
        assertEquals(13_000L, quota(429, "retry-after", "12").retryAt)
        assertEquals(90_000L, quota(429, "Retry-After", "Thu, 01 Jan 1970 00:01:30 GMT").retryAt)
        assertEquals(61_000L, quota(429, "Retry-After", "bad").retryAt)
        val limit = quota(200, "x-ratelimit-remaining-requests", "0", "x-ratelimit-reset-requests", "2m59.56s")
        assertEquals(180_560L, limit.retryAt)
        assertEquals(0L, limit.remaining)
        assertEquals(1500L, quota(429, "x-ratelimit-remaining-tokens", "0", "x-ratelimit-reset-tokens", "500ms").retryAt)
        assertEquals(0L, quota(200, "x-ratelimit-reset-tokens", "2h").retryAt)
        assertEquals(1_800_000_000_000L, quota(200, "x-ratelimit-remaining-requests", "0",
            "x-ratelimit-reset-requests", "1800000000").retryAt)
        assertNull(quota(200).remaining)
    }

    @Test fun skipAndRecoverAndKeepLastAvailableUnbounded() = runBlocking {
        var now = 1000L
        val health = ProviderHealth { now }
        var hits = 0
        val slow = model("slow") { delay(170) }
        val limited = model("limited") { if (++hits == 1) throw RateLimited() }
        val router = ProviderRouter(60, health) { listOf(slow, limited) }
        suspend fun ask() = router.complete("", emptyList(), emptyList(), preferred = "limited").providerName
        assertEquals("slow", ask())
        assertEquals("HTTP 429", health["limited"].lastFailure)
        // The only remaining option is first in the configured list. No startup deadline for it.
        assertEquals("slow", router.complete("", emptyList(), emptyList()).providerName)
        assertEquals(1, hits)
        assertEquals(2, health["slow"].successes)
        now += 60_000
        assertEquals("limited", ask())
        assertEquals(2, hits)
    }

    @Test fun cancellationClearsLiveStatusWithoutPenalisingProvider() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val router = ProviderRouter { listOf(model("a") { started.complete(Unit); awaitCancellation() }) }
        val job = launch { router.complete("", emptyList(), emptyList()) }
        started.await()
        assertEquals(1, router.health.running.value["a"])
        job.cancelAndJoin()
        assertTrue(router.health.running.value.isEmpty())
        assertEquals(0, router.health["a"].attempts)
    }

    @Test fun allCoolingIsLocalAndCountersSurviveReload() = runBlocking {
        val health = ProviderHealth { 1000L }
        health.record("a", null, "HTTP 429", Quota(0, 4000, 4000))
        val router = ProviderRouter(health = health) { listOf(model("a") { error("should never call") }) }
        val error = runCatching { router.complete("", emptyList(), emptyList()) }.exceptionOrNull()
        assertTrue(error is ProviderException && error.message.orEmpty().contains("3"))
        val s = health["a"]
        assertEquals(s, BrainStats.decode(JSONObject(s.json().toString())))
        assertNull(s.remainingAt(4000))
        assertEquals(1, s.attempts)
    }

    @Test fun realHttp429DoesNotRetrySseAsJsonOrRepeatOnNextQuestion() = runBlocking {
        // Loopback only. Keep accepting so accidental compatibility retries are counted.
        val hits = AtomicInteger()
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            val worker = thread(isDaemon = true) {
                while (!server.isClosed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    socket.use {
                        val input = it.getInputStream().bufferedReader()
                        var length = 0
                        while (true) {
                            val line = input.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toInt()
                        }
                        repeat(length) { input.read() }
                        hits.incrementAndGet()
                        it.getOutputStream().write(("HTTP/1.1 429 Too Many Requests\r\nRetry-After: 90\r\n" +
                            "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray())
                    }
                }
            }
            val url = "http://127.0.0.1:${server.localPort}"
            val providers = listOf("a" to OpenAiCompatibleProvider("a", url, "", "model"),
                "b" to GeminiProvider("b", url, "", "model"), model("backup"))
            val router = ProviderRouter { providers }
            repeat(2) {
                assertEquals("backup", router.complete("", listOf(ChatMessage(role = Role.USER, text = "test")), emptyList()).providerName)
            }
            assertEquals(2, hits.get())
            val health = router.health
            assertNull(health.direct<String>("b") { error("Gemini search must respect chat cooldown") })
            val search = runCatching { health.direct("search") { Http.postJson(url, emptyMap(), JSONObject()) } }
            assertTrue(search.exceptionOrNull() is RateLimited)
            assertFalse(health.available("search"))
            assertEquals(0, health["search"].attempts)
            assertEquals(3, hits.get())
            assertTrue(router.health["a"].waitSeconds(System.currentTimeMillis()) in 80L..90L)
            assertFalse(router.health.available("b"))
            server.close()
            worker.join(1000)
        }
    }

    @Test fun backgroundPreservesPrimaryWithFallback() = runBlocking {
        val router = ProviderRouter { listOf(model("groq"), model("groq-20b"), model("cloudflare")) }
        suspend fun ask(bg: Boolean) = router.complete("", emptyList(), emptyList(), "groq", background = bg).providerName
        assertEquals("groq", ask(false))
        assertEquals("cloudflare", ask(true))
        router.health.record("cloudflare", null, "HTTP 429", null)
        router.health.record("groq-20b", null, "HTTP 429", null)
        assertEquals("groq", ask(true))
    }

    @Test fun routingRespectsTaskManualChoiceVotesAndToolResults() {
        val ids = listOf("groq", "groq-20b", "nvidia-kimi", "gemini", "cloudflare")
        val health = ProviderHealth()
        fun pick(kind: Kind, pin: String = "", image: Boolean = false, arabic: Boolean = true) =
            Dispatcher.ranked(kind, pin, pin, ids, health, image, arabic) { 500f }.first()
        assertEquals("groq-20b", pick(Kind.CHAT))
        assertEquals("groq", pick(Kind.PHONE))
        assertEquals("nvidia-kimi", pick(Kind.HARD))
        assertEquals("gemini", pick(Kind.CHAT, image = true))
        assertEquals("cloudflare", pick(Kind.HARD, "cloudflare", true))
        health.tool("groq", false)
        assertNotEquals("groq", pick(Kind.PHONE))
        assertEquals("groq", pick(Kind.PHONE, "groq"))
        health.rateEgyptian("cloudflare", 1)
        assertEquals("cloudflare", pick(Kind.CHAT))
        assertEquals("groq-20b", pick(Kind.CHAT, arabic = false))
    }

    @Test fun diagnosticsStayLocalAndDoNotExposeTheTask() = runBlocking {
        val router = ProviderRouter { listOf(model("one"), model("two")) }
        router.health.record("one", 100, null, null)
        router.health.record("two", 40, null, Quota(12, Long.MAX_VALUE, 0))
        var picked = ""
        suspend fun ask(text: String) = BrainQuestions.answer(text, router, { picked = it }) {
            JSONObject().put("ms", 9000).put("request", "sensitive")
                .put("models", JSONArray().put(JSONObject().put("provider", "one").put("ms", 8000)
                    .put("failure", "first_token_timeout")))
        }
        assertTrue(ask("أنهي عقل أسرع عندي؟")!!.contains("two"))
        assertEquals("", picked)
        assertTrue(ask("فاضلي كام طلب مجاني؟")!!.contains("12 طلب"))
        assertTrue(ask("ليه الرد اتأخر؟")!!.let { "8000" in it && "sensitive" !in it })
        router.health.record("two", null, "HTTP 429", null)
        ask("استخدم أسرع عقل متاح")
        assertEquals("one", picked)
        assertNull(ask("اكتب رسالة عن ليه الرد اتأخر"))
        assertEquals(1, router.health["one"].attempts)
    }

    @Test fun migrationAndTrustKeepExistingChoices() {
        val groq = ProviderPresets.defaults.single { it.id == "groq" }.copy(enabled = false)
        val list = ProviderPresets.extend(listOf(groq))
        assertEquals(groq, list.first())
        assertFalse(list.single { it.id == "groq-20b" }.enabled)
        assertEquals(list, ProviderPresets.extend(list))
        assertEquals("", ProviderPresets.cloudflareUrl("a/redirect"))
        assertTrue(ProviderPresets.cloudflareUrl("a".repeat(32)).endsWith("/ai/v1"))
        val experimental = groq.copy(trusted = false, enabled = true)
        assertFalse(ProviderConfig.fromJson(experimental.toJson()).enabled)
        assertTrue(ProviderConfig.fromJson(groq.toJson().apply { remove("trusted") }).trusted)
    }

    @Test fun newServicesStartUnapprovedAndOff() {
        val groq = ProviderPresets.defaults.single { it.id == "groq" }
        for (list in listOf(ProviderPresets.defaults, ProviderPresets.extend(listOf(groq)))) {
            for (id in listOf("cloudflare", "mistral", "cohere", "modelscope")) {
                val c = list.single { it.id == id }
                assertFalse("$id must wait for approval", c.trusted)
                assertFalse("$id must start off", c.enabled)
                val reloaded = ProviderConfig.fromJson(c.toJson())
                assertFalse(reloaded.trusted)
                assertFalse(reloaded.enabled)
            }
            // Same service and key as the approved Groq.
            assertTrue(list.single { it.id == "groq-20b" }.trusted)
        }
        assertTrue(ProviderPresets.original.all { it.trusted })
    }

    @Test fun probeContainsOnlyExplicitPublicQuestion() = runBlocking {
        val provider = object : LlmProvider {
            override val name = "test"
            override suspend fun listModels() = emptyList<String>()
            override suspend fun complete(system: String, history: List<ChatMessage>, tools: List<ToolSpec>): ChatMessage {
                assertTrue(tools.isEmpty())
                assertEquals("سؤال عام", history.single().text)
                assertTrue(history.single().raw.isEmpty())
                assertEquals(Role.USER, history.single().role)
                assertEquals("Answer briefly in Egyptian Arabic.", system)
                return ChatMessage(role = Role.ASSISTANT, text = "تمام")
            }
        }
        assertEquals("تمام", ProviderRouter { listOf("x" to provider) }.probe("سؤال عام").text)
    }
}
