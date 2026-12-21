package com.myassistant.app.fast

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * What happened with each request — handled instantly, corrected by the user, sent to the big brain (and how it went).
 * The nightly teacher reads this to find what to teach the fast brain. Kept 14 days. Blocking.
 */
class BrainLog private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "brainlog.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE log (id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, kind TEXT NOT NULL, text TEXT NOT NULL, detail TEXT)")
        db.execSQL("CREATE TABLE blocked (key TEXT PRIMARY KEY, at INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    data class Entry(val at: Long, val kind: String, val text: String, val detail: String?)

    fun since(t: Long): List<Entry> =
        readableDatabase.rawQuery("SELECT at, kind, text, detail FROM log WHERE at >= ? ORDER BY at", arrayOf(t.toString())).use { c ->
            buildList { while (c.moveToNext()) add(Entry(c.getLong(0), c.getString(1), c.getString(2), c.getString(3))) }
        }

    private var blocked: Set<String>? = null

    @Synchronized
    private fun contains(key: String): Boolean {
        val keys = blocked ?: readableDatabase.rawQuery("SELECT key FROM blocked", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }.also { blocked = it }
        return key in keys
    }

    @Synchronized
    private fun setBlocked(key: String, value: Boolean) {
        if (value) {
            val id = writableDatabase.insertWithOnConflict("blocked", null, ContentValues().apply {
                put("key", key)
                put("at", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE)
            if (id != -1L) blocked = blocked?.plus(key)
        } else {
            writableDatabase.delete("blocked", "key = ?", arrayOf(key))
            blocked = blocked?.minus(key)
        }
    }

    data class Week(val fast: Int, val total: Int) {
        val percent get() = if (total == 0) 0 else fast * 100 / total
    }

    companion object {
        @Volatile private var instance: BrainLog? = null
        fun get(ctx: Context) = instance ?: synchronized(this) { instance ?: BrainLog(ctx.applicationContext).also { instance = it } }

        /** kind: fast | corrected | corrected_relearned | ai | ai_failed | taught */
        fun add(ctx: Context, kind: String, text: String, detail: String?) = runCatching {
            val db = get(ctx).writableDatabase
            db.insert("log", null, ContentValues().apply {
                put("at", System.currentTimeMillis()); put("kind", kind); put("text", text.take(300)); put("detail", detail?.take(1500))
            })
            db.execSQL("DELETE FROM log WHERE at < ?", arrayOf<Any>(System.currentTimeMillis() - 14 * 86_400_000L))
        }

        fun block(ctx: Context, text: String) = runCatching {
            get(ctx).setBlocked(FastParser.phraseKey(text), true)
        }

        fun unblock(ctx: Context, text: String) = runCatching {
            get(ctx).setBlocked(FastParser.phraseKey(text), false)
        }

        fun isBlocked(ctx: Context, text: String): Boolean = runCatching {
            get(ctx).contains(FastParser.phraseKey(text))
        }.getOrDefault(false)

        fun blockedList(ctx: Context): List<String> {
            val db = get(ctx).readableDatabase
            val keys = db.rawQuery("SELECT key FROM blocked ORDER BY at DESC, rowid DESC LIMIT 30", null).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(0)) }
            }
            if (keys.isEmpty()) return emptyList()
            // The original spelling is available until its 14-day log entry expires.
            val original = mutableMapOf<String, String>()
            db.rawQuery("SELECT text FROM log WHERE kind = 'corrected' ORDER BY id DESC", null).use { c ->
                while (original.size < keys.size && c.moveToNext()) {
                    val text = c.getString(0)
                    val key = FastParser.phraseKey(text)
                    if (key in keys) original.putIfAbsent(key, text)
                }
            }
            return keys.map { original[it] ?: it }
        }

        fun week(ctx: Context): Week = get(ctx).readableDatabase.rawQuery(
            "SELECT SUM(kind = 'fast'), COUNT(*) FROM log WHERE kind IN ('fast','ai') AND at >= ?",
            arrayOf((System.currentTimeMillis() - 7 * 86_400_000L).toString()),
        ).use { c ->
            c.moveToFirst()
            Week(c.getInt(0), c.getInt(1))
        }
    }
}
