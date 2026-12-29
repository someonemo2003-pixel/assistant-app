package com.myassistant.app.library

/**
 * Reads Markdown or plain text into blocks to show. It only marks places in the text and never changes it. HTML, pictures
 * and tables aren't run or fetched: they show as the words they are. Anything it doesn't know shows as written
 * (pure, for tests).
 */
object MarkdownDoc {
    /** Letters in one section, about: more would make each piece slow to lay out. */
    private const val SECTION = 4_000
    /** A longer paragraph is cut: one line of a million letters would freeze the screen. */
    private const val PARAGRAPH = 8_000

    private val HEADING = Regex("^ {0,3}(#{1,6})(?:[ \\t]+|$)")
    private val HEADING_END = Regex("[ \\t]+#+[ \\t]*$")
    private val RULE = Regex("^ {0,3}(?:(?:\\*[ \\t]*){3,}|(?:-[ \\t]*){3,}|(?:_[ \\t]*){3,})$")
    private val FENCE = Regex("^ {0,3}(`{3,}|~{3,})")
    private val BULLET = Regex("^([ \\t]*)[-*+•][ \\t]+")
    private val NUMBER = Regex("^([ \\t]*)([0-9٠-٩]{1,9})[.)][ \\t]+")
    private val QUOTE = Regex("^ {0,3}((?:> ?)+)")

    fun blocks(text: String, kind: DocKind): List<DocBlock> = if (kind == DocKind.MARKDOWN) markdown(text) else plain(text)

    /** Each line of a .txt file as it is. */
    private fun plain(text: String): List<DocBlock> {
        val out = ArrayList<DocBlock>()
        lines(text) { a, z -> if (!blank(text, a, z)) cut(a, z, text) { x, y -> out += literal(BlockKind.PARAGRAPH, text, x, y) } }
        return out
    }

    private fun markdown(text: String): List<DocBlock> {
        val out = ArrayList<DocBlock>()
        // The paragraph being gathered: its lines run on until an empty line or something else starts.
        var kind = BlockKind.PARAGRAPH
        var level = 0
        var marker: String? = null
        var from = -1
        val rows = ArrayList<TextSpan>()
        fun flush() {
            if (rows.isNotEmpty()) out += inline(kind, level, text, from, rows, marker)
            rows.clear(); kind = BlockKind.PARAGRAPH; level = 0; marker = null
        }
        fun open(k: BlockKind, l: Int, start: Int, a: Int, z: Int, m: String? = null) { flush(); kind = k; level = l; marker = m; from = start; rows += TextSpan(a, z) }

        var fence: String? = null
        lines(text) { a, z ->
            val line = text.substring(a, z)
            val f = FENCE.find(line)?.groupValues?.get(1)
            if (fence != null) {
                if (f != null && f[0] == fence!![0] && f.length >= fence!!.length && line.trim().all { it == f[0] }) fence = null
                else cut(a, z, text) { x, y -> out += literal(BlockKind.CODE, text, x, y) }
                return@lines
            }
            if (f != null) { flush(); fence = f; return@lines }
            if (blank(text, a, z)) { flush(); return@lines }
            if (z - a > PARAGRAPH) { flush(); cut(a, z, text) { x, y -> if (!blank(text, x, y)) out += inline(BlockKind.PARAGRAPH, 0, text, x, listOf(TextSpan(x, y)), null) }; return@lines }
            HEADING.find(line)?.let { m ->
                flush()
                val end = HEADING_END.find(line, m.value.length.coerceAtMost(line.length))?.range?.first ?: line.length
                val s = a + m.value.length
                if (s < a + end) out += inline(BlockKind.HEADING, m.groupValues[1].length, text, a, listOf(TextSpan(s, a + end)), null, z)
                return@lines
            }
            if (RULE.matches(line)) { flush(); out += DocBlock(BlockKind.RULE, 0, "⁂", emptyList(), TextSpan(a, z), SourceMap(intArrayOf(0), intArrayOf(a))); return@lines }
            QUOTE.find(line)?.let { m ->
                val depth = m.groupValues[1].count { it == '>' } - 1
                val s = a + m.value.length
                if (blank(text, s, z)) { flush(); return@lines }
                if (kind == BlockKind.QUOTE && level == depth && rows.isNotEmpty()) rows += TextSpan(s, z) else open(BlockKind.QUOTE, depth, a, s, z)
                return@lines
            }
            val bullet = BULLET.find(line)
            val number = if (bullet == null) NUMBER.find(line) else null
            if (bullet != null || number != null) {
                val m = (bullet ?: number)!!
                val depth = (m.groupValues[1].sumOf { if (it == '\t') 4L else 1L } / 2).toInt().coerceIn(0, 6)
                val s = a + m.value.length
                if (s < z) open(if (bullet != null) BlockKind.BULLET else BlockKind.NUMBERED, depth, a, s, z, if (number != null) number.groupValues[2] + "." else "•")
                return@lines
            }
            if (rows.isEmpty()) from = a
            // Spaces at a line's start mean nothing in a paragraph.
            var s = a
            while (s < z && (text[s] == ' ' || text[s] == '\t')) s++
            rows += TextSpan(s, z)
            if (rows.sumOf { it.length } > PARAGRAPH) flush()
        }
        flush()
        return out
    }

