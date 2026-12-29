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
        if (inside.length >= 2 * n && inside.startsWith(sign) && inside.endsWith(sign) && alone(inside, sign)) {
            val bare = inside.substring(n, inside.length - n)
            return Change(a, z, bare, a, a + bare.length)
        }
        if (a >= n && z + n <= text.length && text.startsWith(sign, a - n) && text.startsWith(sign, z) && alone(text.substring(a - n, z + n), sign)) {
            return Change(a - n, z + n, inside, a - n, a - n + inside.length)
        }
        // Each line on its own: formatting doesn't cross an empty line.
        val done = inside.split('\n').joinToString("\n") { l -> if (l.isBlank()) l else sign + l + sign }
        return if (inside.isEmpty()) Change(a, z, sign + sign, a + n, a + n)
        else if ('\n' in inside) Change(a, z, done, a, a + done.length)
        else Change(a, z, done, a + n, a + n + inside.length)
    }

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
