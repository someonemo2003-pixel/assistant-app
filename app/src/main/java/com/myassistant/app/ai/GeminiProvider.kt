package com.myassistant.app.ai

import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.core.ToolCall
import com.myassistant.app.core.newId
import org.json.JSONArray
import org.json.JSONObject

/** Google Gemini via its native REST API (free tier from aistudio.google.com). */
class GeminiProvider(
    override val name: String,
    baseUrl: String,
    private val apiKey: String,
    model: String,
) : LlmProvider {

    companion object {
        const val RAW_KEY = "gemini"
        /** Ids we invented ourselves (Gemini didn't send one) must not be echoed back. */
        private const val LOCAL_ID = "local-"
    }

    private val base = baseUrl.trim().trimEnd('/')
    private val model = model.trim().removePrefix("models/")
    private val headers get() = mapOf("x-goog-api-key" to apiKey)

    override suspend fun complete(system: String, history: List<ChatMessage>, tools: List<ToolSpec>): ChatMessage {
        val contents = JSONArray()
        var openToolTurn: JSONObject? = null
        val lastUser = history.indexOfLast { it.role == Role.USER }

        for ((i, m) in history.withIndex()) {
            when (m.role) {
                Role.USER -> {
                    val c = userContent(JSONObject().put("text", m.text))
                    // Pictures the user attached: only on the latest message (they're big).
                    if (i == lastUser) ImageParts.of(m).forEach { (mime, b64) ->
                        c.getJSONArray("parts").put(JSONObject().put("inline_data", JSONObject().put("mime_type", mime).put("data", b64)))
                    }
                    contents.put(c)
                    openToolTurn = null
                }
                Role.ASSISTANT -> {
                    // Re-send Gemini's own content verbatim when we have it (keeps thought signatures valid).
                    contents.put(m.raw[RAW_KEY]?.let { JSONObject(it) } ?: modelContent(m))
                    openToolTurn = null
                }
                Role.TOOL -> {
                    val fr = JSONObject()
                        .put("name", m.toolName ?: "tool")
                        .put("response", JSONObject().put("result", m.text))
                    m.toolCallId?.takeIf { !it.startsWith(LOCAL_ID) }?.let { fr.put("id", it) }
                    val part = JSONObject().put("functionResponse", fr)
                    val turn = openToolTurn
                    if (turn != null) {
                        turn.getJSONArray("parts").put(part)
                    } else {
                        val c = userContent(part)
                        contents.put(c)
                        openToolTurn = c
                    }
                }
            }
        }

        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
        if (tools.isNotEmpty()) {
            val decls = JSONArray()
            tools.forEach { t ->
                val d = JSONObject().put("name", t.name).put("description", t.description)
                // Gemini rejects an object schema with no properties: omit parameters for no-arg tools.
                if ((t.parameters.optJSONObject("properties")?.length() ?: 0) > 0) d.put("parameters", t.parameters)
                decls.put(d)
            }
            body.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", decls)))
        }

        val sink = modelSink()
        val res = if (sink != null) stream(body, sink) else Http.postJson("$base/models/$model:generateContent", headers, body)
        val candidates = res.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val reason = res.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            throw ProviderException("لم يرجع Gemini أي رد" + if (reason.isNotBlank()) " ($reason)" else "")
        }
        val first = candidates.getJSONObject(0)
        val content = first.optJSONObject("content")
            ?: throw ProviderException("رد فارغ من Gemini (${first.optString("finishReason")})")
        if (!content.has("role")) content.put("role", "model")

        val parts = content.optJSONArray("parts") ?: JSONArray()
        val text = StringBuilder()
        val calls = mutableListOf<ToolCall>()
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            if (p.optBoolean("thought")) continue
            p.optJSONObject("functionCall")?.let { fc ->
                calls += ToolCall(
                    id = fc.optString("id").ifBlank { LOCAL_ID + newId() },
                    name = fc.optString("name"),
                    argsJson = (fc.optJSONObject("args") ?: JSONObject()).toString(),
                )
            }
            if (!p.isNull("text")) text.append(p.optString("text"))
        }
        return ChatMessage(
            role = Role.ASSISTANT,
            text = text.toString().trim(),
            toolCalls = calls,
            raw = mapOf(RAW_KEY to content.toString()),
        )
    }

    /** Same reply as generateContent, built from the streamed pieces (signatures kept), with the words shown as they come. */
    private suspend fun stream(body: JSONObject, sink: StreamSink): JSONObject {
        val attempt = kotlin.coroutines.coroutineContext[ModelAttempt]
        val pump = TextPump(sink).also { it.reset() }
        val parts = mutableListOf<JSONObject>()
        var finish = ""
        var feedback: JSONObject? = null
        var got = false
        var sawCall = false
        try {
            Sse.post("$base/models/$model:streamGenerateContent?alt=sse", headers, body) { d ->
                val o = runCatching { JSONObject(d) }.getOrNull() ?: return@post
                o.optJSONObject("error")?.let { throw ProviderException(it.optString("message", "error")) }
                o.optJSONObject("promptFeedback")?.let { feedback = it }
                val c = o.optJSONArray("candidates")?.optJSONObject(0) ?: return@post
                got = true
                c.optString("finishReason").takeIf { it.isNotBlank() }?.let { finish = it }
                val ps = c.optJSONObject("content")?.optJSONArray("parts") ?: return@post
                for (i in 0 until ps.length()) {
                    val p = ps.optJSONObject(i) ?: continue
                    if (p.has("functionCall")) { sawCall = true; attempt?.token() }
                    if (!p.isNull("text") && p.optString("text").isNotBlank())
                        attempt?.token(!p.optBoolean("thought") && !sawCall)
                    val prev = parts.lastOrNull()
                    val mergeable = !p.isNull("text") && !p.has("functionCall") && prev != null && prev.has("text") && !prev.has("functionCall") &&
                        prev.optBoolean("thought") == p.optBoolean("thought")
                    if (mergeable) {
                        prev.put("text", prev.optString("text") + p.optString("text"))
                        p.optString("thoughtSignature").takeIf { it.isNotBlank() }?.let { prev.put("thoughtSignature", it) }
                    } else parts += JSONObject(p.toString())
                    if (!p.isNull("text") && !p.optBoolean("thought") && !sawCall) pump.add(p.optString("text"))
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException || e is RateLimited || got) throw e
            pump.reset()
            return Http.postJson("$base/models/$model:generateContent", headers, body)
        }
        if (!got && feedback == null) return Http.postJson("$base/models/$model:generateContent", headers, body)
        pump.flush()
        if (parts.isEmpty()) return JSONObject().apply { feedback?.let { put("promptFeedback", it) } }
        val content = JSONObject().put("role", "model").put("parts", JSONArray().apply { parts.forEach { put(it) } })
        return JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", content).put("finishReason", finish)))
    }

    override suspend fun listModels(): List<String> {
        val models = Http.getJson("$base/models?pageSize=200", headers).optJSONArray("models") ?: return emptyList()
        return (0 until models.length()).mapNotNull { i ->
            val m = models.optJSONObject(i) ?: return@mapNotNull null
            val methods = m.optJSONArray("supportedGenerationMethods")
            val canChat = methods == null || (0 until methods.length()).any { methods.optString(it) == "generateContent" }
            if (canChat) m.optString("name").removePrefix("models/").takeIf { it.isNotBlank() } else null
        }.sorted()
    }

    private fun userContent(part: JSONObject) =
        JSONObject().put("role", "user").put("parts", JSONArray().put(part))

    private fun modelContent(m: ChatMessage): JSONObject {
        val parts = JSONArray()
        if (m.text.isNotBlank()) parts.put(JSONObject().put("text", m.text))
        m.toolCalls.forEach { c ->
            val fc = JSONObject().put("name", c.name).put("args", runCatching { JSONObject(c.argsJson) }.getOrDefault(JSONObject()))
            if (!c.id.startsWith(LOCAL_ID)) fc.put("id", c.id)
            parts.put(JSONObject().put("functionCall", fc))
        }
        if (parts.length() == 0) parts.put(JSONObject().put("text", ""))
        return JSONObject().put("role", "model").put("parts", parts)
    }
}
