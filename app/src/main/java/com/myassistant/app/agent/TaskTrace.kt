package com.myassistant.app.agent

import com.myassistant.app.control.TaskLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** One request, including its local exits. Never record model prompts, headers or exception bodies. */
internal class TaskTrace : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<TaskTrace>
    private val start = System.nanoTime()
    private val stages = JSONObject()
    private val models = JSONArray()
    private val tools = JSONArray()
    private val brains = linkedSetOf<String>()
    private var step = 0
    var kind = "LOCAL"
    var end = "done"
    var firstMs: Long? = null
    var reply = ""
    fun elapsed() = (System.nanoTime() - start) / 1_000_000

    inline fun <T> stage(name: String, block: () -> T): T {
        val at = elapsed()
        return try { block() } finally { stages.put(name, elapsed() - at) }
    }

    suspend fun <T> tool(name: String, block: suspend () -> T): T {
        val at = elapsed()
        var error: String? = "exception"
        try {
            return block().also { result ->
                error = if (result is String) failurePrefixes.firstOrNull { result.startsWith(it) } else null
            }
        } finally {
            tools.put(JSONObject().put("tool", name).put("ms", elapsed() - at).put("ok", error == null)
                .put("error", error))
        }
    }

    var lastTokenMs: Long? = null
        private set

    fun nextStep() = ++step
    fun attempt(provider: String, chars: Int, specs: Int, byte: Long?, token: Long?, ms: Long, failure: String?) {
        if (failure == null) {
            brains += provider
            lastTokenMs = token
        }
        models.put(JSONObject().put("step", step).put("provider", provider)
            .put("systemChars", chars).put("specs", specs).put("firstByteMs", byte ?: JSONObject.NULL)
            .put("firstTokenMs", token ?: JSONObject.NULL).put("ms", ms).put("failure", failure))
    }

    suspend fun save(ctx: android.content.Context, request: String) {
        val ms = elapsed()
        withContext(NonCancellable + Dispatchers.IO) {
            TaskLog.add(ctx, JSONObject().put("request", request.take(200)).put("kind", kind)
                .put("brains", JSONArray(brains.toList())).put("tools", tools).put("seconds", ms / 1000)
                .put("end", end).put("reply", reply.take(200)).put("ms", ms).put("firstMs", firstMs)
                .put("stages", stages).put("models", models))
        }
    }
}

internal val failurePrefixes = listOf(
    "Error", "Unknown", "Missing", "Invalid", "No ", "Cannot", "App not found", "The user declined", "Could not",
)
