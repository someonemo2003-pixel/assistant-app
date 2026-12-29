package com.myassistant.app.ui.library

import androidx.compose.runtime.Immutable
import com.myassistant.app.library.DocKind
import com.myassistant.app.library.DocSection
import com.myassistant.app.library.LibraryProblem
import com.myassistant.app.library.Mark
import com.myassistant.app.library.MarkKind
import com.myassistant.app.library.OutlineEntry
import com.myassistant.app.library.TextSpan

// «مكتبتي»: everything its screens show, and everything they can ask for. Contract v1.
// The screens only draw this state and call LibraryActions. They never touch files, folders or the database.

enum class LibraryStage {
    LOADING,
    /** No folder chosen yet. */
    SETUP,
    READY,
    /** The folder was chosen, but Android no longer lets Nova in (or it was deleted): choose it again. Nothing is lost. */
    LOST,
}

/** The chosen folder. [path] is for showing only ("Documents/Nova/Library"). */
@Immutable data class LibraryPlace(val name: String, val path: String, val writable: Boolean)

/**
 * A file or folder. [key] names it inside the library and stays the same until it is renamed or moved.
 * [preview] arrives after the name does (null = not read yet, "" = nothing to show).
 */
@Immutable data class LibraryItem(
    val key: String,
    val name: String,
    val title: String,
    val kind: DocKind,
    val modified: Long = 0,
    val size: Long = 0,
    val preview: String? = null,
    /** How much of it was read, 0..1; null = never opened. */
    val progress: Float? = null,
    val pinned: Boolean = false,
    val favourite: Boolean = false,
    val tags: List<String> = emptyList(),
    /** Folders: how many files are in it; null = not counted yet. */
    val count: Int? = null,
    /** Folders: the chosen colour and icon, from 0; null = the usual one. */
    val color: Int? = null,
    val icon: Int? = null,
    /** The folder it is in, for search results and recent files ("" = the library itself). */
    val folder: String = "",
)

enum class LibraryLayout { GRID, LIST }
enum class LibrarySort { NAME, NEWEST, OLDEST, SIZE }
enum class LibraryFilter { ALL, PINNED, FAVOURITES, UNFINISHED }

/** The open folder. [trail] goes from the library down to it, for the path on top. */
@Immutable data class FolderState(
    val key: String = "",
    val trail: List<FolderChoice> = emptyList(),
    val loading: Boolean = true,
    val problem: LibraryProblem? = null,
    val folders: List<LibraryItem> = emptyList(),
    val files: List<LibraryItem> = emptyList(),
    /** Items taken off the page without deleting them. */
    val hidden: Int = 0,
    val showingHidden: Boolean = false,
)

@Immutable data class FolderChoice(val key: String, val name: String, val depth: Int = 0)

/** A search result. [snippet] is a piece of the text around the words, and [hits] where they are in it. */
@Immutable data class SearchHit(val item: LibraryItem, val snippet: String, val hits: List<TextSpan>, /** Where to open it. */ val offset: Int?)

@Immutable data class SearchState(
    val query: String = "",
    val running: Boolean = false,
    val results: List<SearchHit> = emptyList(),
    /** Files not read for search yet: results may still grow. */
    val unread: Int = 0,
) { val active get() = query.isNotBlank() }

/** What deleting really does, worked out before asking. */
@Immutable data class RemovalPlan(val keys: List<String>, val name: String, val files: Int, val folders: Int, val marks: Int, val counting: Boolean = false)

// ---------- adding files ----------

enum class ImportChoice { ADD, SKIP, RENAME }
enum class ImportStatus {
    /** Waiting for the user to start. */
    READY,
    /** The same words are already in the library. */ DUPLICATE,
    /** Another file has this name there. */ NAME_TAKEN,
    COPYING, DONE, SKIPPED, FAILED,
}

@Immutable data class ImportItem(
    val id: Long, val name: String, val kind: DocKind, val size: Long, val status: ImportStatus,
    val choice: ImportChoice = ImportChoice.ADD,
    /** The name it will get with RENAME. */
    val newName: String = name,
    val problem: LibraryProblem? = null,
    /** Where it is once done, to open it. */
    val key: String? = null,
)

