package com.myassistant.app.ui.library

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.myassistant.app.core.SharedFiles
import com.myassistant.app.library.LibraryException
import com.myassistant.app.library.LibraryImport
import com.myassistant.app.library.LibraryIndex
import com.myassistant.app.library.LibraryPrivacy
import com.myassistant.app.library.LibraryProblem
import com.myassistant.app.library.LibraryStore
import com.myassistant.app.library.LibraryTree
import com.myassistant.app.library.SafTree
import com.myassistant.app.library.SafeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The folder chosen in Android's own picker. Nova keeps only Android's permission for it, and gives it back on leaving. */
class SafPlaces(private val ctx: Context, private val store: LibraryStore) : LibraryPlaces {
    private val resolver = ctx.contentResolver
    @Volatile var tree: SafTree? = null
        private set

    override fun open(): OpenPlace? {
        val root = store.setting(ROOT)?.let(Uri::parse) ?: return null
        val grant = resolver.persistedUriPermissions.firstOrNull { it.uri == root && it.isReadPermission } ?: throw LibraryException(LibraryProblem.NO_ACCESS)
        val id = DocumentsContract.getTreeDocumentId(root)
        LibraryPrivacy.set(ctx, id)
        val t = SafTree(ctx, root)
        val e = t.find("") ?: throw LibraryException(LibraryProblem.NO_ACCESS)
        tree = t
        return OpenPlace(LibraryPlace(e.name, id.substringAfter(':').ifEmpty { e.name }, grant.isWritePermission && e.canWrite), t, root.toString())
    }

    fun choose(uri: Uri) {
        val before = store.setting(ROOT)
        try { resolver.takePersistableUriPermission(uri, READ or WRITE) } catch (_: SecurityException) { resolver.takePersistableUriPermission(uri, READ) }
        LibraryPrivacy.set(ctx, DocumentsContract.getTreeDocumentId(uri))
        store.set(ROOT, uri.toString())
        if (before != null && before != uri.toString()) release(Uri.parse(before))
    }

    override fun leave() {
        store.setting(ROOT)?.let { release(Uri.parse(it)) }
        store.set(ROOT, null)
        LibraryPrivacy.set(ctx, null)
        tree = null
    }

    private fun release(uri: Uri) {
        for (flag in intArrayOf(WRITE, READ)) runCatching { resolver.releasePersistableUriPermission(uri, flag) }
    }

    /** Where the picker opens. The suggested folder is made first when Nova may; if not, the user makes it in the picker. */
    fun start(suggested: Boolean): Uri? {
        if (!suggested) return null
        val made = Environment.isExternalStorageManager() &&
            runCatching { File(Environment.getExternalStorageDirectory(), SUGGESTED).let { it.isDirectory || it.mkdirs() } }.getOrDefault(false)
        return DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:" + if (made) SUGGESTED else "Documents")
    }

    private companion object {
        const val ROOT = "root"
        const val SUGGESTED = "Documents/Nova/Library"
        const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION
        const val WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}

/** Keeps the library through a rotation. Made the first time the library is opened, so it costs nothing before that. */
class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val store = LibraryStore(app)
    val places = SafPlaces(app, store)
    val model = LibraryModel(
        places, store, LibraryIndex(app), SafeWriter(File(app.filesDir, "library")), LibraryImport(File(app.filesDir, "library_inbox")), viewModelScope, Dispatchers.IO,
    )

