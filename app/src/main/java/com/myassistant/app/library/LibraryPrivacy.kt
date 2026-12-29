package com.myassistant.app.library

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.edit
import java.io.File

/**
 * Where the library is, for the assistant's file tools to stay out of it. Nova may read every file on the phone, so
 * without this a question in the chat could bring the library's texts to a brain on the internet.
 */
object LibraryPrivacy {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("library_place", Context.MODE_PRIVATE)

    /** [documentId] is Android's name for the chosen folder; null = no library any more. */
    fun set(ctx: Context, documentId: String?) {
        // Each user of the phone has a storage of their own: /storage/emulated/0, /storage/emulated/10…
        val primary = Environment.getExternalStorageDirectory().canonicalPath
        prefs(ctx).edit { putString("path", documentId?.let { media(ctx, it) ?: path(it, primary) }) }
    }

    /** A folder picked under "Downloads" can come with a number instead of a path. */
    private fun media(ctx: Context, documentId: String): String? = runCatching {
        val id = documentId.removePrefix("msd:").takeIf { it != documentId }?.toLong() ?: return null
        @Suppress("DEPRECATION") val data = MediaStore.Files.FileColumns.DATA
        ctx.contentResolver.query(MediaStore.Files.getContentUri("external", id), arrayOf(data), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    fun folder(ctx: Context): File? = prefs(ctx).getString("path", null)?.let(::File)

    /**
     * "primary:Documents/Nova" → [primary]/Documents/Nova, and so is "home:Nova"; "raw:" has the whole path after it; a
     * card's name instead → /storage/<name>.
     */
    fun path(documentId: String, primary: String): String? {
        val volume = documentId.substringBefore(':', "")
        val rest = documentId.substringAfter(':', "").trim('/')
        if (volume.isEmpty() || rest.isEmpty() || rest.split('/').any { it == ".." }) return null
        return when (volume) { "primary" -> "$primary/$rest"; "home" -> "$primary/Documents/$rest"; "raw" -> "/$rest"; else -> "/storage/$volume/$rest" }
    }

    /** Files' names don't tell capitals apart on the phone's shared storage. */
    fun covers(library: File?, file: File): Boolean {
        val l = library?.path?.replace('\\', '/')?.trimEnd('/') ?: return false
        val f = file.path.replace('\\', '/')
        return f.equals(l, true) || f.startsWith("$l/", true)
    }
}
