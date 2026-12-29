package com.myassistant.app.library

import java.io.InputStream

/**
 * The files in the folder the user chose, and nothing outside it. A key is a path inside the folder ("شغل/خطة.md"); ""
 * is the folder itself. Every call blocks (use from IO) and fails only with [LibraryException].
 */
interface LibraryTree {
    data class Entry(
        val key: String, val name: String, val folder: Boolean, val size: Long, val modified: Long,
        val canWrite: Boolean = true, val canDelete: Boolean = true,
    )

    /** What [delete] would take. */
    data class Contents(val files: Int, val folders: Int)

    /** Without hidden things (a name that starts with a dot). */
    fun list(folder: String): List<Entry>
    /** All that is in [key], itself and hidden things too. */
    fun count(key: String): Contents
    /** Null when it isn't there. */
    fun find(key: String): Entry?
    /** The whole file; TOO_BIG past [max] bytes. */
    fun read(key: String, max: Int): ByteArray
    /** Up to [max] bytes from its start. */
    fun head(key: String, max: Int): ByteArray
    /** [TextCodec.print] of a file of any size, a piece at a time. */
    fun print(key: String): String
    fun newFolder(folder: String, name: String): Entry
    /** A new file; never writes over one that is there (NAME_TAKEN). A copy that didn't finish is removed. */
    fun newFile(folder: String, name: String, from: InputStream): Entry
    /**
     * Writes over the file from its start and cuts what is left at the end; the file is never emptied first.
     * UNSUPPORTED when this place can't do that. Only [SafeWriter] calls it: it keeps a copy to go back to.
     */
    fun overwrite(key: String, bytes: ByteArray)
    fun rename(key: String, name: String): Entry
    fun move(key: String, folder: String): Entry
    fun delete(key: String)

    companion object {
        fun parent(key: String) = key.substringBeforeLast('/', "")
        fun name(key: String) = key.substringAfterLast('/')
        fun child(folder: String, name: String) = if (folder.isEmpty()) name else "$folder/$name"
        /** [key] is [folder] itself or somewhere under it. */
        fun inside(key: String, folder: String) = folder.isEmpty() || key == folder || key.startsWith("$folder/")
    }
}