    private inline fun lines(text: String, each: (Int, Int) -> Unit) {
        var a = 0
        while (a <= text.length) {
            val n = text.indexOf('\n', a)
            val z = if (n < 0) text.length else n
            if (a < z) each(a, z) else if (n >= 0) each(a, a)
            if (n < 0) return
            a = n + 1
        }
    }

    private fun blank(t: String, a: Int, z: Int): Boolean { for (i in a until z) if (!t[i].isWhitespace()) return false; return true }

    /** A very long line in pieces, at a space where there is one. */
    private inline fun cut(a: Int, z: Int, t: String, each: (Int, Int) -> Unit) {
        var from = a
        while (z - from > PARAGRAPH) {
            var to = t.lastIndexOf(' ', from + PARAGRAPH)
            if (to <= from + PARAGRAPH / 2) { to = from + PARAGRAPH; if (t[to - 1].isHighSurrogate()) to-- }
            each(from, to); from = to
        }
        each(from, z)
    }

    private fun literal(kind: BlockKind, t: String, a: Int, z: Int) =
        DocBlock(kind, 0, t.substring(a, z), emptyList(), TextSpan(a, z), SourceMap(intArrayOf(0), intArrayOf(a)))

    // ---------- inside a paragraph ----------

    private class Out {
        val text = StringBuilder()
        val shown = ArrayList<Int>()
        val raw = ArrayList<Int>()
        fun put(s: CharSequence, at: Int) {
            if (s.isEmpty()) return
            if (raw.isEmpty() || raw.last() + (text.length - shown.last()) != at) { shown += text.length; raw += at }
            text.append(s)
        }
    }

    /** One row of a paragraph joined to the next by a space; two spaces or a backslash at its end start a new line. */
    private fun inline(kind: BlockKind, level: Int, t: String, from: Int, rows: List<TextSpan>, marker: String?, end: Int = rows.last().end): DocBlock {
        val joined = StringBuilder()
        val places = ArrayList<Int>() // raw place of each joined letter
        rows.forEachIndexed { i, r ->
            var z = r.end
            val last = i == rows.lastIndex
            var hard = false
            if (!last) {
                if (z > r.start && t[z - 1] == '\\') { hard = true; z-- }
                else if (z - 2 >= r.start && t[z - 1] == ' ' && t[z - 2] == ' ') hard = true
            }
            while (z > r.start && (t[z - 1] == ' ' || t[z - 1] == '\t')) z--
            for (p in r.start until z) { joined.append(t[p]); places += p }
            if (!last) { joined.append(if (hard) '\n' else ' '); places += r.end }
        }
        val s = joined.toString()
        val out = Out()
        val marks = ArrayList<Inline>()
        spans(s, 0, s.length, places, out, marks, 0)
        if (out.text.isEmpty()) out.put(s, places.firstOrNull() ?: from)
        // Nothing but spaces: it still has a place in the text.
        if (out.raw.isEmpty()) { out.shown += 0; out.raw += from }
        return DocBlock(kind, level, out.text.toString(), marks, TextSpan(from, end), SourceMap(out.shown.toIntArray(), out.raw.toIntArray()), marker)
    }

    private const val PUNCT = "\\`*_{}[]()#+-.!>~|\"'<&:/=@^%$,;?"

