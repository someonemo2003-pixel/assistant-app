package com.myassistant.app.library

/** What the editor's formatting buttons do to Markdown text (pure, for tests). */
object MarkdownEdit {
    /** Replace [start]..[end] with [replacement], then select from [selectFrom] to [selectTo]. */
    data class Change(val start: Int, val end: Int, val replacement: String, val selectFrom: Int, val selectTo: Int)

    enum class Lines { BULLETS, NUMBERS, QUOTE }

    private val HEADING = Regex("^ {0,3}(#{1,6})[ \t]+")
    private val BULLET = Regex("^([ \t]*)[-*+][ \t]+")
    private val NUMBER = Regex("^([ \t]*)\\d{1,9}[.)][ \t]+")
    private val QUOTE = Regex("^ {0,3}> ?")

    /** Puts [sign] around the selection, or takes it off when it is already there. */
    fun wrap(text: String, start: Int, end: Int, sign: String): Change {
        var a = start
        var z = end
        // Spaces at the edges stay outside: "** word **" isn't bold.
        while (a < z && text[a].isWhitespace()) a++
        while (z > a && text[z - 1].isWhitespace()) z--
        val n = sign.length
        val inside = text.substring(a, z)
        if (one(inside, sign)) {
            val bare = inside.substring(n, inside.length - n)
            return Change(a, z, bare, a, a + bare.length)
        }
        if (a >= n && z + n <= text.length && text.startsWith(sign, a - n) && text.startsWith(sign, z) && alone(text.substring(a - n, z + n), sign)) {
            return Change(a - n, z + n, inside, a - n, a - n + inside.length)
        }
        if (inside.isEmpty()) return Change(a, z, sign + sign, a + n, a + n)
        if ('\n' !in inside) return put(inside, sign).let { Change(a, z, it, a + n, a + it.length - n) }
        // Each line on its own, on and off: formatting doesn't cross an empty line.
        val rows = inside.split('\n')
        val off = rows.all { it.isBlank() || one(it.trim(), sign) }
        val done = rows.joinToString("\n") { l ->
            val t = l.trim()
            if (t.isEmpty()) l else l.replaceRange(l.indexOf(t), l.indexOf(t) + t.length, if (off) t.substring(n, t.length - n) else if (one(t, sign)) t else put(t, sign))
        }
        return Change(a, z, done, a, a + done.length)
    }

    private fun around(s: String, sign: String) = s.length >= 2 * sign.length && s.startsWith(sign) && s.endsWith(sign) && alone(s, sign)

    /** [sign] further in; a star that is half of "**" isn't one. */
    private fun further(sign: String) = if (sign == "*") Regex("(?<!\\*)\\*(?!\\*)") else Regex(Regex.escape(sign))

    /** All of [s] is inside one pair of signs. "**a** b **c**" isn't: that's two. */
    private fun one(s: String, sign: String) = around(s, sign) && !further(sign).containsMatchIn(s.substring(sign.length, s.length - sign.length))

    /** "**a** b **c**" becomes "**a b c**". */
    private fun put(s: String, sign: String) = sign + (if (around(s, sign)) further(sign).replace(s, "") else s) + sign

    /** "**x**" isn't x with single stars around it. */
    private fun alone(s: String, sign: String): Boolean {
        if (sign != "*") return true
        val lead = s.takeWhile { it == '*' }.length
        return lead == 1 || lead >= 3
    }

    fun heading(text: String, start: Int, end: Int, level: Int): Change = eachLine(text, start, end) { line, _ ->
        val m = HEADING.find(line)
        val bare = if (m == null) line else line.substring(m.value.length)
        if (m != null && m.groupValues[1].length == level || line.isBlank() && '\n' in text.substring(start, end)) bare
        else "#".repeat(level.coerceIn(1, 6)) + " " + bare
    }

    fun lines(text: String, start: Int, end: Int, kind: Lines): Change {
        val (from, to) = whole(text, start, end)
        val rows = text.substring(from, to).split('\n').filter { it.isNotBlank() }
        val has: (String) -> MatchResult? = { l -> when (kind) { Lines.BULLETS -> BULLET.find(l); Lines.NUMBERS -> NUMBER.find(l); Lines.QUOTE -> QUOTE.find(l) } }
        val off = rows.isNotEmpty() && rows.all { has(it) != null }
        return eachLine(text, start, end) { line, n ->
            when {
                line.isBlank() && rows.isNotEmpty() -> line
                off -> has(line)!!.let { m -> (if (kind == Lines.QUOTE) "" else m.groupValues[1]) + line.substring(m.value.length) }
                kind == Lines.QUOTE -> "> $line"
                else -> {
                    val old = BULLET.find(line) ?: NUMBER.find(line)
                    val indent = old?.groupValues?.get(1) ?: line.takeWhile { it == ' ' || it == '\t' }
                    val bare = line.substring(old?.value?.length ?: indent.length)
                    indent + (if (kind == Lines.BULLETS) "- " else "${n + 1}. ") + bare
                }
            }
        }
    }

    private fun whole(text: String, start: Int, end: Int): Pair<Int, Int> {
        val from = text.lastIndexOf('\n', start - 1) + 1
        val to = text.indexOf('\n', maxOf(start, if (end > start && text[end - 1] == '\n') end - 1 else end)).let { if (it < 0) text.length else it }
        return from to to
    }

    /** [change] gets each line and its number among the lines that aren't empty. */
    private fun eachLine(text: String, start: Int, end: Int, change: (String, Int) -> String): Change {
        val (from, to) = whole(text, start, end)
        var n = 0
        val old = text.substring(from, to)
        val new = old.split('\n').joinToString("\n") { l -> change(l, n).also { if (l.isNotBlank()) n++ } }
        return if (start == end) {
            val at = (start + new.length - old.length).coerceIn(from, from + new.length)
            Change(from, to, new, at, at)
        } else Change(from, to, new, from, from + new.length)
    }
}
