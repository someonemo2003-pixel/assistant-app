package com.myassistant.app.ai

import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.memory.ArabicText

/**
 * Keeps every request in a shape and size the providers accept.
 *
 * - Tool calls and their results always travel as complete pairs. A task stopped half way, a crash, or the
 *   chat window cutting between a call and its result leaves an assistant tool call with no answer (or an answer
 *   with no call); strict OpenAI-style services (Cohere, Mistral, OpenAI) reject the whole request for that.
 * - A request that is too large for a provider (Groq's free tier allows 8,000 tokens a minute) is retried once in
 *   a compact form: the current turn and the exchange before it, shorter tool results and fewer tool definitions.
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

    /** Starts the list of hidden tools in find_tools' description: the first thing to go when a request is too large. */
    const val NOT_SHOWN = " Not shown now: "

    data class Compact(val history: List<ChatMessage>, val tools: List<ToolSpec>)

    private const val PREVIOUS_CHARS = 700
    /** Both the action and the thing named in the tool's own name (12 + 8 in [relevance]). */
    private const val NEEDED = 20

    /** Tool words and the Arabic for them: what the user wants done, and what it is about. */
    private val actions = stems(
        "open" to "افتح", "cancel delete remove" to "الغي|امسح|احذف|شيل", "send" to "ابعت|ارسل", "reply" to "رد",
        "call" to "كلم|اتصل", "play" to "شغل", "book reserve" to "احجز", "block" to "امنع|احظر", "search" to "دور|ابحث",
        "add" to "ضيف|زود",
    )
    private val things = stems(
        "reminder" to "تذكير|فكر", "alarm" to "منبه|صحي", "timer" to "تايمر|موقت", "message" to "رساله|رسايل", "whatsapp" to "واتساب|واتس",
        "email" to "ايميل|ايميلات", "event" to "ميعاد|موعد|مواعيد", "weather" to "جو|طقس", "contact" to "رقم", "file" to "ملف|ملفات",
        "location" to "مكان|موقع", "hotel" to "فندق", "task tasks" to "مهام|مهمه|تاسك|تاسكات",
    )
    private val word = Regex("[\\p{L}\\p{N}]+")

    /** Matches whole words with the usual prefixes and endings, so «الغالي» isn't "cancel" and "facebook" isn't "book". */
    private fun stems(vararg words: Pair<String, String>) = words.map { (english, arabic) ->
        english.split(' ') to Regex("(?:و|ف)?(?:ال|بال|لل|ل|ب)?(?:$arabic)(?:ي|ني|لي|لنا|ه|ها|هم|له|لها|هاله|هالها|هالي|هوله)?")
    }

    private fun words(text: String): Set<String> = word.findAll(ArabicText.fold(text)).map { it.value }.toSet()

    private fun List<Pair<List<String>, Regex>>.namedIn(said: Set<String>): Set<String> =
        filter { (english, arabic) -> said.any { it in english || arabic.matches(it) } }.flatMap { it.first }.toSet()

    /** How well a tool fits: what to do counts more than what it is about, and this message more than the one before. */
    private fun relevance(now: String, before: String): (ToolSpec) -> Int {
        val said = words(now)
        val doing = actions.namedIn(said)
        val about = said + things.namedIn(said)
        val earlier = words(before).let { it + things.namedIn(it) }
        fun points(w: String): Int = when (w) { in doing -> 12; in about -> 8; in earlier -> 4; else -> 0 }
        return { t ->
            words(t.name.replace('_', ' ')).sumOf(::points) +
                words(t.description).count { it in doing || it in about }
        }
    }

    /** The request before this one and its last answer, as text only, cut to fit [room]. Empty when there's no useful room. */
    private fun previous(before: List<ChatMessage>, room: Int): List<ChatMessage> {
        val start = before.indexOfLast { it.role == Role.USER && it.text.isNotBlank() }
        if (start < 0) return emptyList()
        val asked = before[start]
        val answer = before.drop(start + 1).lastOrNull { it.role == Role.ASSISTANT && it.toolCalls.isEmpty() && it.text.isNotBlank() }
        val text = room - if (answer == null) 20 else 40
        if (text < 40) return emptyList()
        // Half each, and what one doesn't need goes to the other.
        val askedMax = minOf(PREVIOUS_CHARS, maxOf(text / 2, text - minOf(answer?.text?.length ?: 0, PREVIOUS_CHARS)))
        val askedText = asked.text.take(askedMax)
        val answerText = answer?.text?.take(minOf(PREVIOUS_CHARS, text - askedText.length))
        return listOfNotNull(
            asked.copy(text = askedText, raw = emptyMap()),
            answerText?.let { answer.copy(text = it, raw = emptyMap()) },
        )
    }

    /**
     * The current turn with tool results shortened, the exchange before it when there's room (so «وبكام؟» still has its
     * subject), and the tool definitions that fit in [maxChars]: tools already used in this turn and find_tools always,
     * then the most relevant ones. [maxChars] is an estimate, so when even the current turn is over it, the smallest form
     * is returned anyway and the provider decides.
     */
    fun compact(system: String, history: List<ChatMessage>, allTools: List<ToolSpec>, maxChars: Int): Compact {
        val tools = allTools.map { if (NOT_SHOWN in it.description) it.copy(description = it.description.substringBefore(NOT_SHOWN)) else it }
        val from = history.indexOfLast { it.role == Role.USER }.coerceAtLeast(0)
        val turn = history.subList(from, history.size)
        val lastTwo = turn.indices.filter { turn[it].role == Role.TOOL }.takeLast(2).toSet()
        fun shortened(recent: Int, older: Int): List<ChatMessage> = paired(turn.mapIndexed { i, m ->
            val cap = if (i in lastTwo) recent else older
            if (m.role == Role.TOOL && m.text.length > cap) m.copy(text = m.text.take(cap) + " …(shortened)") else m
        })
        val calls = paired(turn).flatMap { it.toolCalls }
        val used = calls.map { it.name }.toSet() + "find_tools"
        val must = tools.filter { it.name in used }
        val current = sequenceOf(2_000 to 300, 300 to 120, 80 to 80).map { (recent, older) -> shortened(recent, older) }
            .let { forms -> forms.firstOrNull { size(system, it, must) <= maxChars } ?: forms.last() }
        val room = maxChars - size(system, current, must)
        // Half the room is plenty for a normal exchange; with little room, understanding the request comes before extra tools.
        val before = previous(history.subList(0, from), if (must.size == tools.size) room else maxOf(room / 2, minOf(room, 400)))
        val compactHistory = before + current
        var budget = maxChars - size(system, compactHistory, must)
        val looked = calls.filter { it.name == "find_tools" }.joinToString(" ") { it.argsJson }
        val fits = relevance(turn.firstOrNull()?.text.orEmpty() + " " + looked, before.joinToString(" ") { it.text })
        val keep = used.toMutableSet()
        for ((i, t) in tools.filter { it.name !in used }.sortedByDescending(fits).withIndex()) {
            val s = size("", emptyList(), listOf(t))
            // The one tool that does what was asked, to what was asked about, comes even with no room left (a little over the
            // estimate): without it the model can only say it can't.
            val needed = i == 0 && fits(t) >= NEEDED && s <= maxChars / 10
            if (s > budget && !needed) continue
            keep += t.name
            budget -= s
        }
        return Compact(compactHistory, tools.filter { it.name in keep })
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