@Immutable data class ImportState(
    /** Still copying what was shared into Nova, before anything else can happen to it. */
    val receiving: Boolean = false,
    val target: FolderChoice = FolderChoice("", ""),
    val items: List<ImportItem> = emptyList(),
    val running: Boolean = false,
    val finished: Boolean = false,
) {
    val done get() = items.count { it.status == ImportStatus.DONE }
    val failed get() = items.count { it.status == ImportStatus.FAILED }
}

// ---------- reading ----------

enum class ReaderFont { PLEX, SYSTEM_SERIF, SYSTEM }

/** How the user likes to read. The same for every file. */
@Immutable data class ReaderStyle(val font: ReaderFont = ReaderFont.PLEX, /** sp */ val size: Int = 18, val line: Float = 1.7f) {
    companion object {
        val SIZES = 14..32
        val LINES = 1.3f..2.4f
    }
}

@Immutable data class FindState(val query: String = "", val hits: List<TextSpan> = emptyList(), val current: Int = -1)

@Immutable data class ReaderState(
    val key: String,
    val title: String,
    val kind: DocKind,
    val folder: String = "",
    val loading: Boolean = true,
    val problem: LibraryProblem? = null,
    val sections: List<DocSection> = emptyList(),
    /** Empty when the file has no headings: show no contents button then. */
    val outline: List<OutlineEntry> = emptyList(),
    val words: Int = 0,
    /** Where to open: the raw place last read. */
    val start: Int = 0,
    val marks: List<Mark> = emptyList(),
    /** Marks whose words are gone from the file: listed apart, never guessed. */
    val loose: List<Mark> = emptyList(),
    val style: ReaderStyle = ReaderStyle(),
    val focus: Boolean = false,
    val find: FindState? = null,
    val editable: Boolean = false,
    /** Another app changed the file while it was open: offer to read it again. */
    val changedOutside: Boolean = false,
    /** Putting a loose mark back: the next selection is for it. */
    val placing: Mark? = null,
    val favourite: Boolean = false,
)

// ---------- writing ----------

enum class SaveMode {
    /** Into the file itself. */ ORIGINAL,
    /** A new file next to it; the original stays as it is. */ COPY,
}

@Immutable data class EditorState(
    /** Null = a new file that isn't in the folder yet. */
    val key: String?,
    val title: String,
    val kind: DocKind,
    val loading: Boolean = true,
    val dirty: Boolean = false,
    val saving: Boolean = false,
    /** Work left from last time was found and put back; say so once and offer the file as it is. */
    val restored: Boolean = false,
    /** Why it wasn't saved; the draft is safe either way. CHANGED_OUTSIDE and CANT_ENCODE: offer a copy. */
    val problem: LibraryProblem? = null,
    /** The draft was last kept in Nova at this time. */
    val draftAt: Long? = null,
)

// ---------- all of it ----------

@Immutable data class LibraryUiState(
    val stage: LibraryStage = LibraryStage.LOADING,
    val place: LibraryPlace? = null,
    val layout: LibraryLayout = LibraryLayout.GRID,
    val sort: LibrarySort = LibrarySort.NAME,
    val filter: LibraryFilter = LibraryFilter.ALL,
    /** Only files with this tag; null = all. */
    val tag: String? = null,
    val tags: List<String> = emptyList(),
    val folder: FolderState = FolderState(),
    /** Only on the library's first page. */
    val recent: List<LibraryItem> = emptyList(),
    val reading: List<LibraryItem> = emptyList(),
    val search: SearchState = SearchState(),
    /** For «انقل إلى» and the place of new files; filled by [LibraryActions.loadFolders]. */
    val folders: List<FolderChoice>? = null,
    /** Something is being done to these: show it and take no second tap. */
    val pending: Set<String> = emptySet(),
    val removal: RemovalPlan? = null,
    val import: ImportState? = null,
    val reader: ReaderState? = null,
    val editor: EditorState? = null,
)

/** A short line to show once. */
sealed interface LibraryEvent {
    data class Said(val text: String) : LibraryEvent
    data class Failed(val problem: LibraryProblem) : LibraryEvent
}

interface LibraryActions {
    // the folder
    /** Opens Android's folder picker; [suggested] = in Documents/Nova/Library, made if it isn't there. */
    fun choosePlace(suggested: Boolean)
    /** Forgets the folder. No file is touched. */
    fun leavePlace()
    fun refresh()

