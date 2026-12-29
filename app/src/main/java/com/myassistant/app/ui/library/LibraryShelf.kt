package com.myassistant.app.ui.library

import com.myassistant.app.library.DocKind
import com.myassistant.app.library.DocRow
import com.myassistant.app.library.LibraryIndex
import com.myassistant.app.library.LibraryScanner
import com.myassistant.app.library.LibraryTree
import com.myassistant.app.library.SearchText

/** Files, what was read from them and what the user did with them, put together for the screens (pure, for tests). */
class LibraryShelf(val rows: Map<String, DocRow>, val read: Map<String, LibraryIndex.Entry>, /** Every file was seen at least once. */ private val whole: Boolean) {
    /** How many files are somewhere under each folder. */
    private val counts = HashMap<String, Int>().apply {
        for (k in read.keys) { var f = LibraryTree.parent(k); while (f.isNotEmpty()) { merge(f, 1, Int::plus); f = LibraryTree.parent(f) } }
    }

    private fun item(key: String, folder: Boolean, size: Long, modified: Long): LibraryItem {
        val name = LibraryTree.name(key)
        val row = rows[key]
        val e = read[key]
        return LibraryItem(
            key, name, if (folder) name else e?.title ?: LibraryScanner.title(name), if (folder) DocKind.FOLDER else DocKind.of(name), modified, size,
            if (folder) null else e?.preview, row?.progress, row?.pinned == true, row?.favourite == true, row?.tags.orEmpty(),
            if (folder) counts[key] ?: if (whole) 0 else null else null, row?.color, row?.icon, LibraryTree.parent(key),
        )
    }

    fun item(key: String): LibraryItem? = read[key]?.let { item(key, false, it.size, it.modified) }

    /** It, or a folder it is in, was taken off the page. */
    fun hidden(key: String): Boolean { var k = key; while (k.isNotEmpty()) { if (rows[k]?.hidden == true) return true; k = LibraryTree.parent(k) }; return false }

    /** What the open folder shows. With a filter or a tag it is everything under the folder that fits. */
    fun page(s: LibraryUiState, entries: List<LibraryTree.Entry>): FolderState {
        val f = s.folder
        val all = if (s.filter == LibraryFilter.ALL && s.tag == null) entries.map { item(it.key, it.folder, it.size, it.modified) } else {
            val folders = if (s.filter != LibraryFilter.UNFINISHED) rows.values.filter { it.folder && it.key in counts } else emptyList()
            (folders.map { item(it.key, true, 0, 0) } + read.values.map { item(it.key, false, it.size, it.modified) })
                .filter { it.key != f.key && LibraryTree.inside(it.key, f.key) && fits(it, s) }
        }
        val (off, on) = all.partition { hidden(it.key) }
        val shown = (if (f.showingHidden) off else on).sortedWith(order(s.sort))
        val (folders, files) = shown.partition { it.kind == DocKind.FOLDER }
        return f.copy(loading = false, problem = null, folders = folders, files = files, hidden = off.size)
    }

    private fun fits(i: LibraryItem, s: LibraryUiState) = (s.tag == null || s.tag in i.tags) && when (s.filter) {
        LibraryFilter.ALL -> true
        LibraryFilter.PINNED -> i.pinned
        LibraryFilter.FAVOURITES -> i.favourite
        LibraryFilter.UNFINISHED -> unfinished(i)
    }

    private fun unfinished(i: LibraryItem) = i.progress != null && i.progress < READ

    /** The last files opened, newest first. */
    fun recent(only: (LibraryItem) -> Boolean = { true }): List<LibraryItem> = rows.values.filter { it.opened > 0 && !it.folder && !hidden(it.key) }
        .sortedByDescending { it.opened }.asSequence().mapNotNull { item(it.key) }.filter(only).take(SHORT).toList()

    fun reading(): List<LibraryItem> = recent { unfinished(it) && it.progress!! > 0 }

    fun tags(): List<String> = rows.values.filter { if (it.folder) it.key in counts else it.key in read }.flatMap { it.tags }.distinct().sortedWith(NATURAL)

    companion object {
        /** Past this a file counts as read: the last lines rarely reach the top of the screen. */
        const val READ = .98f
        private const val SHORT = 12

        private fun order(sort: LibrarySort): Comparator<LibraryItem> {
            val name = Comparator<LibraryItem> { a, b -> NATURAL.compare(a.title, b.title) }
            val by = when (sort) {
                LibrarySort.NAME -> name
                LibrarySort.NEWEST -> compareByDescending<LibraryItem> { it.modified }.then(name)
                LibrarySort.OLDEST -> compareBy<LibraryItem> { it.modified }.then(name)
                LibrarySort.SIZE -> compareByDescending<LibraryItem> { it.size }.then(name)
            }
            return compareByDescending<LibraryItem> { it.pinned }.then(by).thenBy { it.key }
        }

        /** "درس 2" before "درس 10", and أ with ا. */
        val NATURAL = Comparator<String> { a, b ->
            val x = PARTS.findAll(SearchText.fold(a).text).map { it.value }.toList()
            val y = PARTS.findAll(SearchText.fold(b).text).map { it.value }.toList()
            for (i in 0 until minOf(x.size, y.size)) {
                val n = x[i].toBigIntegerOrNull()
                val m = y[i].toBigIntegerOrNull()
                val c = if (n != null && m != null) n.compareTo(m) else x[i].compareTo(y[i])
                if (c != 0) return@Comparator c
            }
            x.size - y.size
        }
        private val PARTS = Regex("[0-9]+|[^0-9]+")
    }
}
