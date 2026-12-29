package com.myassistant.app.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.myassistant.app.library.*

/** Opt-in fixture only. The real entry point never constructs this object. */
@Composable
internal fun LibraryDemoContent(
    stage: LibraryStage = LibraryStage.READY, writable: Boolean = true, onExit: () -> Unit = {},
) {
    val demo = remember(stage, writable) { LibraryDemo(stage, writable) }
    LibraryScreen(demo.state, demo, demo.controller, onExit)
}

/** Standalone preview fixture. No registration, persistence or access to the host. */
internal class LibraryDemo(stage: LibraryStage = LibraryStage.READY, writable: Boolean = true) : LibraryActions {
    val controller = EditorController()
    private val place = LibraryPlace("المكتبة", "Documents/Nova/Library", writable)
    var state by mutableStateOf(LibraryUiState(stage, place.takeUnless { stage == LibraryStage.SETUP }))
        private set

    private var entries = listOf<LibraryItem>()
    private val texts = mutableMapOf<String, String>()
    private val hidden = mutableSetOf<String>()
    private val offsets = mutableMapOf<String, Int>()
    private val annotations = mutableMapOf<String, List<Mark>>()
    private var style = ReaderStyle()
    private var seq = 1L

    init {
        add("رحلات", DocKind.FOLDER)
        add("مراجعي", DocKind.FOLDER, parent = "", color = 1, icon = 1)
        add("رصد النجوم", DocKind.FOLDER, parent = "رحلات", color = 2, icon = 2)
        val notes = buildString {
            appendLine("# دفتر المرصد")
            appendLine("في أول ليلة من الرحلة رسمنا خريطة صغيرة للسماء وحدّدنا الشمال.")
            for ((n, title) in listOf("الاستعداد", "على الطريق", "وقت الغروب", "أول رصد", "الخريطة", "العودة").withIndex()) {
                appendLine("\n## $title\n")
                appendLine("> محطة ${n + 1} من دفتر الفريق. دوّن وقت المشاهدة قبل ما ترسم.\n")
                repeat(4) { i ->
                    appendLine("في المحاولة رقم ${i + 1} غطّينا الكشّاف وسبنا عينينا تتعوّد على الضلمة. ظهرت **نجوم خافتة** جنب الجبل. رسمناها في الدفتر وقارنّا مكانها باللي شفناه قبل كده.\n")
                }
                appendLine("- وقت الرصد\n- اتجاه العدسة")
            }
        }
        val journal = add("دفتر المرصد.md", DocKind.MARKDOWN, notes, "رحلات")
        val start = notes.indexOf("خريطة صغيرة")
        offsets[journal] = notes.indexOf("## وقت الغروب")
        annotations[journal] = listOf(
            Mark(seq++, MarkKind.HIGHLIGHT, TextSpan(start, start + "خريطة صغيرة".length), "خريطة صغيرة", color = 1),
            Mark(seq++, MarkKind.NOTE, null, "راجع زاوية العدسة", note = "حدّد مكان الفقرة بعد تغييرها."),
        )
        add("خريطة الطريق.txt", DocKind.TEXT, "نتقابل عند البوابة الشرقية قبل الشروق بساعة.")
        add("Sky notes.md", DocKind.MARKDOWN, "# Sky notes\n\nThe crescent appeared just above the ridge.", "مراجعي")
        entries = entries.map { if (it.name == "دفتر المرصد.md") it.copy(progress = .34f, pinned = true, tags = listOf("فلك")) else it }
        sync()
    }

    private fun add(name: String, kind: DocKind, text: String = "", parent: String = state.folder.key,
                    color: Int = 0, icon: Int = 0): String {
        val key = listOf(parent, name).filter(String::isNotEmpty).joinToString("/")
        if (entries.any { it.key == key }) return key
        val title = name.substringBeforeLast('.')
        entries += LibraryItem(key, name, title, kind, 1790000000000L + seq++, text.length.toLong(),
            MarkdownDoc.preview(text, kind, title), folder = parent, color = color, icon = icon)
        texts[key] = text
        return key
    }

