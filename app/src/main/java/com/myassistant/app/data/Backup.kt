package com.myassistant.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Saves everything the assistant knows (memory, chats, what it learned, reminders, places,
 * settings) into one .zip, and restores it. API keys and the Gmail password are NOT included: they are
 * locked to this phone's hardware key, so they must be typed again after restoring on a new phone.
 */
object Backup {
    private val databases = listOf(
        "memory.db", "chats.db", "experience.db", "notifications.db", "activity.db", "reminders.db", "visits.db", "habits.db", "brainlog.db",
        "reply_memory.db",
    )
    private val prefs = listOf(
        "settings", "providers", "mail", "report", "health", "accounts", "guard", "focus", "updates", "prayer", "reading", "teacher",
        // auto reply (people, ready replies), modules (characters like Omar, rules, settings), routines, Edge link, places
        "auto_reply", "modules", "routines", "browser_bridge", "place_tracker", "dispatcher", "app_sections", "proactive",
        // which conversation is the one chat, and how far memory has read it
        "one_chat",
    )

    /** Fixed list + every module's own settings/storage (module_<id>). */
    private fun prefsToSave(ctx: Context): List<String> = prefs +
        File(ctx.applicationInfo.dataDir, "shared_prefs").listFiles().orEmpty().map { it.name.removeSuffix(".xml") }.filter { it.startsWith("module_") }

    /** Never put back by a restore: an old file must not loosen blocks the user set since (they're merged instead). */
    private val neverReplace = setOf("guard.xml", "focus.xml", "protection_lock.xml")

    fun export(ctx: Context, target: Uri): Int {
        var count = 0
        ctx.contentResolver.openOutputStream(target)?.use { os ->
            ZipOutputStream(os).use { zip ->
                for (name in databases) {
                    val f = ctx.getDatabasePath(name)
                    if (!f.exists()) continue
                    runCatching {
                        SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                            db.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { it.moveToFirst() }
                        }
                    }
                    zip.putNextEntry(ZipEntry("databases/$name"))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                    count++
                }
                val prefsDir = File(ctx.applicationInfo.dataDir, "shared_prefs")
                for (p in prefsToSave(ctx)) {
                    val f = File(prefsDir, "$p.xml")
                    if (!f.exists()) continue
                    zip.putNextEntry(ZipEntry("shared_prefs/$p.xml"))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                    count++
                }
            }
        } ?: error("Cannot write the file")
        return count
    }

    /** Replaces the current data with the backup. The app must be restarted afterwards. */
    fun restore(ctx: Context, source: Uri): Int {
        val allowedDb = databases.toSet()
        val allowedPrefs = prefs.map { "$it.xml" }.toSet() - neverReplace
        val prefsDir = File(ctx.applicationInfo.dataDir, "shared_prefs")
        var count = 0
        // Everything is read into ".restore" files first and only swapped in at the end, all at once, right before the
        // app restarts: a broken or half-read file never replaces data, and the window where Nova could write to a
        // database being replaced is as short as possible.
        val staged = mutableListOf<Pair<File, File>>()
        ctx.contentResolver.openInputStream(source)?.use { input ->
            ZipInputStream(input).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name.substringAfterLast('/')
                    val target = when {
                        e.name.startsWith("databases/") && name in allowedDb -> ctx.getDatabasePath(name)
                        e.name.startsWith("shared_prefs/") && (name in allowedPrefs || (name.startsWith("module_") && name.endsWith(".xml"))) -> File(prefsDir, name)
                        else -> null
                    }
                    if (e.name == "shared_prefs/guard.xml") {
                        val xml = zip.readBytes().toString(Charsets.UTF_8)
                        val inBackup = Regex("<set name=\"blocked\">(.*?)</set>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)
                            ?.let { body -> Regex("<string>(.*?)</string>", RegexOption.DOT_MATCHES_ALL).findAll(body).map { unescape(it.groupValues[1]) }.toSet() }
                            .orEmpty()
                        if (inBackup.isNotEmpty()) {
                            val gp = ctx.getSharedPreferences("guard", Context.MODE_PRIVATE)
                            gp.edit().putStringSet("blocked", gp.getStringSet("blocked", emptySet()).orEmpty() + inBackup).commit()
                            count++
                        }
                    }
                    if (target != null) {
                        target.parentFile?.mkdirs()
                        val tmp = File(target.path + ".restore")
                        tmp.outputStream().use { zip.copyTo(it) }
                        staged += tmp to target
                        count++
                    }
                    zip.closeEntry()
                }
            }
        } ?: error("Cannot read the file")
        if (count == 0) error("This file is not an assistant backup")
        for ((tmp, target) in staged) {
            File(target.path + "-wal").delete()
            File(target.path + "-shm").delete()
            if (!tmp.renameTo(target)) {
                target.delete(); tmp.renameTo(target)
            }
        }
        return count
    }

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}
