package com.myassistant.app.ui.library

import androidx.compose.runtime.snapshotFlow
import com.myassistant.app.library.Anchors
import com.myassistant.app.library.DecodedText
import com.myassistant.app.library.DocKind
import com.myassistant.app.library.Draft
import com.myassistant.app.library.LibraryException
import com.myassistant.app.library.LibraryImport
import com.myassistant.app.library.LibraryIndex
import com.myassistant.app.library.LibraryNames
import com.myassistant.app.library.LibraryProblem
import com.myassistant.app.library.LibraryScanner
import com.myassistant.app.library.LibrarySideData
import com.myassistant.app.library.LibraryStore
import com.myassistant.app.library.LibraryTree
import com.myassistant.app.library.MarkKind
import com.myassistant.app.library.MarkdownDoc
import com.myassistant.app.library.SafeWriter
import com.myassistant.app.library.SearchText
import com.myassistant.app.library.TextCodec
import com.myassistant.app.library.TextFormat
import com.myassistant.app.library.TextSpan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

/** The chosen folder, open. [root] is Android's lasting name for it: what Nova keeps about its files goes by it. */
class OpenPlace(val place: LibraryPlace, val tree: LibraryTree, val root: String)

/** The folder the user chose. */
interface LibraryPlaces {
    /** Null when none is chosen; NO_ACCESS when Android doesn't let Nova in any more. */
    fun open(): OpenPlace?
    fun leave()
}

/** What only the screen's host can do: Android's own pickers and other apps. */
sealed interface LibraryAsk {
    data class PickPlace(val suggested: Boolean) : LibraryAsk
    data object PickFiles : LibraryAsk
    data class OpenOutside(val key: String) : LibraryAsk
    data object ExportReading : LibraryAsk
    data object ImportReading : LibraryAsk
}

/**
 * «مكتبتي» itself: turns what the screens ask for into work on the files, away from the main thread, and tells them how it
 * went. [scope] is the main thread's; all of the fields here are touched only from it.
 *
 * Changes to files take turns ([work]) and stop the scan first, so it never works from a list that is already old.
 */
