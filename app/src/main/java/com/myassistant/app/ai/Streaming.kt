package com.myassistant.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Put in the coroutine context to see the answer while it's being written: providers that can stream call [onText]
 * with the text so far ("" when a new model call starts). Tool calls aren't streamed.
 */
class StreamSink(val onText: (String) -> Unit) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<StreamSink>
}

/** Marks the one model call whose answer the user sees (the agent's main loop), so side calls don't stream. */
// (Its key must be a separate object: an object can't be its own key — it crashes when first used.)
object StreamNow : AbstractCoroutineContextElement(StreamNowKey)
object StreamNowKey : CoroutineContext.Key<StreamNow>

suspend fun streamSink(): StreamSink? = currentCoroutineContext().let { c -> if (c[StreamNowKey] != null) c[StreamSink] else null }

// Even when there is no UI sink, observe startup without leaking side calls into chat.
internal suspend fun modelSink(): StreamSink? =
    streamSink() ?: if (currentCoroutineContext()[ModelAttempt] != null) StreamSink { } else null

/** Throttles updates so the screen isn't redrawn for every word. */
class TextPump(private val sink: StreamSink) {
    private val sb = StringBuilder()
    private var last = 0L
    fun reset() { sb.setLength(0); sink.onText("") }
    fun add(s: String) {
        if (s.isEmpty()) return
        sb.append(s)
        val now = System.currentTimeMillis()
        if (now - last > 70) { last = now; sink.onText(sb.toString()) }
    }
    fun flush() = sink.onText(sb.toString())
}

object Sse {
    private val json = "application/json; charset=utf-8".toMediaType()

    /** POSTs and calls [onData] for every "data:" line of a server-sent-events reply. */
    suspend fun post(url: String, headers: Map<String, String>, body: JSONObject, onData: (String) -> Unit) = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url).post(body.toString().toRequestBody(json)).header("Accept", "text/event-stream")
        headers.forEach { (k, v) -> b.header(k, v) }
        val context = currentCoroutineContext()
        Http.exchange(Http.client.newCall(b.build())) { r ->
            if (!r.isSuccessful) {
                val t = r.body?.string().orEmpty()
                val msg = runCatching {
                    when (val e = JSONObject(t).opt("error")) { is JSONObject -> e.optString("message", t); is String -> e; else -> t }
                }.getOrDefault(t)
                throw ProviderException("HTTP ${r.code}: ${msg.take(300)}")
            }
            val src = r.body?.source() ?: throw ProviderException("رد فارغ")
            while (true) {
                context.ensureActive()
                val line = src.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val d = line.substring(5).trim()
                if (d == "[DONE]") break
                if (d.isNotEmpty()) onData(d)
            }
        }
    }
}

/** Per-attempt monotonic clock. SSE headers and keep-alives are not tokens. */
internal class ModelAttempt(private val trace: com.myassistant.app.agent.TaskTrace?) :
    AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ModelAttempt>
    private val start = System.nanoTime()
    val started = kotlinx.coroutines.CompletableDeferred<Unit>()
    @Volatile var quota: Quota? = null
    @Volatile var firstByte: Long? = null
    @Volatile var firstToken: Long? = null
    fun elapsed() = (System.nanoTime() - start) / 1_000_000
    fun token(visible: Boolean = false) {
        if (firstToken == null) {
            firstToken = elapsed()
            started.complete(Unit)
        }
        if (visible && trace != null && trace.firstMs == null) trace.firstMs = trace.elapsed()
    }
}