    private fun sync(path: String = state.folder.key) {
        val visible = entries.filter { it.key !in hidden }
        val local = entries.filter { it.folder == path }
        val sorted = local.filter { e ->
            (e.key in hidden) == state.folder.showingHidden && (state.tag == null || state.tag in e.tags) &&
                when (state.filter) {
                    LibraryFilter.ALL -> true
                    LibraryFilter.PINNED -> e.pinned
                    LibraryFilter.FAVOURITES -> e.favourite
                    LibraryFilter.UNFINISHED -> e.progress != null && e.progress < 1f
                }
        }.sortedWith(compareByDescending<LibraryItem> { it.pinned }.thenBy {
            when (state.sort) {
                LibrarySort.SIZE -> -it.size
                LibrarySort.NEWEST -> -it.modified
                LibrarySort.OLDEST -> it.modified
                LibrarySort.NAME -> 0L
            }
        }.thenBy { it.name })
        val trail = generateSequence(path) { if (it.isEmpty()) null else it.substringBeforeLast('/', "") }
            .map { FolderChoice(it, it.substringAfterLast('/')) }.toList().asReversed()
        val (dirs, files) = sorted.partition { it.kind == DocKind.FOLDER }
        val recent = visible.filter { it.kind.editable }.sortedByDescending { it.modified }
        state = state.copy(folder = FolderState(path, trail, false,
            folders = dirs.map { d -> d.copy(count = entries.count { it.folder == d.key && it.kind.editable }) },
            files = files, hidden = local.count { it.key in hidden }, showingHidden = state.folder.showingHidden),
            tags = visible.flatMap { it.tags }.distinct(), recent = recent.take(3),
            reading = recent.filter { it.progress != null && it.progress < 1f })
        if (state.search.active) search(state.search.query)
    }

    private fun update(key: String, change: (LibraryItem) -> LibraryItem) {
        entries = entries.map { if (it.key == key) change(it) else it }
        sync()
    }

    override fun choosePlace(suggested: Boolean) { state = state.copy(stage = LibraryStage.READY, place = place); sync("") }
    override fun leavePlace() { state = LibraryUiState(stage = LibraryStage.SETUP) }
    override fun refresh() = sync()
    override fun openFolder(key: String) {
        state = state.copy(search = SearchState(), folder = FolderState())
        sync(key)
    }
    override fun back(): Boolean {
        when {
            state.removal != null -> cancelRemove()
            state.import != null -> closeImport()
            state.editor != null -> closeEditor()
            state.reader?.placing != null -> placeMark(null)
            state.reader?.find != null -> find(null)
            state.reader?.focus == true -> setFocus(false)
            state.reader != null -> closeReader()
            state.search.active -> search("")
            state.folder.showingHidden -> showHidden(false)
            state.folder.key.isNotEmpty() -> openFolder(state.folder.key.substringBeforeLast('/', ""))
            else -> return false
        }
        return true
    }
    override fun setLayout(layout: LibraryLayout) { state = state.copy(layout = layout) }
    override fun setSort(sort: LibrarySort) { state = state.copy(sort = sort); sync() }
    override fun setFilter(filter: LibraryFilter) { state = state.copy(filter = filter); sync() }
    override fun setTag(tag: String?) { state = state.copy(tag = tag); sync() }
    override fun search(query: String) {
        val hits = entries.filter { it.key !in hidden && query.isNotBlank() }.mapNotNull { e ->
            val t = texts[e.key].orEmpty()
            val at = t.indexOf(query, ignoreCase = true)
            if (at < 0 && !e.name.contains(query, true)) null else {
                val start = (at - 24).coerceAtLeast(0)
                SearchHit(e, t.drop(start).take(120), if (at < 0) emptyList() else
                    listOf(TextSpan(at - start, at - start + query.length)), at.takeIf { it >= 0 })
            }
        }
        state = state.copy(search = SearchState(query, results = hits))
    }
    override fun loadFolders() {
        state = state.copy(folders = listOf(FolderChoice("", "مكتبتي")) + entries.filter { it.kind == DocKind.FOLDER }
            .sortedBy { it.key }.map { FolderChoice(it.key, it.name, it.key.count { ch -> ch == '/' } + 1) })
    }
    override fun newFolder(name: String) { add(name, DocKind.FOLDER); sync() }
    override fun newFile(name: String, kind: DocKind) {
        val ext = if (kind == DocKind.MARKDOWN) ".md" else ".txt"
        val key = add(if (DocKind.of(name) == kind) name else name + ext, kind)
        sync(); open(key); edit()
    }
    override fun rename(key: String, name: String) = relocate(key, key.substringBeforeLast('/', ""), name)
    override fun move(keys: List<String>, folder: String) {
        keys.forEach { relocate(it, folder, it.substringAfterLast('/')) }
    }
    private fun relocate(key: String, folder: String, name: String) {
        val next = if (folder.isBlank()) name else "$folder/$name"
        if (entries.any { it.key == next }) return
        entries = entries.map { e ->
            if (e.key != key && !e.key.startsWith("$key/")) e else {
                val dest = next + e.key.removePrefix(key)
                texts.remove(e.key)?.let { texts[dest] = it }
                annotations.remove(e.key)?.let { annotations[dest] = it }
                offsets.remove(e.key)?.let { offsets[dest] = it }
                if (hidden.remove(e.key)) hidden.add(dest)
                val label = dest.substringAfterLast('/')
                e.copy(key = dest, name = label, title = label.substringBeforeLast('.'), folder = dest.substringBeforeLast('/', ""))
            }
        }
        sync()
    }
    override fun setPinned(key: String, on: Boolean) = update(key) { it.copy(pinned = on) }
    override fun setFavourite(key: String, on: Boolean) {
        update(key) { it.copy(favourite = on) }
        state.reader?.takeIf { it.key == key }?.let { state = state.copy(reader = it.copy(favourite = on)) }
    }
    override fun setTags(key: String, tags: List<String>) = update(key) { it.copy(tags = tags) }
    override fun setLook(key: String, color: Int?, icon: Int?) = update(key) { it.copy(color = color, icon = icon) }
    override fun hide(key: String, on: Boolean) { if (on) hidden.add(key) else hidden.remove(key); sync() }
    override fun showHidden(on: Boolean) { state = state.copy(folder = state.folder.copy(showingHidden = on)); sync() }
    override fun askRemove(keys: List<String>) {
        val affected = entries.filter { e -> keys.any { e.key == it || e.key.startsWith("$it/") } }
        val dirs = affected.count { it.kind == DocKind.FOLDER }
        state = state.copy(removal = RemovalPlan(affected.map { it.key }, keys.joinToString(), affected.size - dirs, dirs,
            affected.sumOf { annotations[it.key].orEmpty().size }))
    }
    override fun confirmRemove() {
        val keys = state.removal?.keys ?: return
        entries = entries.filterNot { it.key in keys }
        keys.forEach { texts.remove(it); offsets.remove(it); annotations.remove(it); hidden.remove(it) }
        cancelRemove(); sync()
    }
    override fun cancelRemove() { state = state.copy(removal = null) }

