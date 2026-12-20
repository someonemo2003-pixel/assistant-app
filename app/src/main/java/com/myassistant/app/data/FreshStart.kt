package com.myassistant.app.data

import android.content.Context
import androidx.core.content.edit
import java.io.File

/**
 * /fresh: start Nova over. The chat, the memory, what it learned and its logs are wiped on the next start, before
 * anything opens them. Keys, settings, reminders, places, prayer habits and the whole protection stay.
 */
object FreshStart {
    /** The chat, memory, what Nova learned (answers and the user's reply style), and logs. */
    val DATABASES = listOf("chats.db", "memory.db", "experience.db", "reply_memory.db", "brainlog.db", "notifications.db")
    private val FILES = listOf("task_log.jsonl", "edge_visits.jsonl")
    private val DIRS = listOf("attachments", "reports", "private")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("fresh_start", Context.MODE_PRIVATE)

    /** Asks for the wipe on the next start (written at once, since the process is about to end). */
    fun request(ctx: Context) {
        prefs(ctx).edit(commit = true) { putBoolean("pending", true) }
    }

    /** Called first thing on start-up. */
    fun runIfAsked(ctx: Context) {
        if (!prefs(ctx).getBoolean("pending", false)) return
        DATABASES.forEach { runCatching { ctx.deleteDatabase(it) } }
        FILES.forEach { runCatching { File(ctx.filesDir, it).delete() } }
        DIRS.forEach { runCatching { File(ctx.filesDir, it).deleteRecursively() } }
        runCatching { ctx.getExternalFilesDir(null)?.let { File(it, "reports").deleteRecursively() } }
        prefs(ctx).edit(commit = true) { remove("pending").putLong("done_at", System.currentTimeMillis()) }
    }

    /** Opens Nova again a moment after this process ends. */
    fun restart(ctx: Context) {
        val app = ctx.applicationContext
        runCatching {
            val pi = android.app.PendingIntent.getActivity(
                app, 9191,
                android.content.Intent(app, com.myassistant.app.MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_CANCEL_CURRENT,
            )
            app.getSystemService(android.app.AlarmManager::class.java)
                .set(android.app.AlarmManager.RTC, System.currentTimeMillis() + 1000, pi)
        }
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}
