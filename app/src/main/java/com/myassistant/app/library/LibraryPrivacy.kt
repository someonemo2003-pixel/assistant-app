package com.myassistant.app.library

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.edit
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Where the library is, for the assistant's file and screen tools to stay out of it. Nova may read every file on the
 * phone and what's on its screen, so without this a question in the chat could bring the library's texts to a brain on
 * the internet.
 */
object LibraryPrivacy {
    /** What the assistant is told instead of the screen. */
    const val HIDDEN = "«مكتبتي» (the user's private library) is open, so the screen can't be read, typed in or captured. Don't try another way: " +
        "tell the user to leave the library first if this needs the screen."

    private val open = AtomicInteger()

    /** The library's page came on the screen, or left it. */
    fun shown(on: Boolean) { if (on) open.incrementAndGet() else open.decrementAndGet() }

    /** True for Nova's own window ([pkg]) while the library is in it. Other apps stay readable, and so does all of it for TalkBack. */
    fun hides(pkg: CharSequence?, nova: String): Boolean = open.get() > 0 && pkg?.toString() == nova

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
