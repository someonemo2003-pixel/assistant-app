package com.myassistant.app.web

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import org.mozilla.geckoview.WebResponse
import java.net.URLDecoder

/** Files the browser can't show (PDFs, apps, archives, …) are saved to the phone's Downloads folder. */
object Downloads {

    fun fileName(response: WebResponse): String {
        val headers = response.headers.mapKeys { it.key.lowercase() }
        val cd = headers["content-disposition"]
        val mime = headers["content-type"]?.substringBefore(';')?.trim()
        // filename*=UTF-8''name first (handles Arabic names), then filename="name", then the address.
        val star = cd?.let { Regex("filename\\*\\s*=\\s*[^']*''([^;]+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
        val plain = cd?.let { Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
        val name = (star ?: plain ?: URLUtil.guessFileName(response.uri, cd, mime)).trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return name.ifBlank { "download" }
    }

    fun save(ctx: Context, response: WebResponse, onDone: (String) -> Unit) {
        val name = fileName(response)
        val mime = response.headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value?.substringBefore(';')?.trim()
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        onDone("بيحمّل $name…")
        Thread {
            val msg = runCatching {
                if (Build.VERSION.SDK_INT >= 29) {
                    val body = response.body ?: error("empty")
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.MIME_TYPE, mime)
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = ctx.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("no space")
                    try {
                        resolver.openOutputStream(uri)!!.use { out -> body.use { it.copyTo(out, 64 * 1024) } }
                        resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                    } catch (e: Exception) {
                        resolver.delete(uri, null, null)
                        throw e
                    }
                } else {
                    // Older Android: let the system download it again from the address.
                    if (!response.uri.startsWith("http")) error("unsupported")
                    val req = DownloadManager.Request(Uri.parse(response.uri))
                        .setTitle(name).setMimeType(mime)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                    ctx.getSystemService(DownloadManager::class.java).enqueue(req)
                }
                "اتحمّل $name في التنزيلات (Downloads)"
            }.getOrElse { "ما اتحمّلش $name" }
            onDone(msg)
        }.start()
    }
}
