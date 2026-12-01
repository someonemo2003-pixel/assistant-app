package com.myassistant.app.web

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.concurrent.Executors

/** History and bookmarks of Nova's browser (on the phone only; private tabs are never recorded). */
class BrowserData private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "browser_data.db", null, 1) {

    data class Entry(val url: String, val title: String, val at: Long)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE history (url TEXT PRIMARY KEY, title TEXT, at INTEGER, visits INTEGER DEFAULT 1)")
        db.execSQL("CREATE INDEX history_at ON history(at)")
        db.execSQL("CREATE TABLE bookmarks (url TEXT PRIMARY KEY, title TEXT, at INTEGER)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private val io = Executors.newSingleThreadExecutor()

    /** Records a visit (same page again = updated time and title). Runs in the background. */
    fun visit(url: String, title: String?) {
        if (!url.startsWith("http")) return
        io.execute {
            runCatching {
                val db = writableDatabase
                val now = System.currentTimeMillis()
                val updated = db.compileStatement(
                    "UPDATE history SET at = ?, visits = visits + (CASE WHEN at < ? THEN 1 ELSE 0 END), title = COALESCE(NULLIF(?, ''), title) WHERE url = ?",
                ).apply { bindLong(1, now); bindLong(2, now - 60_000); bindString(3, title.orEmpty()); bindString(4, url) }.executeUpdateDelete()
                if (updated == 0) {
                    db.insert("history", null, ContentValues().apply { put("url", url); put("title", title.orEmpty()); put("at", now) })
                }
                // Keep it light: the last 5000 pages.
                db.execSQL("DELETE FROM history WHERE url IN (SELECT url FROM history ORDER BY at DESC LIMIT -1 OFFSET 5000)")
            }
        }
    }

    private fun rows(sql: String, args: Array<String>): List<Entry> = readableDatabase.rawQuery(sql, args).use { c ->
        buildList { while (c.moveToNext()) add(Entry(c.getString(0), c.getString(1).orEmpty(), c.getLong(2))) }
    }

    /** Search history by words in the title or address, newest first. */
    fun history(query: String = "", sinceMs: Long = 0, limit: Int = 100): List<Entry> {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.take(5)
        val where = (listOf("at >= ?") + words.map { "(title LIKE ? OR url LIKE ?)" }).joinToString(" AND ")
        val args = arrayOf(sinceMs.toString()) + words.flatMap { listOf("%$it%", "%$it%") }
        return rows("SELECT url, title, at FROM history WHERE $where ORDER BY at DESC LIMIT $limit", args)
    }

    fun clearHistory() = writableDatabase.delete("history", null, null)
    fun deleteHistory(url: String) = writableDatabase.delete("history", "url = ?", arrayOf(url))

    fun bookmarks(query: String = ""): List<Entry> =
        if (query.isBlank()) rows("SELECT url, title, at FROM bookmarks ORDER BY at DESC", emptyArray())
        else rows("SELECT url, title, at FROM bookmarks WHERE title LIKE ? OR url LIKE ? ORDER BY at DESC", arrayOf("%$query%", "%$query%"))

    fun isBookmarked(url: String) = readableDatabase.rawQuery("SELECT 1 FROM bookmarks WHERE url = ?", arrayOf(url)).use { it.moveToFirst() }

    fun addBookmark(url: String, title: String) {
        writableDatabase.insertWithOnConflict(
            "bookmarks", null,
            ContentValues().apply { put("url", url); put("title", title); put("at", System.currentTimeMillis()) },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun removeBookmark(url: String) = writableDatabase.delete("bookmarks", "url = ?", arrayOf(url))

    companion object {
        @Volatile private var instance: BrowserData? = null
        fun get(ctx: Context) = instance ?: synchronized(this) { instance ?: BrowserData(ctx.applicationContext).also { instance = it } }
    }
}
