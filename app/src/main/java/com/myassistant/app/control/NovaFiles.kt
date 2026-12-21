package com.myassistant.app.control

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Files Nova hands to the user: saved in the phone's Downloads (Download/Nova/…), where any app can share them. */
object NovaFiles {
    /** Saves [bytes] as Download/Nova/[name] (replacing an earlier copy of ours); returns where it went. */
    fun saveToDownloads(ctx: Context, name: String, bytes: ByteArray, mime: String = "application/json"): String {
        if (Build.VERSION.SDK_INT < 29) {
            val f = File(ctx.getExternalFilesDir(null), name)
            f.writeBytes(bytes)
            return f.absolutePath
        }
        val r = ctx.contentResolver
        runCatching {
            r.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?", arrayOf(name, com.myassistant.app.core.DevIsolation.downloadsPath))
        }
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, com.myassistant.app.core.DevIsolation.downloadsPath)
        }) ?: error("couldn't write to Downloads")
        r.openOutputStream(uri)?.use { it.write(bytes) }
        return com.myassistant.app.core.DevIsolation.downloadsPath + name
    }

    fun stamp(): String = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())
}

/**
 * Every request handled by the agent: what was asked, which brains answered, the tools it used (and which failed), how long
 * it took, and how it ended. Kept on the phone (newest 500), for the diagnosis file.
 */
object TaskLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "task_log.jsonl")

    @Synchronized
    fun add(ctx: Context, entry: JSONObject) {
        runCatching {
            val f = file(ctx)
            f.appendText(entry.put("at", System.currentTimeMillis()).toString() + "\n")
            if (f.length() > 1_500_000) f.writeText(f.readLines().takeLast(500).joinToString("\n", postfix = "\n"))
        }
    }

    /** Share timings without including chat text, arguments or response bodies. */
    fun timings(ctx: Context): String = buildString {
        appendLine("\nتوقيت آخر الطلبات بالمللي ثانية، الأحدث الأول")
        val tasks = recent(ctx, 10)
        for (i in tasks.length() - 1 downTo 0) {
            val task = tasks.optJSONObject(i) ?: continue
            val stages = task.optJSONObject("stages") ?: continue
            val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(task.optLong("at")))
            appendLine("$time ${task.optString("kind")} ${task.optString("end")} total=${task.optLong("ms")} first=${task.optString("firstMs", "-")}")
            appendLine(stages.keys().asSequence().joinToString(" ") { "$it=${stages.optLong(it)}" })
            val models = task.optJSONArray("models") ?: JSONArray()
            for (j in 0 until models.length()) {
                val m = models.getJSONObject(j)
                fun timeOf(key: String) = if (m.isNull(key)) "-" else m.getLong(key).toString()
                appendLine("#${m.optInt("step")} ${m.optString("provider")} byte=${timeOf("firstByteMs")} token=${timeOf("firstTokenMs")}" +
                    " total=${m.optLong("ms")} chars=${m.optInt("systemChars")} specs=${m.optInt("specs")} ${m.optString("failure", "ok")}")
            }
            val tools = task.optJSONArray("tools") ?: continue
            for (j in 0 until tools.length()) {
                val t = tools.getJSONObject(j)
                appendLine("${t.optString("tool")}=${t.optLong("ms")} ${if (t.optBoolean("ok")) "ok" else "failed"}")
            }
        }
    }

    fun recent(ctx: Context, n: Int): JSONArray {
        val f = file(ctx)
        if (!f.exists()) return JSONArray()
        // A process interrupted mid-write can leave a partial row. Still return the last n valid entries.
        val rows = f.readLines().asReversed().asSequence()
            .mapNotNull { runCatching { JSONObject(it) }.getOrNull() }.take(n).toList()
        return JSONArray(rows.asReversed())
    }
}

/**
 * One-word routines: the user names a phrase ("أنا نايم") and what it should do in plain words ("صامت، نيّم عمر، منبه 7").
 * Saying the phrase alone makes the assistant do all of it.
 */
object Routines {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("routines", Context.MODE_PRIVATE)

    data class Routine(val name: String, val phrases: List<String>, val steps: String)

    fun all(ctx: Context): List<Routine> = runCatching {
        val a = JSONArray(prefs(ctx).getString("list", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            Routine(o.optString("name"), o.optJSONArray("phrases")?.let { p -> (0 until p.length()).map { p.optString(it) } }.orEmpty(), o.optString("steps"))
        }
    }.getOrDefault(emptyList())

    private fun save(ctx: Context, list: List<Routine>) {
        prefs(ctx).edit {
            putString("list", JSONArray(list.map { r ->
                JSONObject().put("name", r.name).put("phrases", JSONArray(r.phrases)).put("steps", r.steps)
            }).toString())
        }
    }

    private fun norm(s: String) = s.trim().lowercase().replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي').replace('ة', 'ه')
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()

    fun put(ctx: Context, name: String, phrases: List<String>, steps: String): String {
        val n = name.trim().ifBlank { phrases.firstOrNull().orEmpty() }
        val ph = (phrases + n).map { it.trim() }.filter { it.isNotBlank() }.distinctBy { norm(it) }
        if (ph.isEmpty() || steps.isBlank()) return "Error: needs a phrase and what to do."
        val list = all(ctx).filterNot { r -> norm(r.name) == norm(n) }
        save(ctx, list + Routine(n, ph, steps.trim().take(1500)))
        return "Saved routine \"$n\" (says: ${ph.joinToString(" / ")}): $steps"
    }

    fun remove(ctx: Context, name: String): String {
        val list = all(ctx)
        val keep = list.filterNot { norm(it.name) == norm(name) || it.phrases.any { p -> norm(p) == norm(name) } }
        save(ctx, keep)
        return if (keep.size < list.size) "Removed." else "No routine called \"$name\"."
    }

    /** The routine whose phrase is exactly what the user said (short messages only). */
    fun match(ctx: Context, text: String): Routine? {
        val t = norm(text)
        if (t.isEmpty() || t.length > 40) return null
        return all(ctx).firstOrNull { r -> r.phrases.any { norm(it) == t } }
    }
}
