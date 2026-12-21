package com.myassistant.app.ai

import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.core.THINKING_KEY
import com.myassistant.app.core.ToolCall
import com.myassistant.app.core.newId
import org.json.JSONArray
import org.json.JSONObject

/**
 * Works with any service that speaks the OpenAI "chat/completions" format:
 * Groq, OpenRouter, OpenAI, DeepSeek, Together, Mistral, a local Ollama server...
 */
class OpenAiCompatibleProvider(
    override val name: String,
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
) : LlmProvider {

    private val base = baseUrl.trim().trimEnd('/')

    private val headers: Map<String, String>
        get() = mapOf(
            "Authorization" to "Bearer $apiKey",
            "HTTP-Referer" to "https://github.com/someonemo2003-pixel/assistant-app",
            "X-Title" to "My Assistant",
        )

    override suspend fun complete(system: String, history: List<ChatMessage>, tools: List<ToolSpec>): ChatMessage {
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        val lastUser = history.indexOfLast { it.role == Role.USER }
        var imagesAt = -1
        for ((i, m) in history.withIndex()) {
            when (m.role) {
                Role.USER -> {
                    val pics = if (i == lastUser) ImageParts.of(m) else emptyList()
                    if (pics.isEmpty()) messages.put(JSONObject().put("role", "user").put("content", m.text))
                    else {
                        val parts = JSONArray().put(JSONObject().put("type", "text").put("text", m.text))
                        pics.forEach { (mime, b64) ->
                            parts.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:$mime;base64,$b64")))
                        }
                        imagesAt = messages.length()
                        messages.put(JSONObject().put("role", "user").put("content", parts))
                    }
                }
                Role.ASSISTANT -> {
                    val o = JSONObject().put("role", "assistant").put("content", m.text)
                    if (m.toolCalls.isNotEmpty()) {
                        val calls = JSONArray()
                        m.toolCalls.forEach { c ->
                            calls.put(
                                JSONObject().put("id", c.id).put("type", "function").put(
                                    "function",
                                    JSONObject().put("name", c.name).put("arguments", c.argsJson),
                                ),
                            )
                        }
                        o.put("tool_calls", calls)
                    }
                    messages.put(o)
                }
                Role.TOOL -> messages.put(
                    JSONObject().put("role", "tool").put("tool_call_id", m.toolCallId ?: "").put("content", m.text),
                )
            }
        }

        val body = JSONObject().put("model", model).put("messages", messages)
        // OpenRouter silently drops the middle of long chats for small models ("middle-out"); keep everything.
        if ("openrouter.ai" in base) body.put("transforms", JSONArray())
        if (tools.isNotEmpty()) {
            val arr = JSONArray()
            tools.forEach { t ->
                arr.put(
                    JSONObject().put("type", "function").put(
                        "function",
                        JSONObject().put("name", t.name).put("description", t.description).put("parameters", t.parameters),
                    ),
                )
            }
            body.put("tools", arr)
        }

        val sink = modelSink()
        val res = try {
            if (sink != null) stream(body, sink) else Http.postJson("$base/chat/completions", headers, body)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException || e is RateLimited || imagesAt < 0) throw e
            // This model can't see pictures: send the words only, and say so.
            val m = messages.getJSONObject(imagesAt)
            val words = m.getJSONArray("content").getJSONObject(0).optString("text")
            m.put("content", words + "\n\n(Note: this AI model can't see pictures; tell the user to pick a model that sees images, e.g. Gemini, if the pictures matter.)")
            Http.postJson("$base/chat/completions", headers, body)
        }
        val choices = res.optJSONArray("choices")
        if (choices == null || choices.length() == 0) throw ProviderException("رد فارغ")
        val msg = choices.getJSONObject(0).getJSONObject("message")
        var text = if (msg.isNull("content")) "" else msg.optString("content")
        // Reasoning models send their thinking separately (or inside <think> tags).
        var thinking = msg.optString("reasoning_content").ifBlank { msg.optString("reasoning") }.takeIf { it != "null" }.orEmpty()
        Regex("(?s)<think>(.*?)</think>").find(text)?.let { m ->
            thinking = (thinking + "\n" + m.groupValues[1]).trim()
            text = text.removeRange(m.range)
        }

        val calls = mutableListOf<ToolCall>()
        msg.optJSONArray("tool_calls")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val fn = c.optJSONObject("function") ?: continue
                val args = when (val a = fn.opt("arguments")) {
                    is String -> a.ifBlank { "{}" }
                    is JSONObject -> a.toString()
                    else -> "{}"
                }
                calls += ToolCall(c.optString("id").ifBlank { newId() }, fn.optString("name"), args)
            }
        }
        return ChatMessage(
            role = Role.ASSISTANT, text = text.trim(), toolCalls = calls,
            raw = if (thinking.isNotBlank()) mapOf(THINKING_KEY to thinking.take(6000)) else emptyMap(),
        )
    }

    /** The same reply as a normal call, but the words show as they come. Falls back to a normal call if streaming fails early. */
    private suspend fun stream(body: JSONObject, sink: StreamSink): JSONObject {
        val attempt = kotlin.coroutines.coroutineContext[ModelAttempt]
        val pump = TextPump(sink).also { it.reset() }
        val text = StringBuilder()
        val thinking = StringBuilder()
        val calls = sortedMapOf<Int, JSONObject>()
        var got = false
        val sbody = JSONObject(body.toString()).put("stream", true)
        try {
            Sse.post("$base/chat/completions", headers, sbody) { d ->
                val o = runCatching { JSONObject(d) }.getOrNull() ?: return@post
                o.optJSONObject("error")?.let { throw ProviderException(it.optString("message", "error")) }
                val delta = o.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta") ?: return@post
                got = true
                if (!delta.isNull("content")) delta.optString("content").let { c ->
                    if (c.isNotBlank()) attempt?.token(calls.isEmpty())
                    text.append(c)
                    if (calls.isEmpty()) pump.add(c)
                }
                listOf("reasoning_content", "reasoning").forEach { k -> if (!delta.isNull(k) && delta.optString(k).isNotEmpty()) {
                    attempt?.token()
                    thinking.append(delta.optString(k))
                } }
                delta.optJSONArray("tool_calls")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val c = arr.getJSONObject(i)
                        attempt?.token()
                        val acc = calls.getOrPut(c.optInt("index", i)) { JSONObject().put("type", "function").put("function", JSONObject().put("name", "").put("arguments", "")) }
                        c.optString("id").takeIf { it.isNotBlank() && it != "null" }?.let { acc.put("id", it) }
                        c.optJSONObject("function")?.let { f ->
                            val af = acc.getJSONObject("function")
                            if (!f.isNull("name")) af.put("name", af.optString("name") + f.optString("name"))
                            if (!f.isNull("arguments")) af.put("arguments", af.optString("arguments") + f.optString("arguments"))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException || e is RateLimited || got) throw e
            pump.reset()
            return Http.postJson("$base/chat/completions", headers, body)
        }
        if (!got) return Http.postJson("$base/chat/completions", headers, body)
        pump.flush()
        val msg = JSONObject().put("role", "assistant").put("content", text.toString())
        if (thinking.isNotBlank()) msg.put("reasoning_content", thinking.toString())
        if (calls.isNotEmpty()) msg.put("tool_calls", JSONArray().apply { calls.values.forEach { put(it) } })
        return JSONObject().put("choices", JSONArray().put(JSONObject().put("message", msg)))
    }

    override suspend fun listModels(): List<String> {
        val data = Http.getJson("$base/models", headers).optJSONArray("data") ?: return emptyList()
        return (0 until data.length())
            .mapNotNull { data.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotBlank() } }
            .sorted()
    }
}