    // moving around
    fun openFolder(key: String)
    /** One step back inside the library; false = nothing left to go back from. */
    fun back(): Boolean
    fun setLayout(layout: LibraryLayout)
    fun setSort(sort: LibrarySort)
    fun setFilter(filter: LibraryFilter)
    fun setTag(tag: String?)
    fun search(query: String)
    fun loadFolders()

    // files and folders
    fun open(key: String, offset: Int? = null)
    fun openOutside(key: String)
    fun newFolder(name: String)
    fun newFile(name: String, kind: DocKind)
    fun rename(key: String, name: String)
    fun move(keys: List<String>, folder: String)
    fun setPinned(key: String, on: Boolean)
    fun setFavourite(key: String, on: Boolean)
    fun setTags(key: String, tags: List<String>)
    fun setLook(key: String, color: Int?, icon: Int?)
    /** Takes it off the page; the file stays. */
    fun hide(key: String, on: Boolean)
    fun showHidden(on: Boolean)
    /** Fills [LibraryUiState.removal]; only [confirmRemove] deletes. */
    fun askRemove(keys: List<String>)
    fun confirmRemove()
    fun cancelRemove()

    // adding files
    fun pickFiles()
    fun setImportTarget(folder: String)
    fun setImportChoice(id: Long, choice: ImportChoice, newName: String? = null)
    fun startImport()
    /** Only the ones that failed. */
    fun retryImport()
    fun closeImport()

    // reading
    fun closeReader()
    fun reloadReader()
    fun setReaderStyle(style: ReaderStyle)
    fun setFocus(on: Boolean)
    /** The raw place at the top of the screen; called while scrolling, cheap. */
    fun readAt(offset: Int, progress: Float)
    /** Null closes it. */
    fun find(query: String?)
    fun findStep(forward: Boolean)
    fun addMark(kind: MarkKind, at: TextSpan, note: String = "", color: Int = 0)
    fun changeMark(id: Long, note: String, color: Int)
    fun removeMark(id: Long)
    /** Choose a new place for a loose mark; null stops. */
    fun placeMark(id: Long?)

    // writing
    fun edit()
    fun save(mode: SaveMode)
    /** Drops what was typed and goes back to the file as it is. */
    fun dropDraft()
    /** The draft stays and comes back next time. */
    fun closeEditor()

    // reading data (progress, marks, tags) to a file and back
    fun exportReading()
    fun importReading()
}

/** What to tell the user. Says what happened and what to do, never a file's name. */
fun problemText(p: LibraryProblem): String = when (p) {
    LibraryProblem.NO_ACCESS -> "نوفا مش قادر يدخل الفولدر. اختاره تاني وكل حاجة هترجع زي ما هي."
    LibraryProblem.NOT_FOUND -> "الملف مش في مكانه. ممكن يكون اتنقل أو اتمسح من بره نوفا."
    LibraryProblem.READ_ONLY -> "المكان ده للقراءة بس."
    LibraryProblem.NO_SPACE -> "مفيش مساحة كفاية على الموبايل."
    LibraryProblem.TOO_BIG -> "الملف أكبر من اللي نوفا يقدر يفتحه."
    LibraryProblem.BROKEN -> "الملف تالف أو نوعه مش زي اسمه."
    LibraryProblem.PROTECTED -> "الملف مقفول بباسورد."
    LibraryProblem.NAME_TAKEN -> "فيه حاجة بنفس الاسم هنا. اختار اسم تاني."
    LibraryProblem.BAD_NAME -> "الاسم ده مينفعش. جرّب اسم أقصر ومن غير / أو :"
    LibraryProblem.CHANGED_OUTSIDE -> "الملف اتغيّر من بره نوفا. اللي كتبته محفوظ كمسودة."
    LibraryProblem.CANT_ENCODE -> "الملف القديم ده مش بيقبل بعض الحروف الجديدة. احفظ نسخة جديدة."
    LibraryProblem.UNSUPPORTED -> "النوع ده بيتفتح في تطبيق تاني."
    LibraryProblem.FAILED -> "محصلش. جرّب تاني."
}
