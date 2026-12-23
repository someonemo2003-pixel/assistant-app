package com.myassistant.app.ai

import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role

/**
 * Keeps every request in a shape and size the providers accept.
 *
 * - Tool calls and their results always travel as complete pairs. A task stopped half way, a crash, or the
 *   chat window cutting between a call and its result leaves an assistant tool call with no answer (or an answer
 *   with no call); strict OpenAI-style services (Cohere, Mistral, OpenAI) reject the whole request for that.
 * - A request that is too large for a provider (Groq's free tier allows 8,000 tokens a minute) is retried once in
 *   a compact form: the current turn only, shorter tool results and fewer tool definitions.
 */
internal object RequestShape {

    /** Removes unanswered tool calls and tool results whose call is missing or not directly before them. */
    fun paired(history: List<ChatMessage>): List<ChatMessage> {
        val out = ArrayList<ChatMessage>(history.size)
        var i = 0
        while (i < history.size) {
            val m = history[i]
            when {
                m.role == Role.ASSISTANT && m.toolCalls.isNotEmpty() -> {
                    // The results that answer this message come right after it.
                    var j = i + 1
                    val results = mutableListOf<ChatMessage>()
                    while (j < history.size && history[j].role == Role.TOOL) results += history[j++]
                    val ids = m.toolCalls.map { it.id }.toSet()
                    val answered = results.filter { it.toolCallId in ids }.distinctBy { it.toolCallId }
                    val answeredIds = answered.map { it.toolCallId }.toSet()
                    val calls = m.toolCalls.filter { it.id in answeredIds }
                    when {
                        calls.size == m.toolCalls.size -> out += m
                        calls.isNotEmpty() -> out += m.copy(toolCalls = calls, raw = m.raw - GeminiProvider.RAW_KEY)
                        m.text.isNotBlank() -> out += m.copy(toolCalls = emptyList(), raw = m.raw - GeminiProvider.RAW_KEY)
                    }
                    if (calls.isNotEmpty()) out += answered.filter { r -> calls.any { it.id == r.toolCallId } }
                    i = j
                    continue
                }
                m.role == Role.TOOL -> Unit // a result with no call right before it
                else -> out += m
            }
            i++
        }
        return out
    }

    /** Rough size of a request in characters, used to compare requests against what a provider accepted before. */
    fun size(system: String, history: List<ChatMessage>, tools: List<ToolSpec>): Int =
        system.length +
            history.sumOf { m -> m.text.length + 20 + m.toolCalls.sumOf { it.name.length + it.argsJson.length + 20 } } +
            tools.sumOf { it.name.length + it.description.length + it.parameters.toString().length + 20 }

    /** True when the provider said the request was too large for it (not a rate limit to wait out). */
    fun tooLarge(message: String?): Boolean {
        val m = message.orEmpty().lowercase()
        return m.startsWith("http 413") || "request too large" in m || "context_length_exceeded" in m ||
            "maximum context length" in m || "reduce the length" in m || "too many tokens" in m
    }

    /** "Limit 8000, Requested 13443" in a provider's error: (limit, requested) tokens. */
    fun limits(message: String?): Pair<Int, Int>? {
        val m = Regex("""[Ll]imit:?\s*(\d+)[^\d]{1,40}?[Rr]equested:?\s*(\d+)""").find(message.orEmpty()) ?: return null
        val limit = m.groupValues[1].toIntOrNull() ?: return null
        val requested = m.groupValues[2].toIntOrNull() ?: return null
        return if (limit in 1 until requested) limit to requested else null
    }

    data class Compact(val history: List<ChatMessage>, val tools: List<ToolSpec>)

    private val followUp = Regex("^(?:طب|طيب|وبعدين|then|what about)(?:\\s|$)|(?:احجزه|اشتريه|افتحه|الغيه|ابعتله)", RegexOption.IGNORE_CASE)
    private val word = Regex("[\\p{L}\\p{N}]+")

    private fun terms(text: String): Set<String> = word.findAll(text.lowercase().replace('أ', 'ا').replace('إ', 'ا').replace('ة', 'ه'))
        .map { it.value }.toSet()

    private fun requestTerms(text: String): Set<String> = buildSet {
        addAll(terms(text))
        val q = text.lowercase().replace('أ', 'ا').replace('إ', 'ا')
        if (listOf("الغ", "امسح", "احذف", "cancel", "delete").any { it in q }) addAll(listOf("cancel", "delete", "remove"))
        if (listOf("تذكير", "فكرني", "reminder").any { it in q }) add("reminder")
        if (listOf("احجز", "حجز", "book", "reserve").any { it in q }) addAll(listOf("book", "reserve"))
        if (listOf("فندق", "hotel").any { it in q }) add("hotel")
        if (listOf("رساله", "رسالة", "message").any { it in q }) add("message")
        if (listOf("منبه", "alarm").any { it in q }) add("alarm")
        if (listOf("واتساب", "whatsapp").any { it in q }) add("whatsapp")
    }

