package com.myassistant.app.library

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Saving over a file: whatever goes wrong, and wherever, one whole version of the text is there afterwards. */
class SafeWriterTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1L
    private val tree = MemoryTree()
    private fun writer() = SafeWriter(tmp.root) { now++ }
    private fun problem(block: () -> Unit): LibraryProblem = try { block(); fail("should have failed"); error("") } catch (e: LibraryException) { e.problem }
    private fun save(old: String, new: String) = writer().save(tree, KEY, TextCodec.print(old.toByteArray()), new.toByteArray())

    @Test fun savesAndKeepsTheLastThree() {
        tree.put(KEY, "1")
        for (i in 2..6) save("${i - 1}", "$i")
        assertEquals("6", String(tree.files[KEY]!!))
        assertEquals(listOf("5", "4", "3"), writer().versions(KEY).map { it.file.readText() })
        writer().renamed(KEY, "تاني.md"); assertEquals(3, writer().versions("تاني.md").size)
        assertTrue(writer().recover(tree).isEmpty())
    }

    /** Cut off after every possible number of bytes, for a shorter and a longer text, then opened again. */
    @Test fun aCutOffSaveAlwaysComesBackWhole() {
        val a = "النص القديم وفيه كلام كتير محدش عايز يخسره"
        for ((old, new) in listOf(a to "نص جديد قصير", a to "$a وزيادة عليه", "قصير" to a, a to a.replace("كتير", "أكتر"))) {
            for (n in 0..new.toByteArray().size) {
                tree.put(KEY, old)
                tree.dieAfter = n
                problem { save(old, new) }
                tree.dead = false
                writer().recover(tree)
                val text = String(tree.files[KEY]!!)
                assertTrue("after $n bytes: $text", text == old || text == new)
                assertTrue(writer().recover(tree).isEmpty())
            }
        }
    }

    @Test fun nothingIsWrittenOverSomeoneElsesChange() {
        tree.put(KEY, "من تطبيق تاني")
        assertEquals(LibraryProblem.CHANGED_OUTSIDE, problem { save("اللي فتحته", "الجديد") })
        assertEquals("من تطبيق تاني", String(tree.files[KEY]!!))
    }

    @Test fun aFileChangedAfterACutOffSaveIsLeftAlone() {
        tree.put(KEY, "قديم خالص"); tree.dieAfter = 4
        problem { save("قديم خالص", "الجديد كله هنا") }
        tree.dead = false; tree.put(KEY, "محمد رجّعه بنفسه")
        assertEquals(listOf(SafeWriter.Recovered(KEY, SafeWriter.Outcome.LEFT)), writer().recover(tree))
        assertEquals("محمد رجّعه بنفسه", String(tree.files[KEY]!!)); assertEquals("قديم خالص", writer().versions(KEY).first().file.readText())
    }

    @Test fun waitsForTheFolderToComeBack() {
        tree.put(KEY, "قديم"); tree.dieAfter = 2
        problem { save("قديم", "جديد تمامًا") }
        assertTrue(writer().recover(tree).isEmpty()) // still no way in
        tree.dead = false
        assertEquals(SafeWriter.Outcome.RESTORED, writer().recover(tree).single().outcome); assertEquals("قديم", String(tree.files[KEY]!!))
    }

    @Test fun aPlaceThatCannotBeWrittenOverStaysAsItWas() {
        tree.put(KEY, "قديم"); tree.cannotOverwrite = true
        assertEquals(LibraryProblem.UNSUPPORTED, problem { save("قديم", "جديد") })
        assertEquals("قديم", String(tree.files[KEY]!!)); assertTrue(writer().versions(KEY).isEmpty())
    }

    /** Refused before the file is touched: it couldn't be read back to check it or undo it. */
    @Test fun nothingTooBigToReadBackIsWritten() {
        tree.put(KEY, "قديم")
        assertEquals(LibraryProblem.TOO_BIG, problem { writer().save(tree, KEY, TextCodec.print("قديم".toByteArray()), ByteArray(SafeWriter.MAX + 1)) })
        assertEquals("قديم", String(tree.files[KEY]!!)); assertTrue(writer().recover(tree).isEmpty())
    }

    /** A save cut off in one folder is never put back into a file of the same name in another. */
    @Test fun anotherFolderHasItsOwnSaves() {
        val w = writer(); w.enter("أ"); tree.put(KEY, "قديم"); tree.dieAfter = 2
        problem { w.save(tree, KEY, TextCodec.print("قديم".toByteArray()), "جديد تمامًا".toByteArray()) }
        val other = MemoryTree().apply { put(KEY, "ملف تاني") }
        w.enter("ب"); assertTrue(w.recover(other).isEmpty()); assertEquals("ملف تاني", String(other.files[KEY]!!))
        tree.dead = false; w.enter("أ"); assertEquals(SafeWriter.Outcome.RESTORED, w.recover(tree).single().outcome); assertEquals("قديم", String(tree.files[KEY]!!))
    }

    @Test fun knowsItsOwnHalfWrittenFile() {
        fun t(now: String, old: String, new: String) = SafeWriter.torn(now.toByteArray(), old.toByteArray(), new.toByteArray())
        assertTrue(t("XYcdef", "abcdef", "XYZ")); assertTrue(t("XYZdef", "abcdef", "XYZ")); assertTrue(t("abcXYZ1", "abc", "abcXYZ123"))
        assertFalse(t("XYcdeZ", "abcdef", "XYZ")); assertFalse(t("XY", "abcdef", "XYZ")); assertFalse(t("abcdefg", "abcdef", "XYZ"))
        assertArrayEquals(byteArrayOf(), "".toByteArray())
    }

    private companion object { const val KEY = "شغل/خطة.md" }
}
