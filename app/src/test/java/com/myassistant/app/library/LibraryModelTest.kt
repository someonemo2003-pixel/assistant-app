package com.myassistant.app.library

import androidx.compose.runtime.snapshots.Snapshot
import com.myassistant.app.bench.FakeContext
import com.myassistant.app.ui.library.ImportChoice
import com.myassistant.app.ui.library.ImportStatus
import com.myassistant.app.ui.library.LibraryAsk
import com.myassistant.app.ui.library.LibraryEvent
import com.myassistant.app.ui.library.LibraryFilter
import com.myassistant.app.ui.library.LibraryModel
import com.myassistant.app.ui.library.LibraryPlace
import com.myassistant.app.ui.library.LibraryPlaces
import com.myassistant.app.ui.library.LibraryShelf
import com.myassistant.app.ui.library.LibrarySort
import com.myassistant.app.ui.library.LibraryStage
import com.myassistant.app.ui.library.OpenPlace
import com.myassistant.app.ui.library.SaveMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/** The whole library without its screens: a folder in memory, a real SQLite, and everything done at once instead of later. */
class LibraryModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ctx = FakeContext(File(System.getProperty("java.io.tmpdir"), "library-model"))
    private val store = LibraryStore(ctx)
    private val index = LibraryIndex(ctx)
    private val tree = MemoryTree()
    private var chosen = true
    private var writable = true
    private var root = "أ"
    private val events = ArrayList<LibraryEvent>()
    private val asks = ArrayList<LibraryAsk>()

    private fun model(pause: suspend (Long) -> Unit = {}): LibraryModel {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val places = object : LibraryPlaces {
            override fun open() = if (!chosen) null else { tree.list(""); OpenPlace(LibraryPlace("Library", "Documents/Nova/Library", writable), tree, root) }
            override fun leave() { chosen = false }
        }
        return LibraryModel(places, store, index, SafeWriter(File(tmp.root, "saves")), LibraryImport(File(tmp.root, "inbox")), scope, Dispatchers.Unconfined, clock = { ++tree.time }, pause = pause).also {
            it.events.onEach { e -> events += e }.launchIn(scope); it.asks.onEach { a -> asks += a }.launchIn(scope)
        }
    }
    private fun opened() = model().also { it.shown(); assertEquals(LibraryStage.READY, it.state.value.stage) }
    /** As if the user typed it. */
    private fun LibraryModel.type(text: String) { editor.load(text); Snapshot.sendApplyNotifications() }
    private val LibraryModel.s get() = state.value
    private fun problems() = events.filterIsInstance<LibraryEvent.Failed>().map { it.problem }
    private fun text(key: String) = String(tree.files[key]!!)

    @Test fun firstTimeThenAFolder() {
        chosen = false
        val m = model(); m.shown(); assertEquals(LibraryStage.SETUP, m.s.stage)
        m.choosePlace(true); assertEquals(listOf<LibraryAsk>(LibraryAsk.PickPlace(true)), asks)
        tree.put("درس 10.md", "# عاشر"); tree.put("درس 2.md", "نص"); tree.put("شغل/خطة.md", "خطة العمل")
        chosen = true; m.placeChosen()
        assertEquals(listOf("درس 2", "عاشر"), m.s.folder.files.map { it.title }); assertEquals(1, m.s.folder.folders.single().count); assertEquals("نص", m.s.folder.files[0].preview)
        m.openFolder("شغل"); assertEquals(listOf("Library", "شغل"), m.s.folder.trail.map { it.name }); assertEquals("خطة.md", m.s.folder.files.single().name)
        assertTrue(m.back()); assertEquals("", m.s.folder.key); assertFalse(m.back())
        m.leavePlace(); assertEquals(LibraryStage.SETUP, m.s.stage); assertEquals(3, tree.files.size)
    }

    @Test fun losingTheFolderLosesNothing() {
        tree.put("أ.md", "نص أول")
        val m = opened(); m.open("أ.md"); m.edit(); m.type("نص تاني")
        tree.dead = true; m.refresh()
        assertEquals(LibraryStage.LOST, m.s.stage); assertNull(m.s.editor)
        tree.dead = false; m.placeChosen(); m.open("أ.md"); m.edit()
        assertEquals("نص تاني", m.editor.text); assertTrue(m.s.editor!!.restored)
        m.save(SaveMode.ORIGINAL); assertEquals("نص تاني", text("أ.md"))
    }

    @Test fun pinsTagsFiltersAndHiding() {
        tree.put("أ.md", "أ"); tree.put("ب.md", "ب"); tree.put("جوه/ج.md", "ج")
        val m = opened()
        m.setPinned("ب.md", true); assertEquals("ب.md", m.s.folder.files.first().key)
        m.setTags("جوه/ج.md", listOf("دين")); assertEquals(listOf("دين"), m.s.tags); m.setTag("دين"); assertEquals("جوه/ج.md", m.s.folder.files.single().key)
        m.setTags("جوه", listOf("شغل")); assertEquals(listOf("دين", "شغل"), m.s.tags); m.setTag("شغل"); assertEquals("جوه", m.s.folder.folders.single().key); assertTrue(m.s.folder.files.isEmpty()); m.setTags("جوه", emptyList())
        m.setTag(null); m.setFavourite("جوه", true); m.setFilter(LibraryFilter.FAVOURITES); assertEquals("جوه", m.s.folder.folders.single().key); assertTrue(m.s.folder.files.isEmpty())
        m.setFilter(LibraryFilter.ALL); m.hide("أ.md", true); assertEquals(1, m.s.folder.files.size); assertEquals(1, m.s.folder.hidden)
        m.showHidden(true); assertEquals("أ.md", m.s.folder.files.single().key); assertTrue("أ.md" in tree.files); assertTrue(m.back()); assertFalse(m.s.folder.showingHidden)
        m.setSort(LibrarySort.NEWEST); assertEquals(LibrarySort.NEWEST, opened().s.sort)
        assertTrue(LibraryShelf.NATURAL.compare("أحمد 2", "احمد 10") < 0)
    }

    @Test fun readsRemembersAndMarks() {
        val t = "# باب\n\nكلام عن الصبر كتير.\n\nوكلام عن الشكر."
        tree.put("أ.md", t); tree.put("ب.pdf", "%PDF")
        var m = opened(); m.open("أ.md")
        val r = m.s.reader!!
        assertEquals("باب", r.title); assertEquals(1, r.outline.size); assertFalse(r.loading); assertTrue(r.editable)
        val at = t.indexOf("الصبر"); m.addMark(MarkKind.NOTE, TextSpan(at, at + 5), "مهم"); m.addMark(MarkKind.BOOKMARK, TextSpan(at, at))
        assertEquals(listOf("الصبر", "الصبر كتير."), m.s.reader!!.marks.map { it.quote })
        m.find("كلام"); assertEquals(2, m.s.reader!!.find!!.hits.size); m.findStep(true); assertEquals(1, m.s.reader!!.find!!.current); m.findStep(true); assertEquals(0, m.s.reader!!.find!!.current)
        val place = t.indexOf("وكلام"); m.readAt(place, .7f)
        m.edit(); assertEquals(place, m.s.reader!!.start); m.closeEditor()
        assertTrue(m.back()); assertNull(m.s.reader!!.find); assertTrue(m.back()); assertNull(m.s.reader)
        assertEquals("أ.md", m.s.recent.single().key); assertEquals(.7f, m.s.reading.single().progress!!, .001f)
        // Changed from another app: the marks and the place go with their words.
        tree.put("أ.md", "سطر جديد.\n\n$t"); m = opened(); m.open("أ.md")
        assertEquals(place + 11, m.s.reader!!.start); assertEquals(TextSpan(at + 11, at + 16), m.s.reader!!.marks.first().at)
        m.open("ب.pdf"); assertEquals(LibraryAsk.OpenOutside("ب.pdf"), asks.last())
    }

    /** The file changed under an open page: a mark put on the old text still lands on its words. */
    @Test fun aMarkOnAnOldPageFindsItsWords() {
        val t = "كلام عن الصبر الجميل وكلام عن الشكر"
        tree.put("أ.md", t); val m = opened(); m.open("أ.md")
        tree.put("أ.md", "مقدمة طويلة. $t"); m.refresh(); assertTrue(m.s.reader!!.changedOutside)
        val at = t.indexOf("الشكر"); m.addMark(MarkKind.HIGHLIGHT, TextSpan(at, at + 5))
        m.reloadReader(); assertFalse(m.s.reader!!.changedOutside)
        assertEquals(TextSpan(at + 13, at + 18), m.s.reader!!.marks.single().at)
        // Gone altogether, then put back by hand.
        tree.put("أ.md", "نص مختلف خالص"); m.refresh(); m.reloadReader()
        val loose = m.s.reader!!.loose.single(); m.placeMark(loose.id); assertNotNull(m.s.reader!!.placing)
        m.addMark(loose.kind, TextSpan(3, 8)); assertEquals(listOf("مختلف"), m.s.reader!!.marks.map { it.quote }); assertTrue(m.s.reader!!.loose.isEmpty())
    }

    @Test fun writesAndSaves() {
        tree.put("أ.md", "سطر\r\nتاني\r\n")
        val m = opened(); m.open("أ.md"); m.edit(); assertEquals("سطر\nتاني\n", m.editor.text); assertFalse(m.s.editor!!.dirty)
        m.type("سطر\nتالت\n"); assertTrue(m.s.editor!!.dirty); assertNotNull(m.s.editor!!.draftAt)
        m.type("سطر\nتاني\n"); assertFalse(m.s.editor!!.dirty); assertNull(store.draft("أ.md"))
        m.type("سطر\nتالت\n"); m.save(SaveMode.ORIGINAL)
        assertEquals("سطر\r\nتالت\r\n", text("أ.md")); assertFalse(m.s.editor!!.dirty); assertNull(store.draft("أ.md")); assertEquals("سطر تالت", m.s.folder.files.single().preview)
        m.type("سطر\nرابع\n"); m.save(SaveMode.COPY)
        assertEquals("سطر\r\nتالت\r\n", text("أ.md")); assertEquals("سطر\r\nرابع\r\n", text("أ (2).md")); assertEquals("أ (2).md", m.s.editor!!.key)
        m.closeEditor(); assertNull(m.s.editor); assertEquals("أ (2).md", m.s.reader!!.key); assertEquals(emptyList<LibraryProblem>(), problems())
    }

    @Test fun neverSavesOverSomeoneElsesChange() {
        tree.put("أ.md", "الأصل"); val m = opened(); m.open("أ.md"); m.edit(); m.type("كلامي")
        tree.put("أ.md", "كلام غيري"); m.save(SaveMode.ORIGINAL)
        assertEquals(LibraryProblem.CHANGED_OUTSIDE, m.s.editor!!.problem); assertEquals("كلام غيري", text("أ.md")); assertEquals("كلامي", store.draft("أ.md")!!.text)
        // After a restart too.
        val again = opened(); again.open("أ.md"); again.edit(); assertEquals(LibraryProblem.CHANGED_OUTSIDE, again.s.editor!!.problem)
        again.save(SaveMode.ORIGINAL); assertEquals("كلام غيري", text("أ.md"))
        again.save(SaveMode.COPY); assertEquals("كلامي", text("أ (2).md")); assertNull(store.draft("أ.md"))
        again.closeEditor(); again.open("أ.md"); again.edit(); assertEquals("كلام غيري", again.editor.text)
    }

    @Test fun aSaveCutOffIsPutBack() {
        tree.put("أ.md", "النص القديم كله"); val m = opened(); m.open("أ.md"); m.edit(); m.type("النص الجديد كله وأطول")
        tree.dieAfter = 13; m.save(SaveMode.ORIGINAL); assertEquals(LibraryStage.LOST, m.s.stage)
        tree.dead = false; val again = opened()
        assertEquals("النص القديم كله", text("أ.md")); again.open("أ.md"); again.edit(); assertEquals("النص الجديد كله وأطول", again.editor.text); assertNull(again.s.editor!!.problem)
    }

    @Test fun oldEncodingsAndPlacesThatCantBeWritten() {
        tree.put("قديم.txt", "كلام قديم".toByteArray(charset("windows-1256"))); val m = opened(); m.open("قديم.txt"); m.edit(); m.type("كلام 😀")
        m.save(SaveMode.ORIGINAL); assertEquals(LibraryProblem.CANT_ENCODE, m.s.editor!!.problem); m.save(SaveMode.COPY); assertEquals("كلام 😀", text("قديم (2).txt"))
        m.type("تاني"); tree.cannotOverwrite = true; m.save(SaveMode.ORIGINAL); assertEquals(LibraryProblem.READ_ONLY, m.s.editor!!.problem); assertEquals("كلام 😀", text("قديم (2).txt"))
        m.dropDraft(); assertEquals("كلام 😀", m.editor.text); assertFalse(m.s.editor!!.dirty)
        writable = false; opened().also { it.open("قديم.txt"); assertFalse(it.s.reader!!.editable); it.edit(); assertNull(it.s.editor) }
    }

    @Test fun aNewFileComesBackUntilItIsSaved() {
        val m = opened(); m.newFile("خاطرة", DocKind.MARKDOWN); assertNull(m.s.editor!!.key); m.type("أول كلمة"); m.closeEditor()
        assertTrue(tree.files.isEmpty()); val again = opened(); assertEquals("أول كلمة", again.editor.text); assertTrue(again.s.editor!!.restored)
        again.save(SaveMode.ORIGINAL); assertEquals("أول كلمة", text("خاطرة.md")); assertEquals("خاطرة.md", again.s.editor!!.key); assertTrue(store.newDrafts().isEmpty())
        again.closeEditor(); again.closeReader(); again.newFile("خاطرة", DocKind.MARKDOWN); assertEquals(LibraryProblem.NAME_TAKEN, problems().single()); assertNull(again.s.editor)
        again.newFile("فاضي", DocKind.TEXT); again.closeEditor(); assertTrue(store.newDrafts().isEmpty())
    }

    /** Another folder with the very same file in it: nothing of the first one is shown or saved there, and all of it is back with the first. */
    @Test fun anotherFolderWhileWriting() {
        tree.put("أ.md", "نص أول"); val m = opened(); m.open("أ.md"); m.addMark(MarkKind.NOTE, TextSpan(0, 2), "مهم"); m.setPinned("أ.md", true)
        m.edit(); m.type("مسودة"); m.closeEditor(); m.closeReader(); m.newFile("خاطرة", DocKind.MARKDOWN); m.type("لسه")
        root = "ب"; m.placeChosen()
        assertNull(m.s.editor); assertNull(m.s.reader); assertFalse(m.s.folder.files.single().pinned)
        m.open("أ.md"); assertTrue(m.s.reader!!.marks.isEmpty()); m.edit(); assertEquals("نص أول", m.editor.text); assertFalse(m.s.editor!!.dirty)
        m.closeEditor(); m.closeReader(); tree.put("ب.md", "الصبر"); m.refresh(); root = "أ"; tree.files.remove("ب.md"); m.placeChosen()
        assertEquals("لسه", m.editor.text); m.closeEditor(); m.search("الصبر"); assertTrue(m.s.search.results.isEmpty()); m.search("")
        m.open("أ.md"); assertEquals("مهم", m.s.reader!!.marks.single().note); m.edit(); assertEquals("مسودة", m.editor.text); assertEquals("نص أول", text("أ.md"))
    }

    @Test fun aTextTooBigToSaveStaysADraft() {
        tree.put("أ.md", "قديم"); val m = opened(); m.open("أ.md"); m.edit(); m.type("a".repeat(SafeWriter.MAX + 1)); m.save(SaveMode.ORIGINAL)
        assertEquals(LibraryProblem.TOO_BIG, m.s.editor!!.problem); assertEquals("قديم", text("أ.md")); assertEquals(SafeWriter.MAX + 1, store.draft("أ.md")!!.text.length)
    }

    /** Another file is opened while the first one's keeper still sleeps: the second is kept too. */
    @Test fun theNextFileIsKeptAsADraftToo() {
        tree.put("أ.md", "أ"); tree.put("ب.md", "ب"); val gate = CompletableDeferred<Unit>()
        val m = model { if (it == 1_000L) gate.await() }; m.shown()
        m.open("أ.md"); m.edit(); m.type("أول"); m.closeEditor(); m.closeReader(); m.open("ب.md"); m.edit(); m.type("تاني")
        assertNull(store.draft("ب.md")); gate.complete(Unit); assertEquals("تاني", store.draft("ب.md")!!.text); assertEquals("أول", store.draft("أ.md")!!.text)
    }

    /** Longer than what Android gives in one row. */
    @Test fun aVeryLongDraft() {
        val long = "كلمة 😀 ".repeat(150_000); tree.put("أ.md", "x"); val m = opened(); m.open("أ.md"); m.edit(); m.type(long)
        assertEquals(long, store.draft("أ.md")!!.text)
    }

    @Test fun renamesAndMovesKeepEverything() {
        tree.put("شغل/أ.md", "كلام عن الصبر"); tree.put("ب.md", "x"); val m = opened()
        m.open("شغل/أ.md"); m.addMark(MarkKind.HIGHLIGHT, TextSpan(8, 13)); m.closeReader()
        m.openFolder("شغل"); m.rename("شغل/أ.md", "خطة"); assertEquals(setOf("شغل/خطة.md", "ب.md"), tree.files.keys); assertEquals(1, store.marks("شغل/خطة.md").size)
        m.back(); m.newFolder("أرشيف"); m.move(listOf("شغل"), "أرشيف"); assertEquals(1, store.marks("أرشيف/شغل/خطة.md").size); m.search("الصبر"); assertEquals("أرشيف/شغل/خطة.md", m.s.search.results.single().item.key)
        assertEquals("الصبر", m.s.search.results.single().let { h -> h.hits.single().let { h.snippet.substring(it.start, it.end) } })
        m.search(""); m.move(listOf("أرشيف"), "أرشيف/شغل"); m.rename("ب.md", "a/b"); assertEquals(LibraryProblem.BAD_NAME, problems().last()); assertTrue("ب.md" in tree.files); assertTrue(m.s.pending.isEmpty())
        m.loadFolders(); assertEquals(listOf("", "أرشيف", "أرشيف/شغل"), m.s.folders!!.map { it.key }); assertEquals(listOf(0, 1, 2), m.s.folders!!.map { it.depth })
    }

    @Test fun deletesOnlyWhatWasTold() {
        tree.put("ف/أ.md", "كلام"); tree.put("ف/جوه/ب.md", "كلام"); tree.put("ج.md", "x"); val m = opened()
        m.askRemove(listOf("ف")); assertEquals(2 to 2, m.s.removal!!.let { it.files to it.folders })
        tree.put("ف/جديد.md", "مهم"); m.confirmRemove(); assertEquals(4, tree.files.size); assertEquals(3, m.s.removal!!.files)
        m.cancelRemove(); m.confirmRemove(); assertEquals(4, tree.files.size)
        m.askRemove(listOf("ف", "ف/أ.md")); m.confirmRemove(); assertEquals(setOf("ج.md"), tree.files.keys); assertNull(m.s.removal); assertEquals(setOf("ج.md"), index.all().keys)
    }

    /** What starts with a dot isn't on the page, but it goes with the folder: the user is told. */
    @Test fun deletingAFolderCountsHiddenFilesToo() {
        tree.put("ف/.سر.txt", "x"); tree.put("ف/.git/config", "x"); val m = opened(); m.openFolder("ف"); assertTrue(m.s.folder.files.isEmpty()); m.openFolder("")
        m.askRemove(listOf("ف")); assertEquals(2 to 2, m.s.removal!!.let { it.files to it.folders })
        tree.put("ف/.جديد", "x"); m.confirmRemove(); assertEquals(3, tree.files.size); assertEquals(3, m.s.removal!!.files)
    }

    /** One is added and gone from the waiting list; the one that failed is asked for again and must not get its number. */
    @Test fun aRetriedFileKeepsAnIdOfItsOwn() {
        val m = opened(); var ok = false
        m.receive(listOf(LibraryImport.Source("أ.md") { "أ".byteInputStream() }, LibraryImport.Source("ب.md") { if (ok) "ب".byteInputStream() else null }))
        m.startImport(); ok = true; m.retryImport()
        assertEquals(2, m.s.import!!.items.map { it.id }.distinct().size); assertEquals(listOf("أ.md", "ب.md"), m.s.import!!.items.map { it.key }); assertEquals("ب", text("ب.md"))
    }

    @Test fun addsFiles() {
        tree.put("موجود.md", "قديم"); tree.put("شغل/x.md", "x"); val m = opened()
        fun src(n: String, t: String) = LibraryImport.Source(n) { t.byteInputStream() }
        var ok = false
        m.receive(listOf(src("جديد.md", "أ"), src("موجود.md", "ب"), src("نسخة.md", "قديم"), LibraryImport.Source("عنيد.md") { if (ok) "ع".byteInputStream() else null }))
        assertEquals(listOf(ImportStatus.READY, ImportStatus.NAME_TAKEN, ImportStatus.DUPLICATE, ImportStatus.FAILED), m.s.import!!.items.map { it.status })
        assertEquals(1, tree.files.keys.count { it == "موجود.md" })
        m.setImportTarget("شغل"); assertEquals(ImportStatus.READY, m.s.import!!.items[1].status); m.setImportTarget("")
        m.setImportChoice(m.s.import!!.items[1].id, ImportChoice.RENAME, "تا"); m.setImportChoice(m.s.import!!.items[1].id, ImportChoice.RENAME, "تاني."); assertEquals("تاني.", m.s.import!!.items[1].newName); m.startImport()
        assertEquals(listOf(ImportStatus.DONE, ImportStatus.DONE, ImportStatus.SKIPPED, ImportStatus.FAILED), m.s.import!!.items.map { it.status }); assertEquals("ب", text("تاني.md")); assertEquals("قديم", text("موجود.md"))
        ok = true; m.retryImport(); assertEquals("ع", text("عنيد.md")); assertEquals(3, m.s.import!!.done); assertTrue(m.s.import!!.finished)
        m.closeImport(); assertNull(m.s.import); assertTrue(File(tmp.root, "inbox").listFiles()!!.isEmpty()); assertEquals(4, m.s.folder.files.size)
    }

    /** None could be read: they can be asked for again before anything is added, and nothing is added until the user says. */
    @Test fun filesThatCouldNotBeReadAreAskedForAgain() {
        val m = opened(); var ok = false
        m.receive(listOf(LibraryImport.Source("أ.md") { if (ok) "أ".byteInputStream() else null })); assertEquals(ImportStatus.FAILED, m.s.import!!.items.single().status)
        m.retryImport(); assertEquals(ImportStatus.FAILED, m.s.import!!.items.single().status); assertFalse(m.s.import!!.receiving)
        ok = true; m.receive(listOf(LibraryImport.Source("ب.md") { "ب".byteInputStream() })); m.setImportChoice(m.s.import!!.items[1].id, ImportChoice.RENAME, "ت.md")
        m.retryImport(); assertEquals(listOf("ب.md" to "ت.md", "أ.md" to "أ.md"), m.s.import!!.items.map { it.name to it.newName }); assertTrue(m.s.import!!.items.all { it.status == ImportStatus.READY }); assertTrue(tree.files.isEmpty())
        m.startImport(); assertEquals(setOf("أ.md", "ت.md"), tree.files.keys)
    }

    /** Shared, then Nova was closed before the user chose where. */
    @Test fun sharedFilesWaitThroughARestart() {
        chosen = false; val m = model(); m.shown(); m.receive(listOf(LibraryImport.Source("أ.md") { "نص".byteInputStream() })); assertEquals(1, m.s.import!!.items.size)
        chosen = true; val again = opened(); again.startImport(); assertEquals("نص", text("أ.md"))
    }

    @Test fun readingDataGoesOutAndComesBack() {
        tree.put("أ.md", "كلام عن الصبر"); val m = opened(); m.open("أ.md"); m.addMark(MarkKind.NOTE, TextSpan(8, 13), "مهم")
        val out = ByteArrayOutputStream(); m.exportTo { out }; m.removeMark(m.s.reader!!.marks.single().id); m.closeReader()
        m.importFrom { out.toByteArray().inputStream() }; m.open("أ.md"); assertEquals("مهم", m.s.reader!!.marks.single().note)
        m.importFrom { "شيء آخر".byteInputStream() }; assertEquals(LibraryProblem.BROKEN, problems().single())
    }
}
