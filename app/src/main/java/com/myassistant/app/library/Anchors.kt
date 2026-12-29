package com.myassistant.app.library

/** What a mark remembers so it can be found again after the file changes. */
data class Anchor(val start: Int, val end: Int, val quote: String, val before: String, val after: String)

/**
 * Keeps marks and the reading place on their words when the file was changed elsewhere. A mark moves only when there is one
 * place it can be: two places that fit as well as each other are never guessed between (pure, for tests).
 */
object Anchors {
    private const val AROUND = 48
    private const val NEAR = 10
    /** A long selection is remembered by its two ends. */
    const val MAX_QUOTE = 2_000

    fun of(text: String, at: TextSpan) = Anchor(
        at.start, at.end, text.substring(at.start, at.end).take(MAX_QUOTE),
        text.substring((at.start - AROUND).coerceAtLeast(0), at.start), text.substring(at.end, (at.end + AROUND).coerceAtMost(text.length)),
    )

    /** Where [a] is in [text] now, or null when it isn't certain. */
    fun find(text: String, a: Anchor): TextSpan? {
        val length = a.end - a.start
        if (length <= 0) return null
        val whole = a.quote.length == length
        fun fits(i: Int) = i >= 0 && i + length <= text.length && text.startsWith(a.quote, i)
        fun left(i: Int) = text.startsWith(a.before, i - a.before.length)
        fun right(i: Int) = text.startsWith(a.after, i + length)
        // Same place, same words, same neighbours: nothing before it changed.
        if (fits(a.start) && left(a.start) && right(a.start)) return TextSpan(a.start, a.end)
        val places = ArrayList<Int>()
        var i = text.indexOf(a.quote)
        while (i >= 0 && places.size < 500) { if (fits(i) && (whole || right(i))) places += i; i = text.indexOf(a.quote, i + 1) }
        // The neighbours it had, then only the nearest letters of them. The first test that anything passes decides.
        for (n in intArrayOf(AROUND, NEAR)) {
            val b = a.before.takeLast(n)
            val f = a.after.take(n)
            fun l(at: Int) = b.isNotBlank() && text.startsWith(b, at - b.length)
            fun r(at: Int) = f.isNotBlank() && text.startsWith(f, at + length)
            val fit = places.filter { l(it) && r(it) }.ifEmpty { places.filter { l(it) || r(it) } }
            if (fit.isNotEmpty()) return fit.singleOrNull()?.let { TextSpan(it, it + length) }
        }
        val only = places.singleOrNull()?.takeIf { a.quote.length >= 12 } ?: return null
        return TextSpan(only, only + length)
    }

    /** The reading place after a change: the same words if they're there once, else the same distance through the text. */
    fun place(text: String, offset: Int, words: String, oldLength: Int): Int {
        if (words.isNotEmpty()) {
            if (text.startsWith(words, offset)) return offset
            val i = text.indexOf(words)
            if (i >= 0 && text.indexOf(words, i + 1) < 0) return i
        }
        return if (oldLength <= 0) 0 else (offset.toLong() * text.length / oldLength).toInt().coerceIn(0, text.length)
    }
}
