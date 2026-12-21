package com.myassistant.app.fast

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.myassistant.app.semantic.Vectors
import org.json.JSONObject

/** Argument order can vary between model calls. Compare named fields, never raw JSON formatting. */
internal data class ActionKey(val tool: String, val fields: Map<String, String>)

internal fun actionKey(tool: String, args: JSONObject) = ActionKey(
    tool, args.keys().asSequence().associateWith { key ->
        val value = args.get(key)
        if (value is String) JSONObject.quote(value) else value.toString()
    },
)

/** One thing the fast brain has learned: "when the user says [phrase], run [tool] with [args]". */
data class Experience(
    val id: Long,
    val phrase: String,
    val tool: String,
    val args: String,
    val reply: String,
    /** "ai", "teacher", or "user" for an explicit shortcut. */
    val source: String,
    val uses: Int,
    val createdAt: Long,
)

/**
 * The fast brain's notebook. Grows as the big brain handles new phrasings and as the user
 * teaches shortcuts. Today it matches by normalised phrase; the meaning-based model (phase B)
 * plugs in on top of [all]. Blocking calls — use from Dispatchers.IO.
 */
class ExperienceStore(context: Context) : SQLiteOpenHelper(context, "experience.db", null, 2) {

    // Load on the first IO caller. The lists and decoded arrays are read-only after publication.
    private var entries: List<Experience>? = null
    private var vectors: List<Pair<Experience, FloatArray>>? = null

    private fun invalidate() {
        entries = null
        vectors = null
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE experience (id INTEGER PRIMARY KEY AUTOINCREMENT, phrase TEXT NOT NULL, " +
                "key TEXT NOT NULL UNIQUE, tool TEXT NOT NULL, args TEXT NOT NULL, reply TEXT NOT NULL, " +
                "source TEXT NOT NULL, uses INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, vec BLOB)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE experience ADD COLUMN vec BLOB")
    }

    // ---- meaning fingerprints (filled in by the on-device model) ----

    fun missingVectors(limit: Int = 500): List<Experience> =
        readableDatabase.rawQuery("$SELECT WHERE vec IS NULL LIMIT ?", arrayOf(limit.toString())).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }

    @Synchronized
    fun setVector(id: Long, vec: ByteArray) {
        writableDatabase.execSQL("UPDATE experience SET vec = ? WHERE id = ?", arrayOf<Any>(vec, id))
        vectors = null
    }

    @Synchronized
    fun withVectors(): List<Pair<Experience, FloatArray>> =
        vectors ?: readableDatabase.rawQuery("SELECT id, phrase, tool, args, reply, source, uses, created_at, vec FROM experience WHERE vec IS NOT NULL", null).use { c ->
            buildList { while (c.moveToNext()) add(read(c) to Vectors.fromBytes(c.getBlob(8))) }
        }.also { vectors = it }

    /** Saves (or replaces) what to do for this phrase. Returns false if the phrase is empty. */
    @Synchronized
    fun learn(phrase: String, tool: String, args: String, reply: String, source: String): Boolean {
        val key = FastParser.phraseKey(phrase)
        if (key.isEmpty()) return false
        // A user-taught shortcut is never overwritten by something learned automatically.
        if (source != "user" && find(phrase)?.source == "user") return false
        val id = writableDatabase.insertWithOnConflict("experience", null, ContentValues().apply {
            putNull("vec")
            put("phrase", phrase.trim())
            put("key", key)
            put("tool", tool)
            put("args", args)
            put("reply", reply)
            put("source", source)
            put("created_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
        if (id == -1L) return false
        invalidate()
        return true
    }

    fun find(phrase: String): Experience? {
        val key = FastParser.phraseKey(phrase)
        if (key.isEmpty()) return null
        return readableDatabase.rawQuery("$SELECT WHERE key = ? LIMIT 1", arrayOf(key)).use { c ->
            if (c.moveToFirst()) read(c) else null
        }
    }

    @Synchronized
    fun all(): List<Experience> =
        entries ?: readableDatabase.rawQuery("$SELECT ORDER BY created_at DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }.also { entries = it }

    @Synchronized
    fun markUsed(id: Long) {
        writableDatabase.execSQL("UPDATE experience SET uses = uses + 1 WHERE id = ?", arrayOf<Any>(id))
        fun bump(e: Experience) = e.copy(uses = e.uses + 1)
        entries = entries?.map { if (it.id == id) bump(it) else it }
        vectors = vectors?.map { if (it.first.id == id) bump(it.first) to it.second else it }
    }

    @Synchronized
    fun delete(id: Long) {
        writableDatabase.execSQL("DELETE FROM experience WHERE id = ?", arrayOf<Any>(id))
        invalidate()
    }

    /** Keep the age, use count and user-source checks in the same critical section as the deletes. */
    @Synchronized
    fun clean(cutoff: Long, compareVectors: Boolean): Int {
        var removed = writableDatabase.delete(
            "experience", "source IN ('ai','teacher') AND uses = 0 AND created_at < ?", arrayOf(cutoff.toString()),
        )
        if (removed > 0) invalidate()
        if (!compareVectors) return removed
        val groups = withVectors().filter { it.first.source != "user" }
            .groupBy { (entry, _) -> runCatching { actionKey(entry.tool, JSONObject(entry.args)) }.getOrNull() }
        // A malformed old record has no comparable arguments.
        var comparisons = 0
        for ((key, group) in groups) {
            if (key == null || group.size < 2) continue
            val kept = mutableListOf<FloatArray>()
            for ((entry, vector) in group.sortedByDescending { it.first.uses }) {
                var duplicate = false
                for (other in kept) {
                    if (comparisons++ >= 200) return removed
                    if (Vectors.dot(vector, other) >= 0.92f) {
                        duplicate = true
                        break
                    }
                }
                if (duplicate) {
                    delete(entry.id)
                    removed++
                } else kept += vector
            }
        }
        return removed
    }

    private fun read(c: android.database.Cursor) = Experience(
        id = c.getLong(0), phrase = c.getString(1), tool = c.getString(2), args = c.getString(3),
        reply = c.getString(4), source = c.getString(5), uses = c.getInt(6), createdAt = c.getLong(7),
    )

    private companion object {
        const val SELECT = "SELECT id, phrase, tool, args, reply, source, uses, created_at FROM experience"
    }
}
