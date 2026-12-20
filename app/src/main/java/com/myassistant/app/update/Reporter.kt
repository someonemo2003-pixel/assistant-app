package com.myassistant.app.update

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Fault reports, kept on this phone only: nothing is sent anywhere. Each fault (a crash, an answer that failed, a
 * module that didn't load, an update that failed) is saved as a small file, and the 3-day report ([pending]) puts
 * them in its file in the chat, then they are cleared. Only what broke is kept (kind, version, phone, the error and
 * where in the code): never chats, messages, keys or memories.
 */
object Reporter {
    private fun dir(ctx: Context) = File(ctx.filesDir, "reports").apply { mkdirs() }
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("reporter", Context.MODE_PRIVATE)

    fun trace(e: Throwable): String = StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString()

    /** Called from the crash handler: just a file. */
    fun saveCrash(ctx: Context, thread: Thread, e: Throwable) {
        runCatching { save(ctx, "💥 نوفا قفل لوحده", "thread: ${thread.name}\n${trace(e)}") }
    }

    /** Old faults that were never reported (more than a month) aren't worth keeping. */
    fun prune(ctx: Context) {
        runCatching {
            dir(ctx).listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > 30 * 86_400_000L }.forEach { it.delete() }
        }
    }

    /** A fault that didn't close the app (an answer that failed, a module that didn't load, an update that failed). */
    fun report(ctx: Context, kind: String, e: Throwable) = report(ctx, kind, trace(e))

    fun report(ctx: Context, kind: String, details: String) {
        val app = ctx.applicationContext
        com.myassistant.app.core.Background.quiet { save(app, kind, details) }
    }

    private fun save(ctx: Context, kind: String, details: String) {
        val p = prefs(ctx)
        val day = System.currentTimeMillis() / 86_400_000L
        if (p.getLong("day", -1) != day) p.edit(commit = true) { putLong("day", day).putInt("count", 0).putStringSet("seen", emptySet()) }
        // The same fault once a day is enough.
        val sig = FaultLimit.signature(kind, details)
        val seen = p.getStringSet("seen", emptySet()).orEmpty()
        if (!FaultLimit.keep(sig, seen, p.getInt("count", 0))) return
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        val now = System.currentTimeMillis()
        File(dir(ctx), "fault-$now.txt").writeText(
            "$kind\n" + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(now)) +
                " · Nova $version · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n\n" + details.take(3500),
        )
        p.edit(commit = true) { putInt("count", p.getInt("count", 0) + 1).putStringSet("seen", seen + sig) }
    }

    /**
     * The faults saved since the last report, oldest first, as text for the report file, with the files they came
     * from (to [clear] once the report is out). Null when there were none.
     */
    fun pending(ctx: Context): Pair<String, List<File>>? {
        val files = dir(ctx).listFiles { f -> f.name.startsWith("fault-") || f.name.startsWith("crash-") }.orEmpty().sortedBy { it.lastModified() }
        if (files.isEmpty()) return null
        val text = files.joinToString("\n\n────\n\n") { runCatching { it.readText() }.getOrDefault(it.name) }
        return text to files
    }

    fun clear(files: List<File>) = files.forEach { runCatching { it.delete() } }
}

/**
 * For the steps that matter (phone control, modules, protection): a failure that was caught is still kept as a
 * fault for the 3-day report, instead of vanishing. The same fault is kept once a day at most.
 */
fun <T> Result<T>.reportTo(ctx: Context, kind: String): Result<T> = onFailure { Reporter.report(ctx, kind, it) }
