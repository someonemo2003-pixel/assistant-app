package com.myassistant.app.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownDocTest {
    private fun md(t: String) = MarkdownDoc.blocks(t, DocKind.MARKDOWN)
    private fun DocBlock.words(kind: InlineKind) = inlines.filter { it.kind == kind }.map { text.substring(it.start, it.end) }

    @Test fun readsTheUsualParts() {
        val t = """
            # العنوان **الكبير**
            فقرة أولى على
            سطرين فيها *ميل* و`كود` و[رابط](https://example.com/a_(b)).

            > اقتباس عن الصبر
            > سطر تاني

            - أول
              - جوه
            3. تالت

            ---
            ```
            # مش عنوان
            ```
            ## فرعي ##
        """.trimIndent()
        val b = md(t)
        assertEquals(
            listOf(BlockKind.HEADING, BlockKind.PARAGRAPH, BlockKind.QUOTE, BlockKind.BULLET, BlockKind.BULLET, BlockKind.NUMBERED, BlockKind.RULE, BlockKind.CODE, BlockKind.HEADING),
            b.map { it.kind },
        )
        assertEquals("العنوان الكبير", b[0].text); assertEquals(listOf("الكبير"), b[0].words(InlineKind.STRONG))
        assertEquals("فقرة أولى على سطرين فيها ميل وكود ورابط.", b[1].text)
        assertEquals(listOf("ميل"), b[1].words(InlineKind.EMPHASIS)); assertEquals(listOf("كود"), b[1].words(InlineKind.CODE)); assertEquals(listOf("رابط"), b[1].words(InlineKind.LINK))
        assertEquals("اقتباس عن الصبر سطر تاني", b[2].text)
        assertEquals(1, b[4].level); assertEquals("3.", b[5].marker); assertEquals("# مش عنوان", b[7].text); assertEquals("فرعي", b[8].text)
        assertEquals(listOf(0, 1), MarkdownDoc.outline(b).map { it.level })
    }

    /** Every shown letter leads back to the same letter in the file, whatever the marks around it. */
    @Test fun everyLetterKnowsItsPlaceInTheFile() {
        val t = "# عن **الـ*صبر*** والشُّكر\n\nنص \\*حرفي\\* و~~قديم~~ و**سميك\nعلى سطرين** 2*3*4 a_b_c __x__\n> - قال: `x*y`  \n> تاني [اسم](u) ![صورة](p.png)\n٣) بند *مفتوح\n"
        for (b in md(t)) for (i in b.text.indices) {
            val raw = b.map.rawAt(i)
            if (b.text[i] == ' ' || b.text[i] == '\n' || b.kind == BlockKind.RULE) continue
            assertEquals("${b.kind} '${b.text}' at $i", b.text[i], t[raw])
            assertEquals(i, b.map.shownAt(raw))
        }
        assertTrue(md(t).any { "2*3*4 a_b_c x" in it.text })
    }

    @Test fun nothingInTheFileIsLost() {
        val t = "<script>alert(1)</script>\n| أ | ب |\n|---|---|\n[ ] مهمة\n***\n**\n*\n`\n[x](\n\\\n"
        val shown = md(t).joinToString("") { it.text }
        for (w in listOf("<script>alert(1)</script>", "| أ | ب |", "مهمة", "[x](")) assertTrue(w, w in shown)
    }

    @Test fun plainTextStaysAsWritten() {
        val b = MarkdownDoc.blocks("# مش عنوان\n\n  *نجوم*", DocKind.TEXT)
        assertEquals(listOf("# مش عنوان", "  *نجوم*"), b.map { it.text }); assertTrue(MarkdownDoc.outline(b).isEmpty())
    }

    /** Every block can say where it is in the file, also one that is only spaces. */
    @Test fun spacesAloneKeepTheirPlace() {
        val gap = " ".repeat(9_000)
        for (t in listOf(gap + "x", "x$gap", "x${gap}y", "-  $gap", "#  $gap", "> $gap", "1.  $gap")) for (b in MarkdownDoc.blocks(t, DocKind.MARKDOWN)) {
            assertTrue(b.map.rawAt(0) in 0..t.length); assertTrue(b.map.shownAt(b.source.start) >= 0)
        }
        assertEquals(listOf("x"), MarkdownDoc.blocks(gap + "x", DocKind.MARKDOWN).map { it.text.trim() })
    }

    @Test fun longFilesAreCutIntoPiecesInOrder() {
        val t = (1..60).joinToString("\n\n") { n -> (if (n % 10 == 1) "## باب $n\n\n" else "") + "كلمة ".repeat(120) } + "\n" + "ن".repeat(50_000)
        val s = MarkdownDoc.sections(md(t))
        assertTrue(s.zipWithNext().all { (a, b) -> a.source.end <= b.source.start && a.index + 1 == b.index })
        assertTrue(s.all { x -> x.blocks.sumOf { it.text.length } <= 12_100 })
        assertEquals(6, s.count { it.heading != null })
        assertTrue(s.none { it.heading != null && it.blocks.size > 1 })
    }

    /** Signs that never close must not make a file take forever. */
    @Test(timeout = 10_000) fun hostileTextIsStillQuick() {
        for (p in listOf("*a ", "[", "`", "**", "_a", "> ", "[a](", "~~x ", "![")) md(p.repeat(200_000 / p.length))
        md(("x ".repeat(20) + "\n").repeat(5_000))
    }

    @Test fun previewSkipsTheTitle() {
        assertEquals("أول الكلام هنا", MarkdownDoc.preview("# عنوان\n\nأول **الكلام**\nهنا", DocKind.MARKDOWN, "عنوان"))
        assertTrue(MarkdownDoc.preview("كلمة ".repeat(200), DocKind.TEXT, "x").length <= 161)
    }
}