class LibraryModel(
    private val places: LibraryPlaces,
    private val store: LibraryStore,
    private val index: LibraryIndex,
    private val writer: SafeWriter,
    private val inbox: LibraryImport,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) : LibraryActions {
    private val _state = MutableStateFlow(LibraryUiState())
    val state = _state.asStateFlow()
    private val now get() = _state.value
    private val _events = Channel<LibraryEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()
    private val _asks = Channel<LibraryAsk>(Channel.BUFFERED)
    val asks = _asks.receiveAsFlow()

    val editor = EditorController()

    private var tree: LibraryTree? = null
    private val work = Mutex()
    private var shelf = LibraryShelf(emptyMap(), emptyMap(), false)
    /** What the open folder holds, as last listed. */
    private var entries = emptyList<LibraryTree.Entry>()
    private var whole = false
    private var left = 0

    private var opening: Job? = null
    private var folderJob: Job? = null
    private var scanJob: Job? = null
    private var searchJob: Job? = null
    private var readerJob: Job? = null
    private var findJob: Job? = null

    init { scope.launch { snapshotFlow { editor.changes }.collect { typed() } } }

    // ---------- helpers ----------

    /** Work off the main thread. Only [LibraryException] comes out: other errors can carry file names. */
    private suspend fun <T> bg(block: suspend () -> T): T = withContext(io) {
        try { block() } catch (e: CancellationException) { throw e } catch (e: LibraryException) { throw e } catch (_: Exception) { throw LibraryException(LibraryProblem.FAILED) }
    }

    private fun go(block: suspend () -> Unit): Job = scope.launch { try { block() } catch (e: LibraryException) { failed(e.problem) } }

    private fun said(text: String) { _events.trySend(LibraryEvent.Said(text)) }
    private fun failed(p: LibraryProblem) { if (p == LibraryProblem.NO_ACCESS) lost() else _events.trySend(LibraryEvent.Failed(p)) }

    /** Android closed the folder. What was being written is kept, and all of it is back when the folder is. */
    private fun lost() {
        if (tree == null && now.stage == LibraryStage.LOST) return
        tree = null
        scanJob?.cancel(); searchJob?.cancel(); readerJob?.cancel()
        // On its own: what found out may be one of the jobs just stopped.
        scope.launch {
            try { keepDraft(); keepPlace() } catch (_: LibraryException) { }
            writing = null; open = null
            _state.update { it.copy(stage = LibraryStage.LOST, reader = null, editor = null, removal = null, pending = emptySet(), import = it.import?.copy(running = false, receiving = false)) }
        }
    }

    // ---------- the folder ----------

    /** The screen came up, or came back from another app. */
    fun shown() { if (opening?.isActive != true) { if (tree == null) begin() else refresh() } }

    /** The screen is going away and Nova may be stopped after it: nothing waits for later. */
    fun leaving() { val text = if (now.editor?.dirty == true) editor.text else null; stay(); go { text?.let { keepDraft(it) }; keepPlace() } }

    /** Another folder was picked. */
    fun placeChosen() {
        val text = if (now.editor?.dirty == true) editor.text else null
        go {
            text?.let { keepDraft(it) }; keepPlace()
            work.withLock { quiet(); tree = null }
            writing = null; open = null; whole = false; entries = emptyList()
            _state.update { s ->
                s.copy(stage = LibraryStage.LOADING, folder = FolderState(), search = SearchState(), reader = null, editor = null, removal = null, import = s.import?.copy(target = FolderChoice("", "")))
            }
            begin()
        }
    }

    /** Stops what reads the folder in the background. */
    private suspend fun quiet() { folderJob?.cancelAndJoin(); scanJob?.cancelAndJoin() }

    private fun begin() {
        opening?.cancel()
        opening = go {
            scanJob?.cancelAndJoin()
            bg { load() }
            val opened = try { bg { places.open() } } catch (e: LibraryException) { lost(); return@go }
            if (opened == null) { _state.update { it.copy(stage = LibraryStage.SETUP, place = null) }; return@go }
            val t = opened.tree
            val back = bg {
                store.enter(opened.root); writer.enter(opened.root)
                // The index is only ever about one folder; it's made again from the files.
                if (store.setting("indexed") != opened.root) { index.clear(); store.set("indexed", opened.root) }
                writer.recover(t)
            }
            tree = t
            _state.update { it.copy(stage = LibraryStage.READY, place = opened.place) }
            if (back.any { it.outcome == SafeWriter.Outcome.RESTORED }) said("فيه حفظ كان اتقطع، ورجّعنا الملف سليم.")
            show("")
            bg { inbox.waiting() }.takeIf { it.isNotEmpty() && now.import?.receiving != true }?.let { offer(it) }
            if (now.editor == null) bg { store.newDrafts().firstOrNull() }?.let(::resume)
        }
    }

    private fun load() {
        fun <T : Enum<T>> pick(all: List<T>, name: String?, usual: T) = all.firstOrNull { it.name == name } ?: usual
        val layout = pick(LibraryLayout.entries, store.setting("layout"), LibraryLayout.GRID)
        val sort = pick(LibrarySort.entries, store.setting("sort"), LibrarySort.NAME)
        val s = store.setting("reader")?.split('|')
        style = if (s?.size != 3) ReaderStyle() else ReaderStyle(
            pick(ReaderFont.entries, s[0], ReaderFont.PLEX), (s[1].toIntOrNull() ?: 18).coerceIn(ReaderStyle.SIZES), (s[2].toFloatOrNull() ?: 1.7f).coerceIn(ReaderStyle.LINES),
        )
        _state.update { it.copy(layout = layout, sort = sort) }
    }

    override fun choosePlace(suggested: Boolean) { _asks.trySend(LibraryAsk.PickPlace(suggested)) }

    override fun leavePlace() {
        val text = if (now.editor?.dirty == true) editor.text else null
        go {
            text?.let { keepDraft(it) }; keepPlace()
            work.withLock { quiet(); tree = null; bg { places.leave(); index.clear() } }
            writing = null; open = null; whole = false; entries = emptyList()
            _state.update { LibraryUiState(stage = LibraryStage.SETUP, layout = it.layout, sort = it.sort) }
        }
    }

    override fun refresh() {
        if (tree == null) { begin(); return }
        folderJob?.cancel()
        folderJob = go { list(now.folder.key); scan(); checkOpen() }
    }

    private fun trail(key: String): List<FolderChoice> {
        val out = mutableListOf(FolderChoice("", now.place?.name.orEmpty(), 0))
        var k = ""
        if (key.isNotEmpty()) for (p in key.split('/')) { k = LibraryTree.child(k, p); out += FolderChoice(k, p, out.size) }
        return out
    }

    private fun show(key: String) {
        folderJob?.cancel()
        entries = emptyList()
        _state.update { it.copy(folder = FolderState(key, trail(key), showingHidden = it.folder.showingHidden && it.folder.key == key)) }
        folderJob = go { list(key); if (!whole && scanJob?.isActive != true) scan() }
    }

    private suspend fun list(key: String) {
        val t = tree ?: return
        try { entries = bg { t.list(key) } } catch (e: LibraryException) {
            when {
                e.problem == LibraryProblem.NO_ACCESS -> lost()
                // Deleted or renamed from outside while it was open.
                e.problem == LibraryProblem.NOT_FOUND && key.isNotEmpty() -> show(LibraryTree.parent(key))
                e.problem == LibraryProblem.NOT_FOUND -> lost()
                else -> _state.update { it.copy(folder = it.folder.copy(loading = false, problem = e.problem)) }
            }
            return
        }
        rebuild()
    }

    /** Draws the page again from what is known; no file is read. */
    private suspend fun rebuild() {
        val whole = whole
        shelf = bg { LibraryShelf(store.all(), index.all(), whole) }
        redraw()
    }

    private fun redraw() = _state.update { s ->
        val tags = shelf.tags()
        val c = if (s.tag != null && s.tag !in tags) s.copy(tag = null) else s
        val home = s.folder.key.isEmpty()
        c.copy(
            folder = if (tree == null || s.folder.problem != null && entries.isEmpty()) s.folder else shelf.page(c, entries), tags = tags,
            recent = if (home) shelf.recent() else emptyList(), reading = if (home) shelf.reading() else emptyList(),
            search = s.search.copy(results = s.search.results.map { h -> shelf.item(h.item.key)?.let { h.copy(item = it) } ?: h }, unread = left),
        )
    }

    /** Reads what is new or changed, a file at a time, while the library stays usable. */
    private fun scan() {
        val t = tree ?: return
        val before = scanJob
        scanJob = go {
            before?.cancelAndJoin()
            var drawn = 0
            try {
                val seen = bg {
                    LibraryScanner(t, store, index).scan { step ->
                        left = step.left
                        if (step.done - drawn >= 25) { drawn = step.done; scope.launch { if (tree === t) runCatching { rebuild() }.onFailure { if (it is CancellationException) throw it } } }
                    }
                }
                whole = whole || seen.whole
            } finally { left = 0 }
            rebuild()
            if (now.search.active) search(now.search.query)
        }
    }

    /** A change to files: one at a time, and nobody can tap the same thing twice. */
    private fun change(keys: Collection<String>, block: suspend (LibraryTree) -> Unit) {
        if (tree == null || keys.any { it in now.pending }) return
        _state.update { it.copy(pending = it.pending + keys) }
        go {
            try { work.withLock { tree?.let { t -> scanJob?.cancelAndJoin(); block(t) } } } finally { _state.update { it.copy(pending = it.pending - keys.toSet()) } }
        }.invokeOnCompletion { if (tree != null) refresh() }
    }

    /** A change to what Nova keeps about files; the files aren't touched. */
    private fun note(block: () -> Unit) { go { bg { block() }; rebuild() } }

    // ---------- moving around ----------

    override fun openFolder(key: String) { searchJob?.cancel(); _state.update { it.copy(search = SearchState()) }; show(key) }

    override fun back(): Boolean {
        val s = now
        when {
            s.removal != null -> cancelRemove()
            s.import != null -> if (!s.import.running && !s.import.receiving) closeImport()
            s.editor != null -> closeEditor()
            s.reader?.placing != null -> placeMark(null)
            s.reader?.find != null -> find(null)
            s.reader?.focus == true -> setFocus(false)
            s.reader != null -> closeReader()
            s.stage != LibraryStage.READY -> return false
            s.search.active -> search("")
            s.folder.showingHidden -> showHidden(false)
            s.tag != null -> setTag(null)
            s.filter != LibraryFilter.ALL -> setFilter(LibraryFilter.ALL)
            s.folder.key.isNotEmpty() -> openFolder(LibraryTree.parent(s.folder.key))
            else -> return false
        }
        return true
    }

    override fun setLayout(layout: LibraryLayout) { _state.update { it.copy(layout = layout) }; go { bg { store.set("layout", layout.name) } } }
    override fun setSort(sort: LibrarySort) { _state.update { it.copy(sort = sort) }; redraw(); go { bg { store.set("sort", sort.name) } } }
    override fun setFilter(filter: LibraryFilter) { _state.update { it.copy(filter = filter) }; redraw() }
    override fun setTag(tag: String?) { _state.update { it.copy(tag = tag) }; redraw() }
    override fun showHidden(on: Boolean) { _state.update { it.copy(folder = it.folder.copy(showingHidden = on)) }; redraw() }

    override fun search(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) { _state.update { it.copy(search = SearchState()) }; return }
        _state.update { it.copy(search = it.search.copy(query = query, running = true, unread = left)) }
        searchJob = go {
            pause(150)
            val words = SearchText.words(query)
            val keys = bg { index.search(query) }
            fun publish(hits: List<SearchHit>, running: Boolean) = _state.update { it.copy(search = it.search.copy(results = hits, running = running, unread = left)) }
            // Names first, at once; then the words around what was found, file by file.
            val hits = keys.mapNotNull { k -> shelf.item(k)?.let { SearchHit(it, it.preview.orEmpty(), emptyList(), null) } }.toMutableList()
            publish(hits.toList(), true)
            for ((i, h) in hits.withIndex()) {
                val t = tree ?: break
                if (i >= SNIPPETS) break
                if (!h.item.kind.editable) continue
                val s = try { bg { SearchText.snippet(TextCodec.decode(t.read(h.item.key, SafeWriter.MAX)).text, words) } } catch (e: LibraryException) {
                    if (e.problem == LibraryProblem.NO_ACCESS) throw e
                    null
                } ?: continue
                hits[i] = h.copy(snippet = s.first, hits = s.second, offset = s.third)
                publish(hits.toList(), true)
            }
            publish(hits.toList(), false)
        }
    }

    override fun loadFolders() {
        val t = tree ?: return
        _state.update { it.copy(folders = null) }
        go {
            val all = bg { LibraryScanner(t, store, index).list().folders }
            val sorted = all.sortedWith { a, b -> compare(a.key.split('/'), b.key.split('/')) }
            _state.update { it.copy(folders = listOf(FolderChoice("", it.place?.name.orEmpty())) + sorted.map { f -> FolderChoice(f.key, f.name, f.key.count { c -> c == '/' } + 1) }) }
        }
    }

    private fun compare(a: List<String>, b: List<String>): Int {
        for (i in 0 until minOf(a.size, b.size)) LibraryShelf.NATURAL.compare(a[i], b[i]).let { if (it != 0) return it else if (a[i] != b[i]) return a[i].compareTo(b[i]) }
        return a.size - b.size
    }

    // ---------- files and folders ----------

    override fun open(key: String, offset: Int?) {
        val kind = shelf.item(key)?.kind ?: entries.firstOrNull { it.key == key }?.let { if (it.folder) DocKind.FOLDER else null } ?: DocKind.of(LibraryTree.name(key))
        when {
            kind == DocKind.FOLDER || shelf.rows[key]?.folder == true -> openFolder(key)
            kind.editable -> read(key, offset)
            else -> openOutside(key)
        }
    }

    override fun openOutside(key: String) { _asks.trySend(LibraryAsk.OpenOutside(key)); go { bg { store.opened(key, clock()) }; rebuild() } }

    override fun newFolder(name: String) { val at = now.folder.key; change(listOf(NEW)) { t -> bg { t.newFolder(at, LibraryNames.check(name)) } } }

    /** The name typed, with the file's own ending when the new one says nothing Nova knows. */
    private fun named(name: String, old: String): String {
        val n = LibraryNames.check(name)
        val kind = DocKind.of(old)
        if (kind == DocKind.of(n) && kind != DocKind.OTHER || kind.editable && DocKind.of(n).editable) return n
        val ext = LibraryNames.split(old).second
        return if (ext.isEmpty() || n.endsWith(ext, ignoreCase = true)) n else LibraryNames.check(n + ext)
    }

    /** The same for a file being added: what can't be in a name is taken out instead of failing the file. */
    private fun usable(name: String, old: String) = named(LibraryNames.clean(name, old), old)

    override fun rename(key: String, name: String) = change(listOf(key)) { t ->
        val e = bg {
            val old = t.find(key) ?: throw LibraryException(LibraryProblem.NOT_FOUND)
            val new = if (old.folder) LibraryNames.check(name) else named(name, old.name)
            if (new == old.name) null else t.rename(key, new).also { follow(t, key, it) }
        }
        if (e != null) rekey(key, e.key)
    }

    override fun move(keys: List<String>, folder: String) = change(keys) { t ->
        var last: LibraryProblem? = null
        var n = 0
        // A folder takes what is in it along.
        for (k in keys.filter { a -> keys.none { it != a && LibraryTree.inside(a, it) } }) {
            try {
                val e = bg { t.move(k, folder).also { follow(t, k, it) } }
                rekey(k, e.key); n++
            } catch (e: LibraryException) { last = e.problem; if (last == LibraryProblem.NO_ACCESS) break }
        }
        if (n > 0) said(if (n == 1) "اتنقل." else "اتنقلوا.")
        last?.let { failed(it) }
    }

    /** All that Nova keeps about a file goes with it to its new path. */
    private fun follow(t: LibraryTree, from: String, e: LibraryTree.Entry) {
        val under = index.all().keys.filter { LibraryTree.inside(it, from) }
        store.moved(from, e.key)
        for (k in under + from) writer.renamed(k, e.key + k.removePrefix(from))
        // Its words are in the index under the old name; the next scan would get there too.
        if (e.folder) index.folderMoved(from, e.key) else { index.remove(listOf(from)); runCatching { LibraryScanner(t, store, index).read(e) } }
    }

    private fun rekey(from: String, to: String) {
        fun String.new() = if (LibraryTree.inside(this, from)) to + removePrefix(from) else this
        open = open?.let { it.at(it.key.new()) }
        writing?.let { it.folder = it.folder.new(); if (it.key != null) { it.key = it.key!!.new(); it.name = LibraryTree.name(it.key!!) } }
        _state.update { s ->
            val f = s.folder.key.new()
            s.copy(
                reader = s.reader?.let { it.copy(key = it.key.new(), folder = it.folder.new()) }, editor = s.editor?.let { it.copy(key = it.key?.new()) },
                folder = if (f == s.folder.key) s.folder else s.folder.copy(key = f, trail = trail(f)),
            )
        }
    }

    private fun isFolder(key: String) = shelf.rows[key]?.folder ?: entries.any { it.key == key && it.folder }

    override fun setPinned(key: String, on: Boolean) { val f = isFolder(key); note { store.pinned(key, f, on) } }
    override fun setFavourite(key: String, on: Boolean) {
        val f = isFolder(key)
        _state.update { s -> s.copy(reader = s.reader?.let { if (it.key == key) it.copy(favourite = on) else it }) }
        note { store.favourite(key, f, on) }
    }
    override fun setTags(key: String, tags: List<String>) { val f = isFolder(key); note { store.tags(key, tags, f) } }
    override fun setLook(key: String, color: Int?, icon: Int?) = note { store.look(key, color, icon) }
    override fun hide(key: String, on: Boolean) { val f = isFolder(key); note { store.hidden(key, f, on) } }

    private fun count(t: LibraryTree, keys: List<String>): RemovalPlan {
        var files = 0
        var folders = 0
        for (k in keys) t.count(k).let { files += it.files; folders += it.folders }
        return RemovalPlan(keys, LibraryTree.name(keys.first()), files, folders, keys.sumOf { store.markCount(it) })
    }

    override fun askRemove(keys: List<String>) {
        val t = tree ?: return
        val top = keys.filter { a -> a.isNotEmpty() && keys.none { it != a && LibraryTree.inside(a, it) } }.distinct()
        if (top.isEmpty()) return
        _state.update { it.copy(removal = RemovalPlan(top, LibraryTree.name(top.first()), 0, 0, 0, counting = true)) }
        go {
            try { val plan = bg { count(t, top) }; _state.update { if (it.removal?.keys == top) it.copy(removal = plan) else it } }
            catch (e: LibraryException) { _state.update { if (it.removal?.keys == top) it.copy(removal = null) else it }; throw e }
        }
    }

    override fun cancelRemove() = _state.update { it.copy(removal = null) }

    override fun confirmRemove() {
        val plan = now.removal?.takeIf { !it.counting } ?: return
        change(plan.keys) { t ->
            // More in it than the user was told: ask again instead.
            val real = bg { count(t, plan.keys) }
            if (real.files > plan.files || real.folders > plan.folders) { _state.update { it.copy(removal = real) }; return@change }
            _state.update { it.copy(removal = null) }
            for (k in plan.keys) {
                bg { t.delete(k); store.removed(k); index.removeUnder(k) }
                if (now.reader?.key?.let { LibraryTree.inside(it, k) } == true) { open = null; _state.update { it.copy(reader = null) } }
            }
            said("اتمسح.")
        }
    }

    // ---------- adding files ----------

    /** Where to read a file from again when it couldn't be copied the first time. */
    private val sources = HashMap<Long, LibraryImport.Source>()
    private var importJob: Job? = null

    override fun pickFiles() { _asks.trySend(LibraryAsk.PickFiles) }

    /** Files picked, or shared from another app. They are Nova's own copies before this returns to the user. */
    fun receive(from: List<LibraryImport.Source>) {
        if (from.isEmpty()) return
        val target = now.import?.target ?: FolderChoice(now.folder.key, now.folder.trail.lastOrNull()?.name ?: "")
        val before = importJob
        _state.update { it.copy(import = (it.import ?: ImportState(target = target)).copy(receiving = true, finished = false)) }
        importJob = go {
            before?.join()
            try {
                val had = bg { inbox.waiting().size }
                val all = bg { inbox.receive(from) }
                val new = all.drop(had)
                new.zip(from).forEach { (w, s) -> sources[w.id] = s }
                if (new.size < from.size) said("ممكن تضيف لحد ${LibraryImport.MOST} ملف في المرة.")
                offer(all)
            } finally { received() }
        }
    }

    private fun received() = _state.update { it.copy(import = it.import?.copy(receiving = false)) }

    /** Asks the app a file came from once more. Null when that can't be done any more, as after a restart. */
    private suspend fun again(id: Long): LibraryImport.Waiting? {
        val s = sources.remove(id) ?: return null
        return bg { inbox.drop(id); inbox.receive(listOf(s)).last() }.also { sources[it.id] = s }
    }

    /** Shows what waits, and what stands in the way of each in the folder chosen. */
    private suspend fun offer(list: List<LibraryImport.Waiting>) {
        val target = now.import?.target ?: FolderChoice(now.folder.key, now.folder.trail.lastOrNull()?.name ?: "")
        val t = tree
        val check = if (t == null) emptyMap() else try { bg { inbox.check(list, t, index, target.key) } } catch (e: LibraryException) {
            if (e.problem == LibraryProblem.NO_ACCESS) throw e
            emptyMap()
        }
        val items = list.map { w ->
            val (clash, free) = check[w.id] ?: (LibraryImport.Clash.NONE to w.name)
            ImportItem(
                w.id, w.name, DocKind.of(w.name), w.size,
                if (w.problem != null) ImportStatus.FAILED else when (clash) {
                    LibraryImport.Clash.NONE -> ImportStatus.READY
                    LibraryImport.Clash.DUPLICATE -> ImportStatus.DUPLICATE
                    LibraryImport.Clash.NAME_TAKEN -> ImportStatus.NAME_TAKEN
                },
                when (clash) { LibraryImport.Clash.NONE -> ImportChoice.ADD; LibraryImport.Clash.DUPLICATE -> ImportChoice.SKIP; LibraryImport.Clash.NAME_TAKEN -> ImportChoice.RENAME },
                free, w.problem,
            )
        }
        _state.update { it.copy(import = ImportState(false, target, items)) }
    }

    override fun setImportTarget(folder: String) {
        val i = now.import ?: return
        if (i.running || i.receiving) return
        _state.update { it.copy(import = i.copy(target = FolderChoice(folder, if (folder.isEmpty()) it.place?.name.orEmpty() else LibraryTree.name(folder)))) }
        go { offer(bg { inbox.waiting() }) }
    }

    private fun item(id: Long, make: (ImportItem) -> ImportItem) =
        _state.update { s -> s.copy(import = s.import?.let { i -> i.copy(items = i.items.map { if (it.id == id) make(it) else it }) }) }

    override fun setImportChoice(id: Long, choice: ImportChoice, newName: String?) {
        if (now.import?.running == true) return
        // As typed, letter by letter; made into a name that works when it's added.
        item(id) { it.copy(choice = choice, newName = newName ?: it.newName) }
    }

    override fun startImport() {
        val i = now.import ?: return
        if (i.running || i.receiving || tree == null) return
        importJob = go { copyIn(i.items.filter { it.status == ImportStatus.READY || it.status == ImportStatus.DUPLICATE || it.status == ImportStatus.NAME_TAKEN }) }
    }

    private suspend fun copyIn(items: List<ImportItem>) {
        val target = now.import?.target?.key ?: return
        _state.update { it.copy(import = it.import?.copy(running = true, finished = false)) }
        try {
            val waiting = bg { inbox.waiting() }.associateBy { it.id }
            for (i in items) {
                val w = waiting[i.id]
                if (i.choice == ImportChoice.SKIP) { bg { inbox.drop(i.id) }; item(i.id) { it.copy(status = ImportStatus.SKIPPED) }; continue }
                item(i.id) { it.copy(status = ImportStatus.COPYING, problem = null) }
                try {
                    val e = work.withLock {
                        val t = tree ?: throw LibraryException(LibraryProblem.NO_ACCESS)
                        bg {
                            if (w == null) throw LibraryException(LibraryProblem.NOT_FOUND)
                            val name = LibraryNames.free(if (i.choice == ImportChoice.RENAME) usable(i.newName, i.name) else i.name, t.list(target).map { it.name })
                            inbox.add(w, t, target, name).also { runCatching { LibraryScanner(t, store, index).read(it) } }
                        }
                    }
                    sources.remove(i.id)
                    item(i.id) { it.copy(status = ImportStatus.DONE, key = e.key, newName = e.name) }
                } catch (e: LibraryException) {
                    item(i.id) { it.copy(status = ImportStatus.FAILED, problem = e.problem) }
                    if (e.problem == LibraryProblem.NO_ACCESS) throw e
                }
            }
        } finally { _state.update { it.copy(import = it.import?.copy(running = false, finished = true)) } }
        refresh()
    }

    override fun retryImport() {
        val i = now.import ?: return
        if (i.running || i.receiving || tree == null) return
        val failed = i.items.filter { it.status == ImportStatus.FAILED }
        if (!i.finished) {
            // Nothing was added yet: they join the rest, and the user still says when and where.
            _state.update { it.copy(import = i.copy(receiving = true)) }
            importJob = go {
                try {
                    if (failed.mapNotNull { again(it.id) }.isEmpty()) said(GONE)
                    offer(bg { inbox.waiting() })
                    val chosen = i.items.associateBy { it.id }
                    _state.update { s ->
                        s.copy(import = s.import?.let { n -> n.copy(items = n.items.map { x -> chosen[x.id]?.takeIf { it.status == x.status }?.let { x.copy(choice = it.choice, newName = it.newName) } ?: x }) })
                    }
                } finally { received() }
            }
            return
        }
        importJob = go {
            val again = ArrayList<ImportItem>()
            val waiting = bg { inbox.waiting() }.associateBy { it.id }
            var gone = 0
            for (f in failed) {
                if (waiting[f.id]?.problem == null && waiting[f.id] != null) { again += f; continue }
                // It never got as far as Nova.
                val w = again(f.id)
                if (w == null) { gone++; continue }
                val new = f.copy(id = w.id, size = w.size, problem = w.problem)
                item(f.id) { new }
                if (w.problem == null) again += new
            }
            if (gone > 0) said(GONE)
            copyIn(again)
        }
    }

    override fun closeImport() {
        val job = importJob
        _state.update { it.copy(import = null) }
        go { job?.cancelAndJoin(); sources.clear(); bg { inbox.clear() }; if (tree != null) refresh() }
    }

    // ---------- reading ----------

    private class OpenText(val key: String, val text: String, val print: String, val size: Long, val modified: Long) {
        val folded by lazy { SearchText.fold(text) }
        fun at(key: String) = OpenText(key, text, print, size, modified)
    }
    private var open: OpenText? = null
    private var style = ReaderStyle()
    private var place: Pair<Int, Float>? = null
    private var lastAt: Int? = null
    private var placeJob: Job? = null

    private fun reader(make: (ReaderState) -> ReaderState) = _state.update { s -> s.copy(reader = s.reader?.let(make)) }

    private fun read(key: String, offset: Int?) {
        val t = tree ?: return
        val old = readerJob
        val last = now.reader
        if (last?.key != key) { savePlace(); open = null; lastAt = null }
        val name = LibraryTree.name(key)
        val title = shelf.item(key)?.title ?: LibraryScanner.title(name)
        _state.update { it.copy(reader = if (last?.key == key) last.copy(loading = true, problem = null) else ReaderState(key, title, DocKind.of(name), LibraryTree.parent(key), start = offset ?: 0, style = style)) }
        readerJob = go {
            old?.cancelAndJoin()
            try {
                val (o, r) = bg {
                    val e = t.find(key) ?: throw LibraryException(LibraryProblem.NOT_FOUND)
                    val bytes = t.read(key, SafeWriter.MAX)
                    val o = OpenText(key, TextCodec.decode(bytes).text, TextCodec.print(bytes), e.size, e.modified)
                    val kind = DocKind.of(name)
                    val blocks = MarkdownDoc.blocks(o.text, kind)
                    store.follow(key, o.text, o.print, e.size, e.modified)
                    store.opened(key, clock())
                    val row = store.get(key)
                    val (placed, loose) = store.marks(key).map { it.mark() }.partition { it.at != null }
                    o to ReaderState(
                        key, LibraryScanner.title(name, o.text, kind), kind, LibraryTree.parent(key), false, null, MarkdownDoc.sections(blocks), MarkdownDoc.outline(blocks), MarkdownDoc.words(blocks),
                        (offset ?: row?.place ?: 0).coerceIn(0, o.text.length), placed, loose, style, last?.takeIf { it.key == key }?.focus == true,
                        editable = kind.editable && e.canWrite && now.place?.writable == true, favourite = row?.favourite == true,
                    )
                }
                open = o
                lastAt = null
                _state.update { if (it.reader?.key == key) it.copy(reader = r) else it }
                rebuild()
            } catch (e: LibraryException) {
                if (e.problem == LibraryProblem.NO_ACCESS) throw e
                reader { if (it.key == key) it.copy(loading = false, problem = e.problem) else it }
            }
        }
    }

    override fun closeReader() {
        savePlace()
        readerJob?.cancel(); findJob?.cancel()
        open = null
        _state.update { it.copy(reader = null) }
    }

    override fun reloadReader() { now.reader?.let { savePlace(); read(it.key, null) } }

    /** Another app may have changed the open file. */
    private suspend fun checkOpen() {
        val o = open ?: return
        val t = tree ?: return
        val changed = bg { t.find(o.key)?.let { (it.size != o.size || it.modified != o.modified) && t.print(o.key) != o.print } ?: false }
        if (changed && open === o) reader { it.copy(changedOutside = true) }
    }

    override fun setReaderStyle(style: ReaderStyle) {
        val s = style.copy(size = style.size.coerceIn(ReaderStyle.SIZES), line = style.line.coerceIn(ReaderStyle.LINES))
        this.style = s
        reader { it.copy(style = s) }
        go { bg { store.set("reader", "${s.font.name}|${s.size}|${s.line}") } }
    }

    override fun setFocus(on: Boolean) = reader { it.copy(focus = on) }

    override fun readAt(offset: Int, progress: Float) {
        if (open == null) return
        place = offset to progress
        lastAt = offset
        if (placeJob?.isActive != true) placeJob = go { pause(1_500); keepPlace() }
    }

    private suspend fun keepPlace() {
        val o = open ?: return
        val (at, progress) = place ?: return
        place = null
        bg { keep(o, at, progress) }
    }

    /** The same, when the text is about to be let go of. */
    private fun savePlace() {
        val o = open ?: return
        val last = place
        place = null
        go { last?.let { (at, progress) -> bg { keep(o, at, progress) } }; rebuild() }
        stay()
    }

    /** The page may be drawn anew (after writing, a rotation, another screen): it opens where the reading is. */
    private fun stay() { lastAt?.let { at -> reader { it.copy(start = at) } } }

    private fun keep(o: OpenText, offset: Int, progress: Float) {
        val at = offset.coerceIn(0, o.text.length)
        store.reading(o.key, at, o.text.substring(at, minOf(at + 60, o.text.length)), o.text.length, progress.coerceIn(0f, 1f))
        settle(o)
    }

    /** The file on the phone is already another version than the one on the screen: its places are looked for again. */
    private fun settle(o: OpenText) { if (store.get(o.key)?.print != o.print) store.unfollow(o.key) }

    override fun find(query: String?) {
        findJob?.cancel()
        if (query == null) { reader { it.copy(find = null) }; return }
        reader { it.copy(find = FindState(query, it.find?.hits.orEmpty().takeIf { query.isNotBlank() }.orEmpty(), it.find?.current ?: -1)) }
        val o = open ?: return
        findJob = go {
            pause(120)
            val hits = bg { SearchText.find(o.folded, query) }
            val from = place?.first ?: now.reader?.start ?: 0
            reader { it.copy(find = FindState(query, hits, hits.indexOfFirst { h -> h.start >= from }.let { i -> if (i < 0 && hits.isNotEmpty()) 0 else i })) }
        }
    }

    override fun findStep(forward: Boolean) = reader { r ->
        val f = r.find
        if (f == null || f.hits.isEmpty()) r else r.copy(find = f.copy(current = Math.floorMod(f.current + if (forward) 1 else -1, f.hits.size)))
    }

    private suspend fun marks(key: String) {
        val (placed, loose) = bg { store.marks(key).map { it.mark() }.partition { it.at != null } }
        reader { if (it.key == key) it.copy(marks = placed, loose = loose) else it }
    }

    /** A place with no words in it can't be found again: the rest of its line goes with it. */
    private fun worded(text: String, at: TextSpan): TextSpan? {
        val a = at.start.coerceIn(0, text.length)
        val z = at.end.coerceIn(a, text.length)
        if (z > a) return TextSpan(a, z)
        val start = (a until text.length).firstOrNull { !text[it].isWhitespace() } ?: return null
        val line = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        return TextSpan(start, minOf(line, start + 80))
    }

    override fun addMark(kind: MarkKind, at: TextSpan, note: String, color: Int) {
        val o = open ?: return
        val span = worded(o.text, at) ?: return
        val placing = now.reader?.placing
        reader { it.copy(placing = null) }
        go {
            bg {
                val a = Anchors.of(o.text, span)
                val same = store.marks(o.key).firstOrNull { it.kind == kind && kind != MarkKind.NOTE && !it.loose && it.anchor.start == span.start && it.anchor.end == span.end }
                when {
                    placing != null -> store.placeMark(placing.id, a)
                    same != null -> store.changeMark(same.id, same.note, color)
                    else -> store.addMark(o.key, kind, a, note, color, clock())
                }
                settle(o)
            }
            marks(o.key)
        }
    }

    override fun changeMark(id: Long, note: String, color: Int) { val key = now.reader?.key ?: return; go { bg { store.changeMark(id, note, color) }; marks(key) } }
    override fun removeMark(id: Long) { val key = now.reader?.key ?: return; go { bg { store.removeMark(id) }; marks(key) } }
    override fun placeMark(id: Long?) = reader { r -> r.copy(placing = id?.let { i -> r.loose.firstOrNull { it.id == i } }) }

    // ---------- writing ----------

    private class Writing(var key: String?, var folder: String, var name: String, /** The print of the file the text started from. */ var base: String?, var before: DecodedText?, var draft: Long) {
        /** [EditorController.changes] when the text was last the same as the file. */
        var clean = 0L
        /** …and when it was last kept as a draft. */
        var kept = 0L
    }
    private var writing: Writing? = null
    private val drafts = Mutex()
    private var draftJob: Job? = null
    /** What [draftJob] is for. */
    private var drafting: Writing? = null

    private fun writer(make: (EditorState) -> EditorState) = _state.update { s -> s.copy(editor = s.editor?.let(make)) }

    private fun fill(w: Writing, text: String, dirty: Boolean) {
        writing = null // the letters put in now aren't typing
        editor.load(text)
        w.kept = editor.changes
        w.clean = if (dirty) -1 else editor.changes
        writing = w
    }

    override fun edit() {
        val r = now.reader ?: return
        if (!r.editable || r.loading || now.editor != null) return
        savePlace()
        _state.update { it.copy(editor = EditorState(r.key, r.title, r.kind)) }
        go { load(r.key, true) }
    }

    private suspend fun load(key: String, withDraft: Boolean) {
        val t = tree ?: return
        try {
            val (before, print, draft) = bg {
                val bytes = t.read(key, SafeWriter.MAX)
                val d = TextCodec.decode(bytes)
                var draft = store.draft(key)
                // The save worked and Nova was stopped before it could say so.
                if (draft != null && (!withDraft || draft.text == d.text)) { store.dropDraft(draft.id); draft = null }
                Triple(d, TextCodec.print(bytes), draft)
            }
            if (now.editor?.key != key) return
            fill(Writing(key, LibraryTree.parent(key), LibraryTree.name(key), draft?.base ?: print, before, draft?.id ?: 0), draft?.text ?: before.text, draft != null)
            writer {
                it.copy(loading = false, dirty = draft != null, restored = draft != null, draftAt = draft?.at, problem = if (draft != null && draft.base != print) LibraryProblem.CHANGED_OUTSIDE else null)
            }
        } catch (e: LibraryException) {
            _state.update { it.copy(editor = null) }
            throw e
        }
    }

    override fun newFile(name: String, kind: DocKind) {
        if (now.editor != null) return
        val folder = now.folder.key
        val n = try {
            val typed = LibraryNames.check(name)
            if (DocKind.of(typed) == kind) typed else LibraryNames.check(typed + if (kind == DocKind.TEXT) ".txt" else ".md")
        } catch (e: LibraryException) { _events.trySend(LibraryEvent.Failed(e.problem)); return }
        if (entries.any { it.name.equals(n, ignoreCase = true) }) { _events.trySend(LibraryEvent.Failed(LibraryProblem.NAME_TAKEN)); return }
        go {
            val old = bg { store.newDrafts().firstOrNull { it.folder == folder && it.name == n } }
            if (old != null) resume(old) else {
                fill(Writing(null, folder, n, null, null, 0), "", false)
                _state.update { it.copy(editor = EditorState(null, LibraryScanner.title(n), DocKind.of(n), loading = false)) }
            }
        }
    }

    /** A new file that was begun and never saved. */
    private fun resume(d: Draft) {
        fill(Writing(null, d.folder, d.name, null, null, d.id), d.text, true)
        _state.update { it.copy(editor = EditorState(null, LibraryScanner.title(d.name), DocKind.of(d.name), loading = false, dirty = true, restored = true, draftAt = d.at)) }
    }

    /** Something was typed: it is safe in Nova about a second later, whatever happens to the phone. */
    private fun typed() {
        val w = writing ?: return
        if (editor.changes == w.kept || editor.changes == w.clean) return
        if (now.editor?.dirty == false) writer { it.copy(dirty = true) }
        // One that still sleeps for the text before this one doesn't count: it ends when it wakes.
        if (drafting === w && draftJob?.isActive == true) return
        drafting = w
        draftJob = go {
            while (writing === w && editor.changes != w.kept) { pause(if (w.long) 5_000 else 1_000); if (writing === w) keepDraft() }
        }
    }

    private val Writing.long get() = (before?.text?.length ?: 0) > 300_000

    /** [text] is given when the editor may be gone by the time it's this one's turn. */
    private suspend fun keepDraft(text: String = editor.text) {
        val w = writing ?: return
        val at = editor.changes
        if (at == w.kept) return
        drafts.withLock {
            if (writing !== w) return
            val time = clock()
            // Everything was taken back: there is nothing to keep.
            if (text == w.before?.text || w.key == null && text.isBlank()) {
                if (w.draft != 0L) bg { store.dropDraft(w.draft) }
                w.draft = 0; w.kept = at; w.clean = at
                if (editor.changes == at) writer { it.copy(dirty = false, draftAt = null) }
            } else {
                w.draft = bg { store.keepDraft(Draft(w.draft, w.key, w.folder, w.name, text, w.base, time)) }
                w.kept = at
                writer { it.copy(draftAt = time) }
            }
        }
    }

    override fun save(mode: SaveMode) {
        val s = now.editor ?: return
        val w = writing ?: return
        val t = tree ?: return
        if (s.saving || s.loading) return
        val text = editor.text
        val at = editor.changes
        writer { it.copy(saving = true, problem = null) }
        go {
            try {
                keepDraft(text)
                val into = w.key?.takeIf { mode == SaveMode.ORIGINAL }
                work.withLock {
                    // Another folder was chosen meanwhile: the text waits as a draft of the first one.
                    if (tree !== t) return@go
                    scanJob?.cancelAndJoin()
                    val (key, bytes) = bg { if (into != null) into to over(t, into, w, text) else beside(t, w, text) }
                    drafts.withLock {
                        bg {
                            val print = TextCodec.print(bytes)
                            t.find(key)?.let { e -> store.follow(key, text, print, e.size, e.modified); runCatching { LibraryScanner(t, store, index).read(e) } }
                            if (w.draft != 0L) store.dropDraft(w.draft)
                        }
                        w.draft = 0; w.key = key; w.folder = LibraryTree.parent(key); w.name = LibraryTree.name(key)
                        w.base = TextCodec.print(bytes); w.before = bg { TextCodec.decode(bytes) }
                        w.clean = at; w.kept = at
                    }
                    _state.update { it.copy(editor = it.editor?.copy(key = key, title = LibraryScanner.title(w.name, text), saving = false, dirty = editor.changes != at, restored = false, draftAt = null)) }
                }
                said(if (into != null || s.key == null) "اتحفظ." else "اتحفظت نسخة جديدة جنب الأصل.")
                typed()
                read(w.key!!, null)
                refresh()
            } catch (e: LibraryException) {
                val p = if (e.problem == LibraryProblem.UNSUPPORTED) LibraryProblem.READ_ONLY else e.problem
                writer { it.copy(saving = false, problem = p) }
                if (p == LibraryProblem.NO_ACCESS) throw e
                scan()
            }
        }
    }

    private fun over(t: LibraryTree, key: String, w: Writing, text: String): ByteArray {
        val before = w.before ?: throw LibraryException(LibraryProblem.FAILED)
        return TextCodec.encode(text, before.format, before).also { writer.save(t, key, w.base ?: throw LibraryException(LibraryProblem.CHANGED_OUTSIDE), it) }
    }

    private fun beside(t: LibraryTree, w: Writing, text: String): Pair<String, ByteArray> {
        // A copy can have letters the old encoding of the first one can't.
        val bytes = try { TextCodec.encode(text, w.before?.format ?: TextFormat.DEFAULT) } catch (_: LibraryException) { TextCodec.encode(text, TextFormat.DEFAULT) }
        if (bytes.size > SafeWriter.MAX) throw LibraryException(LibraryProblem.TOO_BIG)
        val name = LibraryNames.free(w.name, t.list(w.folder).map { it.name })
        val e = t.newFile(w.folder, name, bytes.inputStream())
        if (!runCatching { t.read(e.key, SafeWriter.MAX).contentEquals(bytes) }.getOrDefault(false)) { runCatching { t.delete(e.key) }; throw LibraryException(LibraryProblem.FAILED) }
        return e.key to bytes
    }

    override fun dropDraft() {
        val w = writing ?: return
        if (now.editor?.saving == true) return
        draftJob?.cancel()
        go {
            drafts.withLock { writing = null; if (w.draft != 0L) bg { store.dropDraft(w.draft) } }
            val key = w.key
            if (key == null) _state.update { it.copy(editor = null) } else { writer { it.copy(loading = true, restored = false, problem = null, draftAt = null) }; load(key, false) }
        }
    }

    override fun closeEditor() {
        if (now.editor?.saving == true) return
        val w = writing
        val text = editor.text
        go {
            if (w != null && writing === w) keepDraft(text)
            if (writing === w) writing = null
            _state.update { it.copy(editor = null) }
        }
    }

    // ---------- reading data ----------

    override fun exportReading() { _asks.trySend(LibraryAsk.ExportReading) }
    override fun importReading() { _asks.trySend(LibraryAsk.ImportReading) }

    fun exportTo(open: () -> OutputStream?) {
        go {
            keepPlace()
            bg {
                val out = open() ?: throw LibraryException(LibraryProblem.FAILED)
                out.use { it.write(LibrarySideData.write(store.all().values.map { r -> LibrarySideData.Item(r, store.marks(r.key)) }).toByteArray()) }
            }
            said("اتحفظت بيانات القراءة. الملفات نفسها مش جواها.")
        }
    }

    fun importFrom(open: () -> InputStream?) {
        go {
            val n = bg {
                val bytes = (open() ?: throw LibraryException(LibraryProblem.FAILED)).use { s ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(64 * 1024)
                    while (true) { val k = s.read(buf); if (k < 0) break; out.write(buf, 0, k); if (out.size() > 32 * 1024 * 1024) throw LibraryException(LibraryProblem.TOO_BIG) }
                    out.toByteArray()
                }
                LibrarySideData.merge(store, LibrarySideData.read(String(bytes)), index.all().mapValues { it.value.print })
            }
            rebuild()
            said(if (n == 0) "الملف ده مفيهوش بيانات قراءة." else "رجعت بيانات $n ملف.")
        }
    }

    private companion object {
        /** Stands for something that has no name yet, in [LibraryUiState.pending]. */
        const val NEW = ""
        const val SNIPPETS = 40
        const val GONE = "فيه ملفات لازم تختارها أو تشاركها من الأول."
    }
}