    /**
     * Keeps the current turn and, for a short follow-up, the last meaningful exchange. Tool results are shortened;
     * tools used in the turn and find_tools stay, then the most relevant remaining definitions fit in [maxChars].
     * If the system and required context cannot fit, fail instead of sending an over-budget request.
     */
    fun compact(system: String, history: List<ChatMessage>, tools: List<ToolSpec>, maxChars: Int): Compact {
        val from = history.indexOfLast { it.role == Role.USER }.coerceAtLeast(0)
        val turn = history.subList(from, history.size)
        val previous = if (turn.firstOrNull()?.role == Role.USER && followUp.containsMatchIn(turn.first().text)) {
            val before = history.subList(0, from)
            val priorUser = before.indexOfLast { it.role == Role.USER }
            if (priorUser >= 0) {
                val exchange = before.subList(priorUser, before.size)
                listOfNotNull(exchange.first().copy(text = exchange.first().text.take(700), raw = emptyMap()),
                    exchange.lastOrNull { it.role == Role.ASSISTANT && it.toolCalls.isEmpty() && it.text.isNotBlank() }
                        ?.let { it.copy(text = it.text.take(700), raw = emptyMap()) })
            } else emptyList()
        } else emptyList()
        val toolIdx = turn.indices.filter { turn[it].role == Role.TOOL }
        val lastTwo = toolIdx.takeLast(2).toSet()
        fun shortened(capRecent: Int, capOlder: Int): List<ChatMessage> = turn.mapIndexed { i, m ->
            val cap = if (i in lastTwo) capRecent else capOlder
            if (m.role == Role.TOOL && m.text.length > cap) m.copy(text = m.text.take(cap) + " …(shortened)") else m
        }
        val used = paired(turn).flatMap { m -> m.toolCalls.map { it.name } }.toSet() + "find_tools"
        val must = tools.filter { it.name in used }
        var compactHistory = paired(previous + shortened(2_000, 300))
        if (size(system, compactHistory, must) > maxChars) compactHistory = paired(previous + shortened(300, 120))
        if (size(system, compactHistory, must) > maxChars) compactHistory = paired(previous + shortened(80, 80))
        if (size(system, compactHistory, must) > maxChars && previous.isNotEmpty()) {
            compactHistory = paired(previous.map { it.copy(text = it.text.take(240)) } + shortened(80, 80))
        }
        require(size(system, compactHistory, must) <= maxChars) { "Required request context exceeds provider limit" }
        var budget = maxChars - size(system, compactHistory, must)
        val query = requestTerms(turn.firstOrNull { it.role == Role.USER }?.text.orEmpty() + " " + previous.joinToString(" ") { it.text })
        fun relevance(t: ToolSpec): Int {
            val nameWords = terms(t.name.replace('_', ' '))
            return nameWords.count { it in query } * 8 + terms(t.description).count { it in query }
        }
        val rest = mutableListOf<ToolSpec>()
        val candidates = tools.withIndex().filter { it.value.name !in used }
            .sortedWith(compareByDescending<IndexedValue<ToolSpec>> { relevance(it.value) }.thenBy { it.index })
        for ((_, t) in candidates) {
            val s = size("", emptyList(), listOf(t))
            if (s > budget) continue
            rest += t
            budget -= s
        }
        return Compact(compactHistory, must + rest)
    }

    /** A short Arabic reason for the user; the provider's own error text stays out of the chat. */
    fun reason(failure: String?): String = when {
        failure == null -> "مردش"
        failure == "first_token_timeout" -> "اتأخر في الرد"
        failure == "HTTP 429" -> "وصل لحد الطلبات، هيرجع بعد شوية"
        failure == "too_large" || failure == "HTTP 413" -> "الطلب أكبر من المسموح له"
        failure == "HTTP 401" || failure == "HTTP 403" -> "المفتاح مرفوض، راجعه من الإعدادات"
        failure == "HTTP 404" -> "الموديل مش موجود، راجعه من الإعدادات"
        failure == "HTTP 400" || failure == "HTTP 422" -> "رفض الطلب"
        failure.startsWith("HTTP 5") -> "الخدمة عندها مشكلة دلوقتي"
        failure == "broken_reply" || failure == "empty_reply" -> "رجّع رد مش مفهوم"
        failure.contains("Timeout", true) -> "اتأخر في الرد"
        failure.contains("UnknownHost", true) || failure.contains("Connect", true) || failure.contains("IOException") ->
            "مفيش اتصال بالنت أو بالخدمة"
        else -> "مردش"
    }
}
