package com.myassistant.app.library

import com.myassistant.app.bench.FakeContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class LibrarySideDataTest {
    private fun store() = LibraryStore(FakeContext(File(System.getProperty("java.io.tmpdir"), "library-side")))
    private val text = "فقرة عن الصبر وفقرة عن الشكر"

    @Test fun comesBackOnANewPhoneOnce() {
        val old = store()
        old.follow("أ.md", text, "p", 1, 1); old.addMark("أ.md", MarkKind.NOTE, Anchors.of(text, TextSpan(8, 13)), "مهم", 2, 50)
        old.reading("أ.md", 8, "الصبر", text.length, .3f); old.opened("أ.md", 9); old.tags("أ.md", listOf("دين")); old.look("شغل", 3, 1)
        val file = LibrarySideData.write(old.all().values.map { LibrarySideData.Item(it, old.marks(it.key)) })
        val new = store()
        // The file has another name on the new phone, and the same content.
        repeat(2) { LibrarySideData.merge(new, LibrarySideData.read(file), mapOf("كتاب.md" to "p")) }
        assertTrue(new.marks("كتاب.md").single().loose); assertNull(new.get("أ.md"))
        new.follow("كتاب.md", text, "p", 1, 1)
        val m = new.marks("كتاب.md").single()
        assertEquals(TextSpan(8, 13), m.mark().at); assertEquals("مهم", m.note); assertEquals(listOf("دين"), new.get("كتاب.md")!!.tags); assertEquals(8, new.get("كتاب.md")!!.place)
        assertEquals(3, new.get("شغل")!!.color)
    }

    @Test fun neverReplacesNewerReading() {
        val s = store(); s.reading("أ.md", 20, "", 28, .9f); s.opened("أ.md", 100)
        LibrarySideData.merge(s, listOf(LibrarySideData.Item(DocRow(0, "أ.md", false, opened = 5, place = 1, progress = .1f), emptyList())), mapOf("أ.md" to null))
        assertEquals(20, s.get("أ.md")!!.place)
    }

    /** The file here isn't the version the place was kept for: the place goes to its words. */
    @Test fun aPlaceFromAnotherVersionFindsItsWords() {
        val s = store(); val here = "مقدمة. $text"; s.follow("أ.md", here, "new", 1, 1)
        val item = LibrarySideData.Item(DocRow(0, "أ.md", false, print = "old", opened = 5, place = 8, words = "الصبر", length = text.length, progress = .3f), emptyList())
        LibrarySideData.merge(s, listOf(item), mapOf("أ.md" to "new")); s.follow("أ.md", here, "new", 1, 1)
        assertEquals(here.indexOf("الصبر"), s.get("أ.md")!!.place)
    }

    @Test fun refusesOtherFiles() {
        for (t in listOf("", "{}", "[1]", "نص", """{"kind":"nova-library-reading","version":99}""")) try { LibrarySideData.read(t); fail(t) } catch (_: LibraryException) { }
        assertTrue(LibrarySideData.read("""{"kind":"nova-library-reading","version":1,"files":[{"path":"../x"},{"path":""},5]}""").isEmpty())
    }

    @Test fun theAssistantDoesNotReadTheLibraryOnTheScreen() {
        val nova = "com.myassistant.app"
        assertFalse(LibraryPrivacy.hides(nova, nova))
        // Turning the phone can bring the new page before the old one goes.
        LibraryPrivacy.shown(true); LibraryPrivacy.shown(true); LibraryPrivacy.shown(false)
        assertTrue(LibraryPrivacy.hides(nova, nova)); assertFalse(LibraryPrivacy.hides("com.other", nova)); assertFalse(LibraryPrivacy.hides(null, nova))
        LibraryPrivacy.shown(false); assertFalse(LibraryPrivacy.hides(nova, nova))
    }

    @Test fun theAssistantStaysOutOfTheFolder() {
        val lib = File(LibraryPrivacy.path("primary:Documents/Nova/Library", "/storage/emulated/0")!!)
        assertEquals("/storage/emulated/0/Documents/Nova/Library", lib.path.replace('\\', '/')); assertEquals("/storage/1A2B-3C/كتب", LibraryPrivacy.path("1A2B-3C:كتب", "/storage/emulated/0"))
        assertNull(LibraryPrivacy.path("primary:", "/storage/emulated/0")); assertNull(LibraryPrivacy.path("primary:a/../b", "/storage/emulated/0")); assertNull(LibraryPrivacy.path("cloud-id", "/storage/emulated/0"))
        assertEquals("/storage/emulated/10/Documents/Nova", LibraryPrivacy.path("primary:Documents/Nova", "/storage/emulated/10")); assertEquals("/storage/emulated/0/Documents/كتب", LibraryPrivacy.path("home:كتب", "/storage/emulated/0"))
        assertEquals("/storage/emulated/0/Download/كتب", LibraryPrivacy.path("raw:/storage/emulated/0/Download/كتب", "/storage/emulated/0"))
        fun c(p: String) = LibraryPrivacy.covers(File("/s/Documents/Library"), File(p))
        assertTrue(c("/s/Documents/Library") && c("/s/documents/library/أ.md"))
        assertFalse(c("/s/Documents/Library2/a.md")); assertFalse(c("/s/Documents")); assertFalse(LibraryPrivacy.covers(null, File("/s")))
    }
}
