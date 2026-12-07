package com.myassistant.app.update

import android.content.Context
import android.os.Build
import com.myassistant.app.ai.Http
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Automatic fault reports to the developer (Mohamed), through ntfy.sh: he subscribes to [TOPIC] in the ntfy app and
 * gets a notification for every new fault on any phone running Nova. Only what broke goes out (kind, version, phone,
 * the error and where in the code): never chats, messages, keys or memories.
 * Crashes are saved first and sent when Nova starts again (a dying app can't use the network).
 */
object Reporter {
    const val TOPIC = "nova-reports-t76x17fhdgp88b"
    private const val MAX_PER_DAY = 15

    private fun dir(ctx: Context) = File(ctx.filesDir, "reports").apply { mkdirs() }
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("reporter", Context.MODE_PRIVATE)

    fun trace(e: Throwable): String = StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString()

    /** Called from the crash handler: just a file, no network. */
    fun saveCrash(ctx: Context, thread: Thread, e: Throwable) {
        runCatching {
            File(dir(ctx), "crash-${System.currentTimeMillis()}.txt").writeText("thread: ${thread.name}\n${trace(e)}")
        }
    }

    /** Crashes from the last run, sent in the background. */
    fun sendPending(ctx: Context) {
        val files = dir(ctx).listFiles { f -> f.name.startsWith("crash-") }.orEmpty()
        if (files.isEmpty()) return
        Thread {
            for (f in files.sortedBy { it.name }.takeLast(5)) {
                val ok = runCatching { post(ctx, "💥 نوفا قفل لوحده", f.readText()) }.getOrDefault(false)
                if (ok) f.delete()
            }
            // Old ones that never went out (no internet for days) aren't worth keeping.
            files.filter { System.currentTimeMillis() - it.lastModified() > 7 * 86_400_000L }.forEach { it.delete() }
        }.start()
    }

    /** A fault that didn't close the app (an answer that failed, a module that didn't load, an update that failed). */
    fun report(ctx: Context, kind: String, e: Throwable) = report(ctx, kind, trace(e))

    fun report(ctx: Context, kind: String, details: String) {
        val app = ctx.applicationContext
        Thread { runCatching { post(app, kind, details) } }.start()
    }

    private fun post(ctx: Context, kind: String, details: String): Boolean {
        val p = prefs(ctx)
        val day = System.currentTimeMillis() / 86_400_000L
        if (p.getLong("day", -1) != day) p.edit().putLong("day", day).putInt("count", 0).putStringSet("seen", emptySet()).apply()
        // The same fault once a day is enough.
        val sig = (kind + details.lineSequence().take(4).joinToString("|")).hashCode().toString()
        val seen = p.getStringSet("seen", emptySet()).orEmpty()
        if (sig in seen || p.getInt("count", 0) >= MAX_PER_DAY) return true
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        val who = com.myassistant.app.setup.Setup.name(ctx).ifBlank { "?" }
        val body = JSONObject()
            .put("topic", TOPIC)
            .put("title", "$kind · $who")
            .put("message", "Nova $version · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n\n" + details.take(3500))
            .put("tags", org.json.JSONArray().put("warning"))
        val req = Request.Builder().url("https://ntfy.sh/")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        val ok = Http.client.newCall(req).execute().use { it.isSuccessful }
        if (ok) p.edit().putInt("count", p.getInt("count", 0) + 1).putStringSet("seen", seen + sig).apply()
        return ok
    }
}
