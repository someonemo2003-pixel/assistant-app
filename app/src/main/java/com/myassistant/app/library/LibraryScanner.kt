package com.myassistant.app.library

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Brings the index up to date with the folder, reading only files that are new or changed. It can be stopped between any
 * two files and goes on from there the next time. Runs only while the library is open.
 */
class LibraryScanner(private val tree: LibraryTree, private val store: LibraryStore, private val index: LibraryIndex) {
    /** [left] files still to read. */
    data class Step(val done: Int, val left: Int)

    /** [whole] = every folder could be read, so what wasn't seen is really gone. */
    class Listing(val files: List<LibraryTree.Entry>, val folders: List<LibraryTree.Entry>, val whole: Boolean)

    suspend fun list(): Listing {
        val files = ArrayList<LibraryTree.Entry>()
        val folders = ArrayList<LibraryTree.Entry>()
        val queue = ArrayDeque(listOf("" to 0))
        var whole = true
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (folder, depth) = queue.removeFirst()
            val here = try { tree.list(folder) } catch (e: LibraryException) {
                if (folder.isEmpty() || e.problem == LibraryProblem.NO_ACCESS) throw e
                whole = false
                continue
            }
            for (e in here) if (!e.folder) files += e else { folders += e; if (depth < DEPTH) queue += e.key to depth + 1 else whole = false }
            if (files.size > FILES) { whole = false; break }
        }
        return Listing(files, folders, whole)
    }

    suspend fun scan(onStep: (Step) -> Unit = {}): Listing {
        val now = list()
        val known = index.all()
        val changed = now.files.filter { e -> known[e.key].let { it == null || it.size != e.size || it.modified != e.modified || unread(e, it) } }.sortedByDescending { it.modified }
        changed.forEachIndexed { i, e ->
            currentCoroutineContext().ensureActive()
            onStep(Step(i, changed.size - i))
            // One bad file doesn't stop the rest; it can still be found by its name.
            try { read(e) } catch (x: LibraryException) {
                if (x.problem == LibraryProblem.NO_ACCESS) throw x
                index.put(LibraryIndex.Entry(e.key, e.size, e.modified, title(e.name), "", null), null)
            }
        }
        if (now.whole) {
            val present = now.files.mapTo(HashSet()) { it.key }
            // Those of a scan that was stopped or couldn't see every folder are still among them.
            store.rejoin(present, index.fresh())
            index.settled()
            index.remove(known.keys - present)
        }
        onStep(Step(changed.size, 0))
        return now
    }

    /** A text that couldn't be read the last time, though it isn't too big: worth another try. */
    private fun unread(e: LibraryTree.Entry, known: LibraryIndex.Entry) = known.print == null && e.size <= SafeWriter.MAX && DocKind.of(e.name).editable

    /** Reads one file into the index; returns its print. */
    fun read(e: LibraryTree.Entry): String? {
        val kind = DocKind.of(e.name)
        if (!kind.editable) {
            val print = if (e.size in 1..PRINTED) tree.print(e.key) else null
            index.put(LibraryIndex.Entry(e.key, e.size, e.modified, title(e.name), "", print), null)
            return print
        }
        val bytes = tree.read(e.key, SafeWriter.MAX)
        val print = TextCodec.print(bytes)
        val text = try { TextCodec.decode(bytes).text } catch (_: LibraryException) {
            // Read whole, but it isn't text: known by its name, and not tried again until it changes.
            index.put(LibraryIndex.Entry(e.key, e.size, e.modified, title(e.name), "", print), null)
            return print
        }
        val title = title(e.name, text, kind)
        index.put(LibraryIndex.Entry(e.key, e.size, e.modified, title, MarkdownDoc.preview(text, kind, title), print), text)
        if (store.get(e.key) != null) store.follow(e.key, text, print, e.size, e.modified)
        return print
    }

    companion object {
        private const val DEPTH = 24
        private const val FILES = 20_000
        private const val PRINTED = 100L * 1024 * 1024

        /** The name without its ending; a Markdown file that opens with a heading is called by it. */
        fun title(name: String, text: String = "", kind: DocKind = DocKind.of(name)): String {
            val plain = LibraryNames.split(name).first
            if (kind != DocKind.MARKDOWN) return plain
            val first = MarkdownDoc.blocks(text.take(1_000), kind).firstOrNull() ?: return plain
            return if (first.kind == BlockKind.HEADING && first.level == 1) first.text.replace('\n', ' ').trim().take(120).ifEmpty { plain } else plain
        }
    }
}
