package com.myassistant.app.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/** A file the user put in the chat (kept in the app's own folder so it survives the picker's permission). */
data class Attachment(val name: String, val path: String, val mime: String, val size: Long) {
    val isImage get() = mime.startsWith("image/")
    val isPdf get() = mime == "application/pdf" || name.endsWith(".pdf", true)
    fun json(): JSONObject = JSONObject().put("name", name).put("path", path).put("mime", mime).put("size", size)

    companion object {
        fun fromJson(o: JSONObject) = Attachment(o.optString("name"), o.optString("path"), o.optString("mime"), o.optLong("size"))
    }
}

/** Raw keys on a USER message: what the user typed (shown in the bubble), the files, and pictures for the model to see. */
const val SHOWN_KEY = "shown"
const val FILES_KEY = "files"
const val IMAGES_KEY = "images"

/** Line a tool returns to put a file card (open / share) in the chat. */
const val FILE_MARK = "FILE:"

object Attachments {
    private const val PER_FILE = 30_000
    private const val PDF_PAGES = 6

    fun dir(ctx: Context) = File(ctx.filesDir, "attachments").apply { mkdirs() }
    fun reportsDir(ctx: Context) = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "reports").apply { mkdirs() }

    /** Files only Nova can read (diagnosis files): inside the app, shared only when the user taps «شارك». */
    fun privateDir(ctx: Context) = File(ctx.filesDir, "private").apply { mkdirs() }

    /** Copies a picked file into the app. */
    fun import(ctx: Context, uri: Uri): Attachment {
        val r = ctx.contentResolver
        var name = "file"
        var size = -1L
        runCatching {
            r.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        if (size > 25L * 1024 * 1024) error("الملف أكبر من 25 ميجا")
        val mime = r.getType(uri) ?: guessMime(name)
        val safe = name.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").take(80)
        val f = File(dir(ctx), newId().take(6) + "_" + safe)
        r.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } } ?: error("مش قادر أفتح الملف")
        return Attachment(name, f.absolutePath, mime, f.length())
    }

    fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "txt", "log", "md", "csv", "kt", "java", "js", "ts", "py", "xml", "yml", "yaml", "ini", "srt", "html", "htm", "css", "sql", "sh" -> "text/plain"
        "json" -> "application/json"
        "pdf" -> "application/pdf"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        else -> "application/octet-stream"
    }

    /** All the text Nova can read from a file, or null when it has none (pictures, scanned PDFs …). */
    fun fullText(a: Attachment): String? {
        val f = File(a.path)
        if (!f.exists()) return null
        val ext = a.name.substringAfterLast('.', "").lowercase()
        return runCatching {
            when {
                a.mime.startsWith("text/") || a.mime == "application/json" || ext in setOf("txt", "log", "md", "csv", "json", "kt", "java", "js",
                    "ts", "py", "xml", "yml", "yaml", "ini", "srt", "html", "htm", "css", "sql", "sh") -> f.readText()
                ext == "docx" -> zipText(f) { it == "word/document.xml" }
                ext == "pptx" -> zipText(f) { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
                ext == "xlsx" -> xlsx(f)
                ext == "zip" -> ZipFile(f).use { z -> "ملفات جوه الـzip:\n" + z.entries().toList().take(300).joinToString("\n") { it.name } }
                else -> null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun zipText(f: File, which: (String) -> Boolean): String = ZipFile(f).use { z ->
        z.entries().toList().filter { which(it.name) }.sortedBy { it.name.filter(Char::isDigit).toIntOrNull() ?: 0 }.joinToString("\n\n") { e ->
            z.getInputStream(e).bufferedReader().readText()
                .replace(Regex("</w:p>|</a:p>"), "\n").replace(Regex("<w:tab/>"), "\t")
                .replace(Regex("<[^>]+>"), "").let(::unescapeXml)
        }
    }

    private fun xlsx(f: File): String = ZipFile(f).use { z ->
        val shared = z.getEntry("xl/sharedStrings.xml")?.let { e ->
            Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(z.getInputStream(e).bufferedReader().readText())
                .map { unescapeXml(it.groupValues[1].replace(Regex("<[^>]+>"), "")) }.toList()
        } ?: emptyList()
        z.entries().toList().filter { it.name.startsWith("xl/worksheets/sheet") }.sortedBy { it.name }.joinToString("\n\n") { e ->
            val xml = z.getInputStream(e).bufferedReader().readText()
            "— ${e.name.substringAfterLast('/').removeSuffix(".xml")} —\n" +
                Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAll(xml).joinToString("\n") { row ->
                    Regex("<c ([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1]).joinToString("\t") { c ->
                        val v = Regex("<v>(.*?)</v>").find(c.groupValues[2])?.groupValues?.get(1)
                            ?: Regex("<t[^>]*>(.*?)</t>").find(c.groupValues[2])?.groupValues?.get(1) ?: ""
                        if (c.groupValues[1].contains("t=\"s\"")) shared.getOrElse(v.toIntOrNull() ?: -1) { "" } else unescapeXml(v)
                    }
                }
        }
    }

    /** Undoes the five XML entities (Office files, prefs XML in backups). */
    fun unescapeXml(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    /** Pictures for the model to look at: photos as they are (shrunk), and the first pages of PDFs with no text. */
    fun images(ctx: Context, list: List<Attachment>): List<File> {
        val out = mutableListOf<File>()
        for (a in list) {
            runCatching {
                when {
                    a.isImage -> shrink(BitmapFactory.decodeFile(a.path))?.let { out += save(ctx, it) }
                    a.isPdf && fullText(a) == null -> ParcelFileDescriptor.open(File(a.path), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                        PdfRenderer(pfd).use { pdf ->
                            for (i in 0 until minOf(pdf.pageCount, PDF_PAGES)) pdf.openPage(i).use { p ->
                                val scale = 1400f / maxOf(p.width, p.height)
                                val bmp = Bitmap.createBitmap((p.width * scale).toInt().coerceAtLeast(1), (p.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(Color.WHITE)
                                p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                out += save(ctx, bmp)
                            }
                        }
                    }
                }
            }
            if (out.size >= 8) break
        }
        return out
    }

    private fun shrink(b: Bitmap?): Bitmap? {
        b ?: return null
        val s = 1400f / maxOf(b.width, b.height)
        return if (s >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * s).toInt(), (b.height * s).toInt(), true)
    }

    private fun save(ctx: Context, b: Bitmap): File {
        val f = File(dir(ctx), "img_" + newId().take(8) + ".jpg")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        return f
    }

    /** PDF text isn't readable on the phone: say so, the pages go to the model as pictures. */
    private fun pdfNote() = "(PDF — its first $PDF_PAGES pages are attached as pictures; read them.)"

    /** What the model gets for the user's message: what they typed, plus each file's text (long files are cut; read_attachment reads on). */
    fun forModel(typed: String, list: List<Attachment>): String {
        if (list.isEmpty()) return typed
        val sb = StringBuilder(typed.ifBlank { "(The user sent files without a message: look at them and say briefly what they are and how you can help.)" })
        for (a in list) {
            sb.append("\n\n[Attached file: ").append(a.name).append(" · ").append(human(a.size)).append("]\n")
            val t = fullText(a)
            when {
                t != null -> {
                    sb.append(t.take(PER_FILE))
                    if (t.length > PER_FILE) sb.append("\n… (cut at $PER_FILE of ${t.length} characters; call read_attachment with name \"${a.name}\" and from $PER_FILE to read on)")
                }
                a.isImage -> sb.append("(a picture — attached for you to look at)")
                a.isPdf -> sb.append(pdfNote())
                else -> sb.append("(a file Nova can't read as text)")
            }
        }
        return sb.toString()
    }

    fun human(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
    }

    fun filesJson(list: List<Attachment>) = JSONArray().apply { list.forEach { put(it.json()) } }.toString()

    fun filesOf(m: ChatMessage): List<Attachment> = m.raw[FILES_KEY]?.let { s ->
        runCatching { JSONArray(s).let { a -> (0 until a.length()).map { Attachment.fromJson(a.getJSONObject(it)) } } }.getOrNull()
    } ?: emptyList()

    /** The files that tools made in a run of steps ("FILE:/path" lines). */
    fun madeFiles(texts: List<String>): List<File> = texts.flatMap { t ->
        t.lineSequence().mapNotNull { l -> l.substringAfter(FILE_MARK, "").trim().takeIf { l.contains(FILE_MARK) && it.startsWith("/") } }.toList()
    }.distinct().map(::File).filter { it.exists() }

    /** A text file Nova made for the user (also copied to Download/Nova). */
    fun writeReport(ctx: Context, name: String, content: String): File {
        val clean = name.trim().replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").take(60).ifBlank { "nova" }
        val fileName = if (clean.contains('.')) clean else "$clean.txt"
        val f = File(reportsDir(ctx), fileName)
        f.writeText(content)
        runCatching { com.myassistant.app.control.NovaFiles.saveToDownloads(ctx, fileName, content.toByteArray(), "text/plain") }
        return f
    }
}
