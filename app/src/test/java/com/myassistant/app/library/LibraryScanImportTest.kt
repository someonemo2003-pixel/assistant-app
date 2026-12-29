package com.myassistant.app.library

import com.myassistant.app.bench.FakeContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream

class LibraryScanImportTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ctx = FakeContext(File(System.getProperty("java.io.tmpdir"), "library-scan"))
    private val store = LibraryStore(ctx)
    private val index = LibraryIndex(ctx)
    private val tree = MemoryTree()
    private val scanner = LibraryScanner(tree, store, index)
    private fun scan() = runBlocking { scanner.scan() }
    private fun problem(block: () -> Unit): LibraryProblem = try { block(); fail("should have failed"); error("") } catch (e: LibraryException) { e.problem }

    @Test fun readsOnlyWhatChanged() {
        tree.put("أ.md", "# عنوان الملف\n\nكلام عن **الصبر**"); tree.put("شغل/ب.txt", "عن الشكر"); tree.put("ج.pdf", "%PDF"); tree.put("تالف.md", byteArrayOf(0, 1, 2))
        scan()
        assertEquals("عنوان الملف" to "كلام عن الصبر", index.all()["أ.md"]!!.let { it.title to it.preview }); assertEquals(listOf("شغل/ب.txt"), index.search("شكر"))
        assertEquals(listOf("تالف.md"), index.search("تالف")); assertEquals(4, index.all().size)
        tree.reads = 0; scan(); assertEquals(0, tree.reads)
        tree.put("شغل/ب.txt", "عن السفر"); tree.delete("أ.md"); scan()
        assertEquals(1, tree.reads); assertEquals(listOf("شغل/ب.txt"), index.search("السفر")); assertTrue(index.search("الصبر").isEmpty())
    }

    @Test fun marksFollowAFileMovedInFiles() {
        val text = "فقرة عن الصبر"
        tree.put("أ.md", text); scan()
        store.follow("أ.md", text, TextCodec.print(text.toByteArray()), 1, 1)
        store.addMark("أ.md", MarkKind.NOTE, Anchors.of(text, TextSpan(8, 13)), "مهم", 0, 1)
        tree.move("أ.md", tree.newFolder("", "كتب").key); scan()
        assertEquals("مهم", store.marks("كتب/أ.md").single().note)
    }

    /** A folder that can't be read for a moment isn't an empty one. */
    @Test fun anUnreadableFolderLosesNothing() {
        tree.put("شغل/ب.md", "عن الشكر"); tree.put("أ.md", "x"); scan()
        store.follow("شغل/ب.md", "عن الشكر", "p", 1, 1)
        tree.closed = setOf("شغل"); tree.put("نسخة.md", "عن الشكر"); scan()
        assertEquals(setOf("نسخة.md", "شغل/ب.md"), index.search("الشكر").toSet()); assertTrue(store.get("شغل/ب.md") != null)
        tree.closed = setOf(""); assertEquals(LibraryProblem.FAILED, problem { scan() }); assertEquals(3, index.all().size)
    }

    @Test fun stopsWhenAskedAndGoesOnLater() {
        repeat(50) { tree.put("ملف $it.md", "نص رقم $it") }
        runBlocking {
            var job: Job? = null
            job = launch { try { scanner.scan { if (it.done == 10) job!!.cancel() } } catch (e: CancellationException) { throw e } }
            job.join()
        }
        assertEquals(11, index.all().size) // the file being read is finished
        tree.reads = 0; scan(); assertEquals(39, tree.reads); assertEquals(50, index.all().size)
    }

    /** A thousand files: the whole library again when nothing changed, and a search over all of it. */
    @Test fun aThousandFiles() {
        repeat(1_000) { tree.put("فولدر ${it % 20}/ملف $it.md", "# ملف $it\n\n" + "كلمة عربي مشكولةٌ ونص مصطنع. ".repeat(60) + if (it == 777) "إبرة" else "") }
        fun ms(b: () -> Unit): Long { val t = System.nanoTime(); b(); return (System.nanoTime() - t) / 1_000_000 }
        val first = ms { scan() }; val again = ms { scan() }; var hit = emptyList<String>(); val search = ms { hit = index.search("ابره") }
        println("library 1000 files: first scan $first ms, again $again ms, search $search ms")
        assertEquals(listOf("فولدر 17/ملف 777.md"), hit)
        assertTrue("again $again", again < 2_000); assertTrue("search $search", search < 1_000)
    }

    // ---------- adding ----------

    /** Renamed in Files while another folder couldn't be opened: its marks follow once everything can be seen. */
    @Test fun aRenameIsStillFoundAfterAnIncompleteScan() {
        val text = "كلام عن الصبر"; tree.put("أ.md", text); tree.put("شغل/ب.md", "x"); scan()
        store.follow("أ.md", text, TextCodec.print(text.toByteArray()), 1, 1); store.addMark("أ.md", MarkKind.NOTE, Anchors.of(text, TextSpan(8, 13)), "مهم", 0, 1)
        tree.closed = setOf("شغل"); tree.rename("أ.md", "ج.md"); scan(); assertTrue(store.marks("ج.md").isEmpty())
        tree.closed = emptySet(); scan(); assertEquals("مهم", store.marks("ج.md").single().note); assertTrue(store.marks("أ.md").isEmpty()); assertTrue(index.fresh().isEmpty())
    }

    /** It couldn't be read once; the next look at the folder reads it, though the file is the same. */
    @Test fun aFileThatFailedOnceIsReadLater() {
        tree.put("أ.md", "كلام عن الصبر"); tree.broken = setOf("أ.md"); scan(); assertTrue(index.search("الصبر").isEmpty())
        tree.broken = emptySet(); scan(); assertEquals(listOf("أ.md"), index.search("الصبر")); tree.reads = 0; scan(); assertEquals(0, tree.reads)
    }

    private fun import() = LibraryImport(File(tmp.root, "inbox"))
    private fun src(name: String?, text: String) = LibraryImport.Source(name) { text.byteInputStream() }

    @Test fun aMixedBatchTellsWhatHappenedToEach() {
        tree.put("موجود.md", "قديم"); tree.put("جوه/تاني.md", "مكرر"); scan()
        val bad = object : InputStream() { override fun read(): Int = throw java.io.IOException("/storage/emulated/0/سر.md") }
        val list = import().receive(listOf(src("جديد.md", "أ"), src("موجود.md", "ب"), src("اسم تاني.md", "مكرر"), LibraryImport.Source("تالف.pdf") { bad },
            LibraryImport.Source("راح.md") { null }, src("نسخة.md", "أ"), src("../../x/جديد.md", "ج"), src(null, "د")))
        assertEquals(listOf(LibraryProblem.FAILED, LibraryProblem.NOT_FOUND), list.mapNotNull { it.problem })
        val check = import().check(list, tree, index, "")
        val c = LibraryImport.Clash.entries
        assertEquals(listOf(c[0] to "جديد.md", c[2] to "موجود (2).md", c[1] to "اسم تاني.md", null, null, c[1] to "نسخة.md", c[2] to "جديد (2).md", c[0] to "ملف"), list.map { check[it.id] })
        for (w in import().waiting().filter { it.problem == null && check[it.id]!!.first != LibraryImport.Clash.DUPLICATE }) import().add(w, tree, "", check[w.id]!!.second)
        assertEquals("قديم", String(tree.files["موجود.md"]!!)); assertEquals("ب", String(tree.files["موجود (2).md"]!!)); assertEquals("ج", String(tree.files["جديد (2).md"]!!))
        assertEquals(4, import().waiting().size) // two duplicates and two that failed still wait for the user
        import().clear(); assertTrue(File(tmp.root, "inbox").listFiles()!!.isEmpty())
    }

    /** The index still remembers what the file had before it was changed outside Nova. */
    @Test fun aChangedFileIsNotADuplicate() {
        tree.put("أ.md", "نص واحد"); tree.put("ب.md", "نص تاني"); scan()
        val list = import().receive(listOf(src("جديد.md", "نص واحد"), src("كمان.md", "نص تاني"))); tree.put("أ.md", "نص غيره")
        assertEquals(listOf(LibraryImport.Clash.NONE, LibraryImport.Clash.DUPLICATE), import().check(list, tree, index, "").let { c -> list.map { c[it.id]!!.first } })
        tree.broken = setOf("ب.md"); assertEquals(LibraryImport.Clash.NONE, import().check(list, tree, index, "")[list[1].id]!!.first)
    }

    @Test fun aBadCopyIsTakenBackAndCanBeTriedAgain() {
        val w = import().receive(listOf(src("أ.md", "نص كامل"))).single()
        tree.damages = true
        assertEquals(LibraryProblem.FAILED, problem { import().add(w, tree, "", w.name) }); assertTrue(tree.files.isEmpty())
        tree.damages = false; import().add(import().waiting().single(), tree, "", w.name)
        assertEquals("نص كامل", String(tree.files["أ.md"]!!)); assertTrue(import().waiting().isEmpty())
        val again = import().receive(listOf(src("أ.md", "غيره"))).single()
        assertEquals(LibraryProblem.NAME_TAKEN, problem { import().add(again, tree, "", "أ.md") }); assertEquals("نص كامل", String(tree.files["أ.md"]!!))
    }

    @Test fun aHundredFilesWithOneBad() {
        val list = import().receive((1..100).map { if (it == 50) LibraryImport.Source("$it.md") { throw SecurityException() } else src("$it.md", "نص $it") })
        list.filter { it.problem == null }.forEach { import().add(it, tree, "", it.name) }
        assertEquals(99, tree.files.size); assertEquals(LibraryProblem.NO_ACCESS, import().waiting().single().problem)
    }
}