    private fun spans(s: String, a: Int, z: Int, at: List<Int>, out: Out, marks: MutableList<Inline>, depth: Int) {
        var i = a
        fun put(x: Int, y: Int) { for (p in x until y) out.put(s.substring(p, p + 1), at[p]) }
        fun wrap(kind: InlineKind, x: Int, y: Int, next: Int) {
            val start = out.text.length
            if (kind == InlineKind.CODE) put(x, y) else spans(s, x, y, at, out, marks, depth + 1)
            if (out.text.length > start) marks += Inline(kind, start, out.text.length)
            i = next
        }
        while (i < z) {
            val c = s[i]
            if (c == '\\' && i + 1 < z && s[i + 1] in PUNCT) { put(i + 1, i + 2); i += 2; continue }
            if (c == '`') {
                val n = run(s, i, z)
                val close = closing(s, i + n, z, n)
                if (close >= 0) wrap(InlineKind.CODE, i + n, close, close + n) else { put(i, i + n); i += n }
                continue
            }
            if (depth < 6 && (c == '*' || c == '_' || c == '~')) {
                val n = run(s, i, z)
                val use = if (c == '~') (if (n == 2) 2 else 0) else if (n >= 2) 2 else 1
                val opens = use > 0 && i + n < z && !s[i + n].isWhitespace() && (c != '_' || i == 0 || !s[i - 1].isLetterOrDigit()) &&
                    !(i > 0 && s[i - 1].isDigit() && s[i + n].isDigit()) // 2*3*4 is a sum
                val close = if (opens) end(s, i + use, z, c, use) else -1
                if (close > i + use) {
                    wrap(if (c == '~') InlineKind.STRIKE else if (use == 2) InlineKind.STRONG else InlineKind.EMPHASIS, i + use, close, close + use)
                } else { put(i, i + n); i += n }
                continue
            }
            val image = c == '!' && i + 1 < z && s[i + 1] == '['
            if (depth < 6 && (c == '[' || image)) {
                val open = if (image) i + 2 else i + 1
                val mid = s.indexOf("](", open).takeIf { it in open until z }
                val close = mid?.let { bracket(s, it + 2, z) } ?: -1
                if (mid != null && close >= 0 && '\n' !in s.substring(open, mid)) { if (mid > open) wrap(InlineKind.LINK, open, mid, close + 1) else { put(i, close + 1); i = close + 1 }; continue }
            }
            put(i, i + 1); i++
        }
    }

    private fun run(s: String, i: Int, z: Int): Int { var n = i; while (n < z && s[n] == s[i]) n++; return n - i }

    private fun closing(s: String, from: Int, z: Int, n: Int): Int {
        var i = from
        while (i < z) { if (s[i] == '`') { val r = run(s, i, z); if (r == n) return i; i += r } else i++ }
        return -1
    }

    /** Where [n] of the sign [c] close: after a letter, and for "_" not inside a word. */
    private fun end(s: String, from: Int, z: Int, c: Char, n: Int): Int {
        var i = from
        while (i < z) {
            when {
                s[i] == '\\' -> i += 2
                s[i] == '`' -> { val r = run(s, i, z); val e = closing(s, i + r, z, r); i = if (e < 0) i + r else e + r }
                s[i] == c -> {
                    val r = run(s, i, z)
                    val after = i + r
                    if (i > from && !s[i - 1].isWhitespace() && (r == n || r >= 3) && (c != '_' || after >= z || !s[after].isLetterOrDigit())) return after - n
                    i += r
                }
                else -> i++
            }
        }
        return -1
    }

    private fun bracket(s: String, from: Int, z: Int): Int {
        var depth = 0
        for (i in from until z) when (s[i]) { '(' -> depth++; ')' -> if (depth-- == 0) return i; '\n' -> return -1 }
        return -1
    }

    // ---------- for the reader ----------

    fun sections(blocks: List<DocBlock>): List<DocSection> {
        val out = ArrayList<DocSection>()
        val now = ArrayList<DocBlock>()
        var size = 0
        fun flush() { if (now.isNotEmpty()) out += DocSection(out.size, now.toList()); now.clear(); size = 0 }
        for (b in blocks) {
            if (b.kind == BlockKind.HEADING) { flush(); out += DocSection(out.size, listOf(b)); continue }
            if (size > 0 && size + b.text.length > SECTION) flush()
            now += b; size += b.text.length
        }
        flush()
        return out
    }

    /** Headings as a list; the highest one in the file counts as the first level. */
    fun outline(blocks: List<DocBlock>): List<OutlineEntry> {
        val heads = blocks.filter { it.kind == BlockKind.HEADING }
        val top = heads.minOfOrNull { it.level } ?: return emptyList()
        return heads.map { OutlineEntry(it.text.trim(), it.level - top, it.source.start) }
    }

    fun words(blocks: List<DocBlock>): Int = blocks.filter { it.kind != BlockKind.RULE }.sumOf { b ->
        var n = 0
        var inside = false
        for (c in b.text) { val w = !c.isWhitespace(); if (w && !inside) n++; inside = w }
        n
    }

    /** The first words of a file for its card, from the start of it. */
    fun preview(text: String, kind: DocKind, title: String, max: Int = 160): String {
        val all = blocks(text.take(4_000), kind).filter { it.kind != BlockKind.RULE && it.kind != BlockKind.CODE }
        // The title is on the card already.
        val rest = if (all.firstOrNull()?.text?.trim() == title.trim()) all.drop(1) else all
        return rest.joinToString(" ") { it.text.replace('\n', ' ').trim() }.replace(Regex("\\s+"), " ").let { if (it.length <= max) it else it.take(max).substringBeforeLast(' ') + "…" }
    }
}
