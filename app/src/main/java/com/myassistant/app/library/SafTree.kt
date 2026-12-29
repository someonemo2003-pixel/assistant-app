package com.myassistant.app.library

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * The chosen folder, through Android's own file access: [root] is what the folder picker gave, and Android itself refuses
 * anything outside it. A folder is read with one question to Android and not one per file.
 */
class SafTree(context: Context, private val root: Uri) : LibraryTree {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    /** Android's own name for each key seen so far. */
    private val ids = ConcurrentHashMap<String, String>().apply { put("", DocumentsContract.getTreeDocumentId(root)) }

    override fun list(folder: String): List<LibraryTree.Entry> = guard {
        val id = id(folder)
        val out = ArrayList<LibraryTree.Entry>()
        val seen = HashSet<String>()
        val cursor = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(root, id), COLUMNS, null, null, null) ?: fail(LibraryProblem.NO_ACCESS)
        cursor.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                // A name with "/" can't be a key, and two files can have the same name in some providers: the first one counts.
                if (name.startsWith('.') || '/' in name || !seen.add(name)) continue
                val key = LibraryTree.child(folder, name)
                ids[key] = c.getString(0)
                out += entry(key, name, c)
            }
        }
        out
    }

    /** By Android's own names, so that nothing is left out for having a name that can't be a key. */
    override fun count(key: String): LibraryTree.Contents = guard {
        val e = find(key) ?: fail(LibraryProblem.NOT_FOUND)
        if (!e.folder) return@guard LibraryTree.Contents(1, 0)
        var files = 0
        val seen = hashSetOf(id(key))
        val queue = ArrayDeque(seen)
        while (queue.isNotEmpty()) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(root, queue.removeFirst())
            (resolver.query(children, COLUMNS, null, null, null) ?: fail(LibraryProblem.NO_ACCESS)).use { c ->
                while (c.moveToNext()) if (c.getString(2) != Document.MIME_TYPE_DIR) files++ else c.getString(0).let { if (seen.add(it)) queue += it }
            }
        }
        LibraryTree.Contents(files, seen.size)
    }

    override fun find(key: String): LibraryTree.Entry? = guard {
        if (key.isEmpty()) return@guard entryOf("", id(""))
        ids[key]?.let { id -> runCatching { entryOf(key, id) }.getOrNull()?.takeIf { it.name == LibraryTree.name(key) }?.let { return@guard it } }
        ids.remove(key)
        try { list(LibraryTree.parent(key)).firstOrNull { it.key == key } } catch (e: LibraryException) { if (e.problem == LibraryProblem.NOT_FOUND) null else throw e }
    }

    override fun read(key: String, max: Int): ByteArray = guard {
        open(key).use { s -> take(s, max + 1).also { if (it.size > max) fail(LibraryProblem.TOO_BIG) } }
    }

    override fun head(key: String, max: Int): ByteArray = guard { open(key).use { take(it, max) } }

    override fun print(key: String): String = guard { open(key).use { TextCodec.print(it) } }

    override fun newFolder(folder: String, name: String): LibraryTree.Entry = guard {
        free(folder, name)
        val doc = DocumentsContract.createDocument(resolver, uri(id(folder)), Document.MIME_TYPE_DIR, name) ?: fail(LibraryProblem.READ_ONLY)
        // Only what was made just now is taken back, and it is still empty.
        try { made(folder, name, doc) } catch (e: LibraryException) { runCatching { DocumentsContract.deleteDocument(resolver, doc) }; throw e }
    }

    override fun newFile(folder: String, name: String, from: InputStream): LibraryTree.Entry = guard {
        free(folder, name)
        // Said to be of no known type, so Android keeps the name as it is instead of adding ".txt" to "x.md".
        val doc = DocumentsContract.createDocument(resolver, uri(id(folder)), "application/octet-stream", name) ?: fail(LibraryProblem.READ_ONLY)
        try {
            val pfd = resolver.openFileDescriptor(doc, "w") ?: fail(LibraryProblem.READ_ONLY)
            ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out -> from.copyTo(out, 64 * 1024); out.flush(); sync(pfd) }
            made(folder, name, doc)
        } catch (e: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, doc) }
            throw e
        }
    }

    override fun overwrite(key: String, bytes: ByteArray): Unit = guard {
        val pfd = try { resolver.openFileDescriptor(uri(id(key)), "rw") } catch (e: Exception) {
            if (e is SecurityException) throw e
            null
        } ?: fail(LibraryProblem.UNSUPPORTED)
        pfd.use {
            // Something that isn't a real file (a stream to a cloud) can't be cut at the end.
            if (!OsConstants.S_ISREG(Os.fstat(it.fileDescriptor).st_mode)) fail(LibraryProblem.UNSUPPORTED)
            FileOutputStream(it.fileDescriptor).let { out ->
                out.channel.position(0)
                out.write(bytes)
                out.flush()
            }
            Os.ftruncate(it.fileDescriptor, bytes.size.toLong())
            sync(it)
        }
    }

    override fun rename(key: String, name: String): LibraryTree.Entry = guard {
        val folder = LibraryTree.parent(key)
        val old = id(key)
        // "a.md" to "A.md" is the same file to Files, so it isn't in its own way.
        if (!name.equals(LibraryTree.name(key), ignoreCase = true)) free(folder, name)
        // Null means the file kept its own name in Android, which is fine.
        val doc = DocumentsContract.renameDocument(resolver, uri(old), name) ?: uri(old)
        forget(key)
        val e = entryOf(LibraryTree.child(folder, name), DocumentsContract.getDocumentId(doc))
        if (e.name == name) e.also { ids[it.key] = DocumentsContract.getDocumentId(doc) }
        else {
            // Another file took the name meanwhile and Android chose one of its own.
            val back = DocumentsContract.renameDocument(resolver, doc, LibraryTree.name(key))
            back?.let { ids[key] = DocumentsContract.getDocumentId(it) }
            fail(LibraryProblem.NAME_TAKEN)
        }
    }

    override fun move(key: String, folder: String): LibraryTree.Entry = guard {
        val name = LibraryTree.name(key)
        val from = LibraryTree.parent(key)
        if (from == folder) return@guard find(key) ?: fail(LibraryProblem.NOT_FOUND)
        if (LibraryTree.inside(folder, key)) fail(LibraryProblem.BAD_NAME) // into itself
        free(folder, name)
        val id = id(key)
        if (flags(id) and Document.FLAG_SUPPORTS_MOVE != 0) {
            val doc = DocumentsContract.moveDocument(resolver, uri(id), uri(id(from)), uri(id(folder))) ?: fail(LibraryProblem.FAILED)
            forget(key)
            return@guard made(folder, name, doc)
        }
        // This place can't move: copy, make sure the copy is whole, and only then remove the first one. Files only.
        val e = find(key) ?: fail(LibraryProblem.NOT_FOUND)
        if (e.folder) fail(LibraryProblem.UNSUPPORTED)
        val copy = open(key).use { newFile(folder, name, it) }
        if (print(key) != print(copy.key)) { runCatching { delete(copy.key) }; fail(LibraryProblem.FAILED) }
        delete(key)
        copy
    }

    override fun delete(key: String): Unit = guard {
        if (key.isEmpty()) fail(LibraryProblem.READ_ONLY) // never the library itself
        if (!DocumentsContract.deleteDocument(resolver, uri(id(key)))) fail(LibraryProblem.READ_ONLY)
        forget(key)
    }

    /** For the picker's own apps: opens the file in another app. */
    fun uriOf(key: String): Uri = guard { uri(id(key)) }

    /** Tells when something in [folder] changes, as far as this place says so. */
    fun childrenUri(folder: String): Uri = guard { DocumentsContract.buildChildDocumentsUriUsingTree(root, id(folder)) }

    // ---------- inside ----------

    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(root, id)

    /** Walks down from the folder itself, so a key never becomes a path Android would open on trust. */
    private fun id(key: String): String {
        ids[key]?.let { return it }
        list(LibraryTree.parent(key))
        return ids[key] ?: fail(LibraryProblem.NOT_FOUND)
    }

    private fun entry(key: String, name: String, c: android.database.Cursor): LibraryTree.Entry {
        val folder = c.getString(2) == Document.MIME_TYPE_DIR
        val flags = c.getInt(5)
        return LibraryTree.Entry(
            key, name, folder, if (c.isNull(3)) 0 else c.getLong(3), if (c.isNull(4)) 0 else c.getLong(4),
            flags and (if (folder) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE) != 0, flags and Document.FLAG_SUPPORTS_DELETE != 0,
        )
    }

    private fun entryOf(key: String, id: String): LibraryTree.Entry =
        resolver.query(uri(id), COLUMNS, null, null, null)?.use { c -> if (c.moveToFirst()) entry(key, c.getString(1).orEmpty(), c) else null } ?: fail(LibraryProblem.NOT_FOUND)

    private fun flags(id: String) = resolver.query(uri(id), COLUMNS, null, null, null)?.use { c -> if (c.moveToFirst()) c.getInt(5) else 0 } ?: 0

    private fun free(folder: String, name: String) {
        if (list(folder).any { it.name.equals(name, ignoreCase = true) }) fail(LibraryProblem.NAME_TAKEN)
    }

    /** What was made, if it got the name asked for: Android quietly makes "x (1).md" when "x.md" appeared meanwhile. */
    private fun made(folder: String, name: String, doc: Uri): LibraryTree.Entry {
        val id = DocumentsContract.getDocumentId(doc)
        val e = entryOf(LibraryTree.child(folder, name), id)
        if (e.name != name) fail(LibraryProblem.NAME_TAKEN)
        ids[e.key] = id
        return e
    }

    private fun open(key: String): InputStream = resolver.openInputStream(uri(id(key))) ?: fail(LibraryProblem.NOT_FOUND)

    private fun forget(key: String) { ids.keys.filter { it.isNotEmpty() && LibraryTree.inside(it, key) }.forEach { ids.remove(it) } }

    private fun sync(pfd: ParcelFileDescriptor) { try { pfd.fileDescriptor.sync() } catch (_: java.io.SyncFailedException) { } }

    private fun take(s: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(max, 64 * 1024))
        val buf = ByteArray(32 * 1024)
        while (out.size() < max) { val n = s.read(buf, 0, minOf(buf.size, max - out.size())); if (n < 0) break; out.write(buf, 0, n) }
        return out.toByteArray()
    }

    private fun fail(p: LibraryProblem): Nothing = throw LibraryException(p)

    /** Android's errors stop here: they carry file names and paths. */
    private inline fun <T> guard(block: () -> T): T = try { block() } catch (e: LibraryException) { throw e
    } catch (e: SecurityException) { throw LibraryException(LibraryProblem.NO_ACCESS)
    } catch (e: java.io.FileNotFoundException) { throw LibraryException(if (allowed()) LibraryProblem.NOT_FOUND else LibraryProblem.NO_ACCESS)
    } catch (e: ErrnoException) { throw LibraryException(if (e.errno == OsConstants.ENOSPC || e.errno == OsConstants.EDQUOT) LibraryProblem.NO_SPACE else LibraryProblem.FAILED)
    } catch (e: java.io.IOException) { throw LibraryException(if (full(e)) LibraryProblem.NO_SPACE else LibraryProblem.FAILED)
    } catch (e: IllegalArgumentException) { throw LibraryException(LibraryProblem.NOT_FOUND) // how Android says a document is gone
    } catch (e: UnsupportedOperationException) { throw LibraryException(LibraryProblem.UNSUPPORTED)
    } catch (e: IllegalStateException) { throw LibraryException(LibraryProblem.FAILED) }

    private fun full(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(6).any { (it as? ErrnoException)?.errno == OsConstants.ENOSPC }

    private fun allowed() = resolver.persistedUriPermissions.any { it.uri == root && it.isReadPermission }

    private companion object {
        val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
        )
    }
}