    override fun open(key: String, offset: Int?) {
        val item = entries.firstOrNull { it.key == key } ?: return
        val blocks = MarkdownDoc.blocks(texts[key].orEmpty(), item.kind)
        val marks = annotations[key].orEmpty()
        state = state.copy(reader = ReaderState(key, item.title, item.kind, item.folder, loading = false,
            sections = MarkdownDoc.sections(blocks), outline = MarkdownDoc.outline(blocks), words = MarkdownDoc.words(blocks),
            start = offset ?: offsets[key] ?: 0, marks = marks.filter { it.at != null }, loose = marks.filter { it.at == null },
            style = style, editable = place.writable && item.kind.editable, favourite = item.favourite))
    }
    override fun closeReader() { state = state.copy(reader = null); sync() }
    override fun reloadReader() { state.reader?.let { open(it.key) } }
    override fun readAt(offset: Int, progress: Float) {
        val id = state.reader?.key ?: return
        offsets[id] = offset
        entries = entries.map { if (it.key == id) it.copy(progress = progress) else it }
    }
    override fun setReaderStyle(style: ReaderStyle) { this.style = style; state = state.copy(reader = state.reader?.copy(style = style)) }
    override fun setFocus(on: Boolean) { state = state.copy(reader = state.reader?.copy(focus = on)) }
    override fun find(query: String?) {
        val r = state.reader ?: return
        val matches = if (query.isNullOrBlank()) emptyList() else Regex(Regex.escape(query), RegexOption.IGNORE_CASE)
            .findAll(texts[r.key].orEmpty()).map { TextSpan(it.range.first, it.range.last + 1) }.toList()
        state = state.copy(reader = r.copy(find = query?.let { FindState(it, matches, if (matches.isEmpty()) -1 else 0) }))
    }
    override fun findStep(forward: Boolean) {
        val f = state.reader?.find ?: return
        if (f.hits.isNotEmpty()) state = state.copy(reader = state.reader?.copy(find =
            f.copy(current = (f.current + if (forward) 1 else -1).mod(f.hits.size))))
    }
    private fun marks(change: (List<Mark>) -> List<Mark>) {
        val r = state.reader ?: return
        val all = change(r.marks + r.loose)
        annotations[r.key] = all
        state = state.copy(reader = r.copy(marks = all.filter { it.at != null }, loose = all.filter { it.at == null }, placing = null))
    }
    override fun addMark(kind: MarkKind, at: TextSpan, note: String, color: Int) {
        val r = state.reader ?: return
        val quote = texts[r.key].orEmpty().drop(at.start).take(at.length)
        marks { a -> a.filterNot { it.id == r.placing?.id } + Mark(r.placing?.id ?: seq++, kind, at, quote, note, color) }
    }
    override fun changeMark(id: Long, note: String, color: Int) = marks { a -> a.map { if (it.id == id) it.copy(note = note, color = color) else it } }
    override fun removeMark(id: Long) = marks { a -> a.filterNot { it.id == id } }
    override fun placeMark(id: Long?) { state = state.copy(reader = state.reader?.let { r -> r.copy(placing = r.loose.find { it.id == id }) }) }
    override fun edit() {
        val r = state.reader ?: return
        controller.load(texts[r.key].orEmpty())
        state = state.copy(editor = EditorState(r.key, r.title, r.kind, loading = false))
    }
    override fun save(mode: SaveMode) {
        val e = state.editor ?: return
        val key = e.key ?: return
        val target = if (mode == SaveMode.COPY) add("نسخة $seq-" + key.substringAfterLast('/'), e.kind, parent = key.substringBeforeLast('/', "")) else key
        texts[target] = controller.text
        update(target) { it.copy(preview = MarkdownDoc.preview(texts[target].orEmpty(), e.kind, e.title)) }
        closeEditor(); open(target)
    }
    override fun dropDraft() = closeEditor()
    override fun closeEditor() { state = state.copy(editor = null) }
    override fun openOutside(key: String) = Unit
    override fun exportReading() = Unit
    override fun importReading() = Unit
    override fun pickFiles() {
        state = state.copy(import = ImportState(target = state.folder.trail.lastOrNull() ?: FolderChoice("", "مكتبتي"), items = listOf(
            ImportItem(1, "الطريق.md", DocKind.MARKDOWN, 802, ImportStatus.READY),
            ImportItem(2, "رصد.txt", DocKind.TEXT, 543, ImportStatus.DUPLICATE, ImportChoice.SKIP),
            ImportItem(3, "خريطة الطريق.txt", DocKind.TEXT, 124, ImportStatus.NAME_TAKEN),
            ImportItem(4, "السماء.txt", DocKind.TEXT, 212, ImportStatus.READY),
        )))
    }
    override fun setImportTarget(folder: String) {
        state = state.copy(import = state.import?.copy(target = FolderChoice(folder, folder.substringAfterLast('/'))))
    }
    override fun setImportChoice(id: Long, choice: ImportChoice, newName: String?) {
        state = state.copy(import = state.import?.let { batch ->
            batch.copy(items = batch.items.map { if (it.id == id) it.copy(choice = choice, newName = newName ?: it.newName) else it })
        })
    }
    override fun startImport() = importSamples(false)
    override fun retryImport() = importSamples(true)
    private fun importSamples(retry: Boolean) {
        val b = state.import ?: return
        val results = b.items.map { f ->
            when {
                retry && f.status != ImportStatus.FAILED -> f
                f.choice == ImportChoice.SKIP -> f.copy(status = ImportStatus.SKIPPED)
                f.id == 4L && !retry -> f.copy(status = ImportStatus.FAILED, problem = LibraryProblem.NO_SPACE)
                else -> {
                    val name = if (f.choice == ImportChoice.RENAME) f.newName else f.name
                    val key = add(name, f.kind, "ملحوظة تجريبية عن الرحلة.", b.target.key)
                    f.copy(key = key, status = ImportStatus.DONE, problem = null)
                }
            }
        }
        state = state.copy(import = b.copy(items = results, finished = true))
        sync()
    }
    override fun closeImport() { state = state.copy(import = null) }
}
