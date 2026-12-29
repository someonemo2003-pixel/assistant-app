package com.myassistant.app.library

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * The words of the library's files, for searching all of them at once, and the few words each card shows. All of it can be
 * made again from the files, so it's never backed up and can be thrown away. Blocking: use from IO.
 */
class LibraryIndex(ctx: Context) : SQLiteOpenHelper(ctx, "library_index.db", null, VERSION) {
    /** [print] tells a copy of a file from another file with its name. */
    data class Entry(val key: String, val size: Long, val modified: Long, val title: String, val preview: String, val print: String?)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE files (id INTEGER PRIMARY KEY AUTOINCREMENT, path TEXT NOT NULL UNIQUE, size INTEGER NOT NULL, modified INTEGER NOT NULL, title TEXT NOT NULL, preview TEXT NOT NULL, print TEXT, fresh INTEGER NOT NULL DEFAULT 1)")
        db.execSQL("CREATE INDEX files_print ON files(print)")
        db.execSQL("CREATE VIRTUAL TABLE words USING fts4(name, body, tokenize=simple)")
    }

    /** Nothing here is worth carrying over. */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) { drop(db); onCreate(db) }
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = onUpgrade(db, oldVersion, newVersion)
    private fun drop(db: SQLiteDatabase) { db.execSQL("DROP TABLE IF EXISTS files"); db.execSQL("DROP TABLE IF EXISTS words") }

    fun clear() = write { drop(this); onCreate(this) }

    private fun <T> write(block: SQLiteDatabase.() -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        return try { db.block().also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }

    fun all(): Map<String, Entry> = readableDatabase.rawQuery("SELECT path, size, modified, title, preview, print FROM files", null).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0), Entry(c.getString(0), c.getLong(1), c.getLong(2), c.getString(3), c.getString(4), c.getString(5))) }
    }

    /** Files with this very content. */
    fun same(print: String): List<String> = readableDatabase.rawQuery("SELECT path FROM files WHERE print = ? ORDER BY path", arrayOf(print)).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0)) }
    }

    /** What was read since the last time the whole folder was seen, with its print: any of it may be a file that was renamed. */
    fun fresh(): Map<String, String> = readableDatabase.rawQuery("SELECT path, print FROM files WHERE fresh = 1 AND print IS NOT NULL", null).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
    }
    fun settled() = write { execSQL("UPDATE files SET fresh = 0 WHERE fresh = 1") }

    /** [body] is null for a file whose words can't be read (a picture, a locked PDF): its name can still be found. */
    fun put(e: Entry, body: String?) = write {
        remove(this, e.key)
        val id = insertOrThrow("files", null, ContentValues().apply {
            put("path", e.key); put("size", e.size); put("modified", e.modified); put("title", e.title); put("preview", e.preview); put("print", e.print)
        })
        execSQL("INSERT INTO words (docid, name, body) VALUES (?, ?, ?)", arrayOf<Any>(id, terms(LibraryTree.name(e.key) + " " + e.title), terms(body.orEmpty())))
    }

    fun remove(keys: Collection<String>) { if (keys.isNotEmpty()) write { keys.forEach { remove(this, it) } } }

    /** Everything under a folder that is gone. */
    fun removeUnder(key: String) = remove(all().keys.filter { LibraryTree.inside(it, key) })

    /** A folder has a new path; the words of its files are the same. */
    fun folderMoved(from: String, to: String) {
        val under = all().keys.filter { LibraryTree.inside(it, from) }
        remove(all().keys.filter { LibraryTree.inside(it, to) && it !in under })
        write { under.forEach { execSQL("UPDATE files SET path = ? WHERE path = ?", arrayOf<Any>(to + it.removePrefix(from), it)) } }
    }

    private fun remove(db: SQLiteDatabase, key: String) {
        db.execSQL("DELETE FROM words WHERE docid IN (SELECT id FROM files WHERE path = ?)", arrayOf<Any>(key))
        db.execSQL("DELETE FROM files WHERE path = ?", arrayOf<Any>(key))
    }

    /** Files with every word of [query] in them (a word's beginning is enough), those with it in the name first. */
    fun search(query: String, limit: Int = 200): List<String> {
        val words = SearchText.words(query)
        if (words.isEmpty()) return emptyList()
        // Quoted, so "or" and "near" are words like any other.
        val match = words.joinToString(" ") { "\"$it*\"" }
        fun run(m: String) = readableDatabase.rawQuery(
            "SELECT f.path FROM words w JOIN files f ON f.id = w.docid WHERE words MATCH ? ORDER BY f.modified DESC LIMIT $limit", arrayOf(m),
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        val named = run(words.joinToString(" ") { "name:$it*" })
        return (named + run(match)).distinct().take(limit)
    }

    companion object {
        private const val VERSION = 1
        /** "المكتبة", "والمكتبة", "للمكتبة": found by "مكتبة" too. */
        private val JOINED = Regex("^(?:[وف]?(?:ال|بال|كال|لل)|[وف])(?=\\p{L}{3})")

        fun terms(text: String): String {
            val out = StringBuilder(text.length + text.length / 4)
            for (w in SearchText.fold(text).text.splitToSequence(SPLIT)) {
                if (w.isEmpty()) continue
                out.append(w).append(' ')
                JOINED.find(w)?.let { out.append(w, it.value.length, w.length).append(' ') }
            }
            return out.toString()
        }

        private val SPLIT = Regex("[^\\p{L}\\p{N}]+")
    }
}
