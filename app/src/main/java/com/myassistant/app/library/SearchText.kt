package com.myassistant.app.library

/**
 * Loose matching for search: no tashkeel or tatweel, one shape for alef, yeh, teh marbuta and Arabic digits, lower case.
 * Only for looking things up; what is shown and saved is always the text as it was written (pure, for tests).
 */
object SearchText {
    /** Text ready to be searched, and where each of its letters was in the text it came from. */
    class Folded(val text: String, private val from: IntArray) {
        fun span(start: Int, end: Int) = TextSpan(from[start], from[end - 1] + 1)
    }

    /** The letter to search by; 0 = left out. */
    private fun fold(c: Char): Char = when (c) {
        in '\u064B'..'\u065F', '\u0670', '\u0640', in '\u06D6'..'\u06ED', in '\u0610'..'\u061A' -> '\u0000'
        in '\u200B'..'\u200F', in '\u202A'..'\u202E', in '\u2066'..'\u2069', '\uFEFF', '\u061C' -> '\u0000'
        'أ', 'إ', 'آ', 'ٱ' -> 'ا'
        'ى', 'ی' -> 'ي'
        'ة' -> 'ه'
        'ک' -> 'ك'
        'ؤ' -> 'و'
        'ئ' -> 'ي'
        in '٠'..'٩' -> '0' + (c - '٠')
        in '۰'..'۹' -> '0' + (c - '۰')
        else -> c.lowercaseChar()
    }

    fun fold(s: CharSequence): Folded {
        val out = StringBuilder(s.length)
        val from = IntArray(s.length)
        for (i in s.indices) {
            val f = fold(s[i])
            if (f == '\u0000') continue
            from[out.length] = i
            out.append(if (f.isWhitespace()) ' ' else f)
        }
        return Folded(out.toString(), from)
    }

    fun words(query: String): List<String> = fold(query).text.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.distinct().take(8)

    /** Every place [query] is in [text], as it stands (the words next to each other). */
    fun find(text: Folded, query: String, limit: Int = 2_000): List<TextSpan> {
        val q = fold(query.trim()).text.trim()
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<TextSpan>()
        var i = text.text.indexOf(q)
        while (i >= 0 && out.size < limit) {
            out += text.span(i, i + q.length)
            i = text.text.indexOf(q, i + q.length)
        }
        return out
    }

    /** A line from around the first word found, where the words are in it, and where in [text] that is. */
    fun snippet(text: String, words: List<String>, before: Int = 30, length: Int = 140): Triple<String, List<TextSpan>, Int>? {
        val f = fold(text)
        val first = words.map { f.text.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return null
        val at = f.span(first, first + 1).start
        var a = (at - before).coerceAtLeast(0)
        if (a > 0) text.indexOf(' ', a).let { if (it in a until at) a = it + 1 }
        val z = (a + length).coerceAtMost(text.length)
        val piece = text.substring(a, z).replace('\n', ' ')
        val p = fold(piece)
        val hits = words.flatMap { w ->
            generateSequence(p.text.indexOf(w)) { i -> p.text.indexOf(w, i + w.length) }.takeWhile { it >= 0 }.map { p.span(it, it + w.length) }.toList()
        }.sortedBy { it.start }
        return Triple(piece, hits, at)
    }
}