    fun choose(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { places.choose(uri) }.isSuccess }
            if (ok) model.placeChosen() else Toast.makeText(getApplication(), problemText(LibraryProblem.NO_ACCESS), Toast.LENGTH_LONG).show()
        }
    }

    /** Files from the picker or another app. Nova's own private files are refused, as in the chat. */
    fun add(uris: List<Uri>, text: String? = null) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val sources = withContext(Dispatchers.IO) {
                uris.filterNot { SharedFiles.isNovasOwn(it.scheme, it.authority, it.path, app.packageName) }
                    .map { u -> LibraryImport.Source(nameOf(app, u)) { app.contentResolver.openInputStream(u) } }
            } + listOfNotNull(text?.takeIf { it.isNotBlank() }?.let { t -> LibraryImport.Source(t.trim().lineSequence().first().take(40).trim() + ".txt") { t.byteInputStream() } })
            if (sources.isEmpty()) Toast.makeText(app, "موصلنيش ملف من المشاركة", Toast.LENGTH_LONG).show() else model.receive(sources)
        }
    }

    private fun nameOf(ctx: Context, u: Uri): String? = runCatching {
        ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: u.lastPathSegment

    fun openOutside(ctx: Context, key: String) {
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) { runCatching { places.tree?.uriOf(key) }.getOrNull() }
            val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(LibraryTree.name(key).substringAfterLast('.', "").lowercase()) ?: "*/*"
            val problem = if (uri == null) LibraryProblem.NOT_FOUND else try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); null
            } catch (_: ActivityNotFoundException) { LibraryProblem.UNSUPPORTED } catch (_: SecurityException) { LibraryProblem.NO_ACCESS }
            problem?.let { Toast.makeText(ctx, if (it == LibraryProblem.UNSUPPORTED) "مفيش تطبيق على الموبايل بيفتح النوع ده." else problemText(it), Toast.LENGTH_LONG).show() }
        }
    }
}

/** What another app shared to the library, until its page takes it. */
class LibraryShare(val uris: List<Uri>, val text: String?)

/** «مكتبتي»: its page, with Android's pickers and the things only an activity can do. */
@Composable
fun LibraryHost(share: LibraryShare?, onShareTaken: () -> Unit, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val vm: LibraryViewModel = viewModel()
    val model = vm.model
    // At once and not a frame later: a search field that hears its own letters late loses some of them.
    val state by model.state.collectAsState(Dispatchers.Main.immediate)

    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::choose) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) vm.add(it) }
    val out = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> u?.let { model.exportTo { ctx.applicationContext.contentResolver.openOutputStream(it, "wt") } } }
    val back = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { model.importFrom { ctx.applicationContext.contentResolver.openInputStream(it) } } }

    // Before anything of it is drawn: the assistant's screen tools don't read this page.
    DisposableEffect(Unit) { LibraryPrivacy.shown(true); onDispose { LibraryPrivacy.shown(false) } }

    val life = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(life) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_START) model.shown() else if (e == Lifecycle.Event.ON_STOP) model.leaving() }
        life.addObserver(watch) // says ON_START at once when the page is already up
        onDispose { life.removeObserver(watch); model.leaving() }
    }
    LaunchedEffect(share) { if (share != null) { vm.add(share.uris, share.text); onShareTaken() } }
    LaunchedEffect(model) {
        model.events.collect { e ->
            Toast.makeText(ctx, when (e) { is LibraryEvent.Said -> e.text; is LibraryEvent.Failed -> problemText(e.problem) }, Toast.LENGTH_LONG).show()
        }
    }
    LaunchedEffect(model) {
        model.asks.collect { a ->
            // A phone with Files switched off has no picker at all.
            try {
                when (a) {
                    is LibraryAsk.PickPlace -> folder.launch(withContext(Dispatchers.IO) { vm.places.start(a.suggested) })
                    LibraryAsk.PickFiles -> files.launch(arrayOf("*/*"))
                    LibraryAsk.ExportReading -> out.launch("nova-library-reading.json")
                    LibraryAsk.ImportReading -> back.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
                    is LibraryAsk.OpenOutside -> vm.openOutside(ctx, a.key)
                }
            } catch (_: ActivityNotFoundException) { Toast.makeText(ctx, "تطبيق «الملفات» مقفول على الموبايل.", Toast.LENGTH_LONG).show() }
        }
    }
    LibraryScreen(state, model, model.editor, onExit)
}
