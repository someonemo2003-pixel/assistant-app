package com.myassistant.app.library

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.charset.Charset

/** Encodings, names, search and marks, on made-up texts. */
class LibraryTextTest {
    private fun problem(block: () -> Unit): LibraryProblem = try { block(); fail("should have failed"); error("") } catch (e: LibraryException) { e.problem }

    // ---------- bytes ----------

    @Test fun everyEncodingComesBackByteForByte() {
        val text = "عنوان\r\nسطر تاني، English 123\r\n"
        val old = Charset.forName("windows-1256")
        val files = listOf(
            text.toByteArray(),
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(),
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE),
            byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(Charsets.UTF_16BE),
            text.toByteArray(old),
            "سطر\nسطر".toByteArray(), "".toByteArray(), "قديم\rماك\r".toByteArray(),
        )
        for (f in files) {
            val d = TextCodec.decode(f)
            assertTrue('\r' !in d.text)
            assertArrayEquals(f, TextCodec.encode(d.text, d.format, d))
        }
        assertEquals("عنوان\nسطر تاني، English 123\n", TextCodec.decode(files[4]).text)
    }

    @Test fun mixedLineEndingsStayWhereNobodyTyped() {
        val raw = "واحد\r\nاتنين\nتلاتة\r\nأربعة\n"
        val d = TextCodec.decode(raw.toByteArray())
        val saved = String(TextCodec.encode(d.text.replace("تلاتة", "تلاتة\nجديد"), d.format, d))
        assertEquals("واحد\r\nاتنين\nتلاتة\r\nجديد\r\nأربعة\n", saved)
        assertEquals("واحد\r\nاتنين\nتلاتة\r\n", String(TextCodec.encode(d.text.removeSuffix("أربعة\n"), d.format, d)))
    }

    @Test fun refusesWhatIsNotTextOrCannotBeWritten() {
        assertEquals(LibraryProblem.BROKEN, problem { TextCodec.decode(byteArrayOf(80, 75, 3, 4, 0, 0, 1)) })
        val old = TextCodec.decode("سلام".toByteArray(Charset.forName("windows-1256")))
        assertEquals(LibraryProblem.CANT_ENCODE, problem { TextCodec.encode(old.text + " 🌙", old.format, old) })
    }

    // ---------- names ----------

    @Test fun namesAreMeasuredInBytes() {
        assertEquals("خطة 1.md", LibraryNames.check("  خطة 1.md "))
        for (bad in listOf("", "  ", "a/b", "..", ".x", "a:b", "ن".repeat(128))) assertEquals(bad, LibraryProblem.BAD_NAME, problem { LibraryNames.check(bad) })
        val long = LibraryNames.clean("ن".repeat(300) + ".md", "ملف")
        assertTrue(long.endsWith(".md") && long.toByteArray().size <= LibraryNames.MAX_BYTES)
        assertEquals("passwd", LibraryNames.clean("../../etc/passwd", "ملف"))
        assertEquals("ملف", LibraryNames.clean("...", "ملف"))
        assertEquals("agpj.exe", LibraryNames.clean("a\u202Egpj.exe", "ملف"))
    }

    @Test fun aTakenNameGetsANumber() {
        assertEquals("a.md", LibraryNames.free("a.md", listOf("b.md")))
        assertEquals("A (3).md", LibraryNames.free("A.md", listOf("a.md", "a (2).md")))
        val long = "ن".repeat(126) + ".md"
        assertTrue(LibraryNames.free(long, listOf(long)).let { it.toByteArray().size <= 255 && it.endsWith(" (2).md") })
    }

    // ---------- search ----------

    @Test fun findsWithoutTashkeelAndShowsTheRealPlace() {
        val text = "قال: إنَّ العِلْمَ نُورٌ، والمكتبة مفتوحة ١٢٣"
        val f = SearchText.fold(text)
        val hit = SearchText.find(f, "ان العلم").single()
        assertEquals("إنَّ العِلْم", text.substring(hit.start, hit.end))
        assertEquals("مكتبة", SearchText.find(f, "مكتبه").single().let { text.substring(it.start, it.end) })
        assertEquals("١٢٣", SearchText.find(f, "123").single().let { text.substring(it.start, it.end) })
        assertTrue(SearchText.find(f, "ًٌ").isEmpty())
        assertEquals(listOf("العلم", "نور"), SearchText.words(" العِلْم، نور "))
        val (piece, hits, at) = SearchText.snippet("كلام ".repeat(40) + text, listOf("نور"))!!
        assertEquals("نُور", piece.substring(hits.single().start, hits.single().end)); assertTrue(at > 200)
    }

    // ---------- marks ----------

    @Test fun marksFollowTheirWords() {
        val text = "الفقرة الأولى عن الصبر.\nالفقرة التانية عن الشكر.\n"
        val at = text.indexOf("الشكر").let { TextSpan(it, it + 5) }
        val a = Anchors.of(text, at)
        assertEquals(at, Anchors.find(text, a))
        assertEquals("الشكر", Anchors.find("مقدمة جديدة\n$text", a)!!.let { ("مقدمة جديدة\n$text").substring(it.start, it.end) })
        assertNull(Anchors.find("نص تاني خالص", a))
    }

    @Test fun neverGuessesBetweenTwoPlaces() {
        val text = "سبحان الله وبحمده. "
        val a = Anchors.of(text, TextSpan(0, 10))
        // The words moved and are there twice, with the same neighbours.
        assertNull(Anchors.find("بداية. $text$text", a))
        // Twice, but only one has the neighbours it had.
        val one = Anchors.of("أ ب كلمة ج د", TextSpan(4, 8))
        assertEquals(TextSpan(11, 15), Anchors.find("كلمة\nx أ ب كلمة ج د".also { assertEquals("كلمة", it.substring(11, 15)) }, one))
    }

    @Test fun theReadingPlaceSurvivesAChange() {
        val text = "أول جزء. تاني جزء. تالت جزء."
        val at = text.indexOf("تالت")
        assertEquals(at + 5, Anchors.place("جديد $text", at, "تالت جزء", text.length))
        assertEquals(50, Anchors.place("x".repeat(100), 10, "مش موجود", 20))
    }

    // ---------- typing ----------

    @Test fun undoTakesBackWordsAndRedoPutsThemBack() {
        val u = UndoStack()
        val sb = StringBuilder()
        fun type(at: Int, removed: String, added: String) { sb.replace(at, at + removed.length, added); u.changed(at, removed, added) }
        fun put(s: UndoStack.Step?) { sb.replace(s!!.at, s.at + s.remove, s.insert) }
        "سلام عليكم".forEach { type(sb.length, "", it.toString()) }
        type(0, "سلام", "")
        assertEquals(" عليكم", sb.toString())
        put(u.undo()); assertEquals("سلام عليكم", sb.toString())
        put(u.undo()); assertEquals("سلام ", sb.toString())
        put(u.redo()); assertEquals("سلام عليكم", sb.toString())
        type(sb.length, "", "!"); assertTrue(!u.canRedo)
        while (u.canUndo) put(u.undo())
        assertEquals("", sb.toString())
    }

    /** The words are there hundreds of times: one far down that fits as well still makes it uncertain. */
    @Test fun aMarkOnACommonWordIsNeverGuessed() {
        val a = Anchors.of("قبل كلمة بعد", TextSpan(4, 8))
        val many = "س كلمة ص\n".repeat(600)
        assertNull(Anchors.find("- قبل كلمة بعد\n" + many + "- قبل كلمة بعد", a))
        val once = many + "- قبل كلمة بعد"; assertEquals(TextSpan(once.length - 8, once.length - 4), Anchors.find(once, a))
    }

    /** On and off again gives the same text back, line by line. */
    @Test fun formattingSeveralLinesTurnsOff() {
        for (sign in listOf("**", "*")) for (t in listOf("أول\nتاني", "أول \n\n  تاني", "**أ**\nب".takeIf { sign == "*" } ?: "*أ*\nب")) {
            val on = MarkdownEdit.wrap(t, 0, t.length, sign); val x = on.on(t)
            assertEquals(t, MarkdownEdit.wrap(x, on.selectFrom, on.selectTo, sign).on(x))
        }
        fun bold(t: String) = MarkdownEdit.wrap(t, 0, t.length, "**").on(t)
        assertEquals("**أول** \n**تاني**", bold("أول \nتاني")); assertEquals("**أ**\n**ب**", bold("**أ**\nب")); assertEquals("أ\nب", bold("**أ\nب**"))
        assertEquals("**أ و ب**", bold("**أ** و **ب**"))
    }

    private fun MarkdownEdit.Change.on(t: String) = t.substring(0, start) + replacement + t.substring(end)

    @Test fun formattingGoesOnAndOff() {
        val t = "كلمة مهمة هنا"
        val on = MarkdownEdit.wrap(t, 5, 10, "**")
        assertEquals("كلمة **مهمة** هنا", on.on(t))
        assertEquals(t, MarkdownEdit.wrap(on.on(t), on.selectFrom, on.selectTo, "**").on(on.on(t)))
        assertEquals("***x***", MarkdownEdit.wrap("**x**", 0, 5, "*").on("**x**"))
        assertEquals("## سطر", MarkdownEdit.heading("# سطر", 3, 3, 2).on("# سطر"))
        assertEquals("سطر", MarkdownEdit.heading("## سطر", 3, 3, 2).on("## سطر"))
        assertEquals("1. أ\n2. ب", MarkdownEdit.lines("- أ\n- ب", 0, 7, MarkdownEdit.Lines.NUMBERS).on("- أ\n- ب"))
        assertEquals("أ\nب", MarkdownEdit.lines("> أ\n> ب", 0, 7, MarkdownEdit.Lines.QUOTE).on("> أ\n> ب"))
        assertEquals("- ", MarkdownEdit.lines("", 0, 0, MarkdownEdit.Lines.BULLETS).on(""))
    }
}
