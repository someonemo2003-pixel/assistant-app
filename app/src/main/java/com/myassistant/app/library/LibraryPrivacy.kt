package com.myassistant.app.library

import android.content.Context
import androidx.core.content.edit
import java.io.File

/**
 * Where the library is, for the assistant's file tools to stay out of it. Nova may read every file on the phone, so
 * without this a question in the chat could bring the library's texts to a brain on the internet.
 */
object LibraryPrivacy {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("library_place", Context.MODE_PRIVATE)

    /** [documentId] is Android's name for the chosen folder; null = no library any more. */
    fun set(ctx: Context, documentId: String?) = prefs(ctx).edit { putString("path", documentId?.let(::path)) }

    fun folder(ctx: Context): File? = prefs(ctx).getString("path", null)?.let(::File)

    /** "primary:Documents/Nova" → /storage/emulated/0/Documents/Nova; a card's name instead of "primary" → /storage/<name>. */
    fun path(documentId: String): String? {
        val volume = documentId.substringBefore(':', "")
        val rest = documentId.substringAfter(':', "").trim('/')
        if (volume.isEmpty() || rest.isEmpty() || rest.split('/').any { it == ".." }) return null
        return if (volume == "primary") "/storage/emulated/0/$rest" else "/storage/$volume/$rest"
    }

    /** Files' names don't tell capitals apart on the phone's shared storage. */
    fun covers(library: File?, file: File): Boolean {
        val l = library?.path?.replace('\\', '/')?.trimEnd('/') ?: return false
        val f = file.path.replace('\\', '/')
        return f.equals(l, true) || f.startsWith("$l/", true)
    }
}
