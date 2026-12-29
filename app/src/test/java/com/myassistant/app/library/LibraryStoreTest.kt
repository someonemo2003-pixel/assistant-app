package com.myassistant.app.library

import com.myassistant.app.bench.FakeContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The reader's data and the search index on a real SQLite, with made-up files. */
class LibraryStoreTest {
    private fun ctx(n: String) = FakeContext(File(System.getProperty("java.io.tmpdir"), "library-$n"))
    private val store = LibraryStore(ctx("store"))
    private val index = LibraryIndex(ctx("index"))
    private val text = "مقدمة عن الصبر.\nوالشكر نصف الإيمان.\nخاتمة قصيرة."
    private fun span(w: String, t: String = text) = t.indexOf(w).let { TextSpan(it, it + w.length) }
    private fun mark(key: String, w: String, note: String = "") = store.addMark(key, MarkKind.HIGHLIGHT, Anchors.of(text, span(w)), note, 1, 5)

    @Test fun keepsWhatTheReaderDid() {
        store.pinned("a.md", false, true); store.favourite("a.md", false, true); store.tags("a.md", listOf(" دين ", "دين", "", "قراءة")); store.reading("a.md", 7, "كلمة", 100, .4f); store.look("شغل", 2, null)
        val a = store.get("a.md")!!
        assertTrue(a.pinned && a.favourite && !a.hidden); assertEquals(listOf("دين", "قراءة"), a.tags); assertEquals(.4f, a.progress!!, .001f); assertEquals(7, a.place)
        assertEquals(a, store.all()["a.md"]); assertTrue(store.all()["شغل"]!!.folder); assertEquals(2, store.get("شغل")!!.color); assertNull(store.get("شغل")!!.icon)
        store.set("sort", "NAME"); store.set("sort", "NEWEST"); assertEquals("NEWEST", store.setting("sort")); store.set("sort", null); assertNull(store.setting("sort"))
    }

    @Test fun marksAndPlaceFollowAChangedFile() {
        store.follow("b.md", text, "p1", 1, 1)
        mark("b.md", "الشكر", "مهم"); mark("b.md", "خاتمة قصيرة")
        store.reading("b.md", span("خاتمة").start, "خاتمة قصيرة", text.length, .8f)
        val new = "سطر جديد قبلهم.\n" + text.replace("خاتمة قصيرة", "نهاية")
        store.follow("b.md", new, "p2", 2, 2)
        val (loose, placed) = store.marks("b.md").partition { it.loose }
        assertEquals(span("الشكر", new), placed.single().mark().at); assertEquals("مهم", placed.single().note)
        assertNull(loose.single().mark().at); assertEquals("خاتمة قصيرة", loose.single().mark().quote)
        // The old words come back: so does the mark.
        store.follow("b.md", text, "p1", 1, 3)
        assertTrue(store.marks("b.md").none { it.loose }); assertEquals(2, store.marks("b.md").size)
        store.placeMark(loose.single().id, Anchors.of(text, span("مقدمة"))); assertEquals("مقدمة", store.marks("b.md").first().anchor.quote)
    }

    @Test fun everythingUnderAFolderMovesWithIt() {
        for (k in listOf("شغل", "شغل/خطة_1.md", "شغل/جوه/x.md", "شغل تاني/y.md", "شغلx.md")) store.pinned(k, '.' !in k, true)
        mark("شغل/خطة_1.md", "الصبر")
        store.keepDraft(Draft(0, "شغل/جوه/x.md", "شغل/جوه", "x.md", "مسودة", "p", 1)); store.keepDraft(Draft(0, null, "شغل", "جديد.md", "..", null, 2))
        assertEquals(1, store.markCount("شغل"))
        store.moved("شغل", "🌙 أرشيف/شغل")
        assertEquals(setOf("🌙 أرشيف/شغل", "🌙 أرشيف/شغل/خطة_1.md", "🌙 أرشيف/شغل/جوه/x.md", "شغل تاني/y.md", "شغلx.md"), store.all().keys)
        assertEquals("مسودة", store.draft("🌙 أرشيف/شغل/جوه/x.md")!!.text); assertEquals("🌙 أرشيف/شغل", store.newDrafts().single().folder)
        store.moved("🌙 أرشيف/شغل/خطة_1.md", "🌙 أرشيف/شغل/خطة.md"); assertEquals(1, store.marks("🌙 أرشيف/شغل/خطة.md").size)
        store.removed("🌙 أرشيف/شغل"); assertEquals(setOf("شغل تاني/y.md", "شغلx.md"), store.all().keys); assertEquals(0, store.markCount("🌙 أرشيف/شغل"))
    }

    @Test fun aFileRenamedOutsideKeepsItsMarks() {
        store.follow("قديم.md", text, "same", 1, 1); mark("قديم.md", "الصبر")
        store.follow("توأم1.md", "x", "twin", 1, 1); store.follow("توأم2.md", "x", "twin", 1, 1)
        val now = setOf("جديد.md", "a.md", "b.md")
        assertEquals(listOf("قديم.md" to "جديد.md"), store.rejoin(now, mapOf("جديد.md" to "same", "a.md" to "twin", "b.md" to "other")))
        assertEquals(1, store.marks("جديد.md").size)
        // Two new copies: which one it is can't be known.
        store.follow("واحد.md", "y", "copy", 1, 1)
        assertTrue(store.rejoin(setOf("n1.md", "n2.md"), mapOf("n1.md" to "copy", "n2.md" to "copy")).isEmpty()); assertNotNull(store.get("واحد.md"))
    }

    @Test fun oneDraftForEachFile() {
        val id = store.keepDraft(Draft(0, "d.md", "", "d.md", "أ", "p", 1))
        assertEquals(id, store.keepDraft(Draft(0, "d.md", "", "d.md", "ب", "p", 2))); assertEquals("ب", store.draft("d.md")!!.text)
        store.dropDraft(id); assertNull(store.draft("d.md"))
    }

    private fun add(key: String, body: String, at: Long = 1) = index.put(LibraryIndex.Entry(key, 1, at, key.removeSuffix(".md"), "", "p$key"), body)

    @Test fun searchesEveryFileAtOnce() {
        add("شغل/أ.md", "وللمَكتبةِ بابٌ كبير or near", 1); add("ب.md", "كلام عن السفر", 3); add("المكتبة.md", "حاجة تانية", 2)
        assertEquals(listOf("المكتبة.md", "شغل/أ.md"), index.search("مكتبه")); assertEquals(listOf("شغل/أ.md"), index.search("باب كبي"))
        assertEquals(listOf("شغل/أ.md"), index.search("OR near")); assertTrue(index.search("\" * -(").isEmpty()); assertTrue(index.search("سفر طويل").isEmpty())
        add("ب.md", "اتغيّر"); assertTrue(index.search("السفر").isEmpty()); assertEquals(3, index.all().size)
        index.remove(listOf("ب.md")); assertTrue(index.search("اتغير").isEmpty()); assertEquals(listOf("المكتبة.md"), index.same("pالمكتبة.md"))
        index.clear(); assertTrue(index.all().isEmpty() && index.search("مكتبة").isEmpty())
    }
}
