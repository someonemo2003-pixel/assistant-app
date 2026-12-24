package com.myassistant.app.memory

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class MemoryItem(val id: Long, val text: String, val createdAt: Long, val category: String = MemoryCategories.GENERAL)

/** Folders for what the assistant knows about you, so things aren't all mixed together. */
object MemoryCategories {
    const val GENERAL = "general"
    const val PLACES = "places"
    /** key → Arabic label. Order = display order. */
    val all = linkedMapOf(
        "personal" to "عني",
        "people" to "ناس",
        "work" to "شغل ودراسة",
        "health" to "صحة",
        "money" to "فلوس",
        "places" to "أماكن",
        "dates" to "مناسبات ومواعيد",
        "preferences" to "تفضيلات",
        GENERAL to "عام",
    )

    fun normalize(key: String?): String = key?.trim()?.lowercase()?.takeIf { it in all } ?: GENERAL
    fun label(key: String) = all[key] ?: all.getValue(GENERAL)
}

/**
 * Long-term memory, stored only on the phone.
 * Search by words (FactWords), plus meaning fingerprints from the on-device model when it's downloaded.
 * All methods are blocking — call them off the main thread.
 */
interface MemoryStore {
    fun add(text: String, category: String = MemoryCategories.GENERAL): Long
    fun setCategory(id: Long, category: String) = Unit
    fun search(query: String, limit: Int = 6): List<MemoryItem>
    fun recent(limit: Int = 500): List<MemoryItem>
    fun delete(id: Long)
    fun count(): Int

    /** Saved facts that say the same as [text] word for word (see [sameFact]), newest first. */
    fun copiesOf(text: String): List<MemoryItem> = recent(Int.MAX_VALUE).filter { sameFact(it.text, text) }

    /** Runs [work] alone, never beside another such block. The phone's store also undoes all of it if it throws. */
    fun <T> atomically(work: () -> T): T = synchronized(this) { work() }

    // Meaning fingerprints (optional; filled in by the on-device model).
    fun missingVectors(limit: Int = 500): List<MemoryItem> = emptyList()
    fun setVector(id: Long, vec: ByteArray) = Unit
    fun withVectors(): List<Pair<MemoryItem, ByteArray>> = emptyList()
}

/**
 * Saves a fact the user asked to remember without piling up copies: a word-for-word repeat replaces the older copies, so it
 * also counts as the newest. Returns the folder it is in, or null if it couldn't be saved (then the older copies stay).
 */
fun MemoryStore.addOnce(text: String, category: String = MemoryCategories.GENERAL): String? = try {
    atomically {
        val copies = copiesOf(text)
        // A folder the fact already had wins: the user may have picked it by hand.
        val folder = copies.map { it.category }.firstOrNull { it != MemoryCategories.GENERAL } ?: MemoryCategories.normalize(category)
        if (add(text, folder) <= 0) {
            null
        } else {
            copies.forEach { delete(it.id) }
            folder
        }
    }
} catch (_: RuntimeException) { // a database error: everything above was undone
    null
}

/**
 * Forgets the fact that says [text] (every copy of it), and saves [replacement] in the same folder unless it's blank.
 * Null = no such fact is saved; false = the change failed and nothing was touched.
 */
fun MemoryStore.forget(text: String, replacement: String = ""): Boolean? = try {
    atomically {
        val copies = copiesOf(text)
        copies.forEach { delete(it.id) }
        when {
            copies.isEmpty() -> null
            replacement.isBlank() -> true
            else -> true.also { check(addOnce(replacement, copies.first().category) != null) { "not saved" } }
        }
    }
} catch (_: RuntimeException) { // a database error: everything above was undone
    false
}

private val spaces = Regex("\\s+")

/** What makes two facts the same: the words, apart from spacing, a closing mark and Arabic spelling. English keeps its case (codes). */
private fun factKey(s: String): String {
    val plain = s.trim().trimEnd('.', '!', '،', ' ').replace(spaces, " ")
    return ArabicText.fold(plain) + "\n" + plain.filter { it in 'A'..'Z' || it in 'a'..'z' }
}

internal fun sameFact(a: String, b: String): Boolean = factKey(a) == factKey(b)

class SqliteMemoryStore(context: Context) :
    SQLiteOpenHelper(context, "memory.db", null, 3), MemoryStore {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE VIRTUAL TABLE memories USING fts4(" +
                "text, norm, created_at, notindexed=text, notindexed=created_at, tokenize=unicode61)",
        )
        db.execSQL(VEC_TABLE)
        db.execSQL(META_TABLE)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL(VEC_TABLE)
        if (oldVersion < 3) db.execSQL(META_TABLE)
    }

    override fun setCategory(id: Long, category: String) {
        writableDatabase.execSQL(
            "INSERT OR REPLACE INTO memory_meta (id, category) VALUES (?, ?)",
            arrayOf<Any>(id, MemoryCategories.normalize(category)),
        )
    }

    private fun categoryOf(ids: Collection<Long>): Map<Long, String> {
        if (ids.isEmpty()) return emptyMap()
        return readableDatabase.rawQuery(
            "SELECT id, category FROM memory_meta WHERE id IN (${ids.joinToString(",")})", null,
        ).use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getString(1)) } }
    }

    private fun withCategories(items: List<MemoryItem>): List<MemoryItem> {
        val cats = categoryOf(items.map { it.id })
        return items.map { it.copy(category = cats[it.id] ?: MemoryCategories.GENERAL) }
    }

    override fun missingVectors(limit: Int): List<MemoryItem> =
        readableDatabase.rawQuery(
            "SELECT docid, text, created_at FROM memories WHERE docid NOT IN (SELECT id FROM memory_vec) LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(MemoryItem(c.getLong(0), c.getString(1), c.getLong(2))) } }

    override fun setVector(id: Long, vec: ByteArray) {
        writableDatabase.execSQL("INSERT OR REPLACE INTO memory_vec (id, vec) VALUES (?, ?)", arrayOf<Any>(id, vec))
    }

    override fun withVectors(): List<Pair<MemoryItem, ByteArray>> {
        val vecs = readableDatabase.rawQuery("SELECT id, vec FROM memory_vec", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getLong(0), c.getBlob(1)) }
        }
        if (vecs.isEmpty()) return emptyList()
        return recent(100_000).mapNotNull { m -> vecs[m.id]?.let { m to it } }
    }

    override fun add(text: String, category: String): Long {
        val clean = text.trim()
        if (clean.isEmpty()) return -1
        val values = ContentValues().apply {
            put("text", clean)
            put("norm", ArabicText.normalizeForIndex(clean))
            put("created_at", System.currentTimeMillis())
        }
        val id = writableDatabase.insert("memories", null, values)
        if (id > 0) setCategory(id, category)
        return id
    }

    /** Reads the texts one by one, so a large memory is never held whole. */
    override fun copiesOf(text: String): List<MemoryItem> {
        val key = factKey(text)
        return readableDatabase.rawQuery("SELECT docid, text, created_at FROM memories ORDER BY docid DESC", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val saved = c.getString(1)
                    if (factKey(saved) == key) add(MemoryItem(c.getLong(0), saved, c.getLong(2)))
                }
            }
        }.let { withCategories(it) }
    }

    override fun <T> atomically(work: () -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            return work().also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    /** Reads every fact's words once (see [FactWords]): the full-text index alone misses "بنتي" for "لبنتي". */
    override fun search(query: String, limit: Int): List<MemoryItem> {
        if (ArabicText.terms(query).isEmpty()) return emptyList()
        return readableDatabase.rawQuery("SELECT docid, text, created_at, norm FROM memories", null).use { c ->
            FactWords.rank(query, generateSequence {
                if (c.moveToNext()) MemoryItem(c.getLong(0), c.getString(1), c.getLong(2)) to c.getString(3).orEmpty() else null
            }, limit)
        }.let { withCategories(it) }
    }

    override fun recent(limit: Int): List<MemoryItem> =
        readableDatabase.rawQuery(
            "SELECT docid, text, created_at FROM memories ORDER BY docid DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c ->
            buildList { while (c.moveToNext()) add(MemoryItem(c.getLong(0), c.getString(1), c.getLong(2))) }
        }.let { withCategories(it) }

    override fun delete(id: Long) {
        writableDatabase.execSQL("DELETE FROM memories WHERE docid = ?", arrayOf(id))
        writableDatabase.execSQL("DELETE FROM memory_vec WHERE id = ?", arrayOf(id))
        writableDatabase.execSQL("DELETE FROM memory_meta WHERE id = ?", arrayOf(id))
    }

    private companion object {
        const val VEC_TABLE = "CREATE TABLE IF NOT EXISTS memory_vec (id INTEGER PRIMARY KEY, vec BLOB NOT NULL)"
        const val META_TABLE = "CREATE TABLE IF NOT EXISTS memory_meta (id INTEGER PRIMARY KEY, category TEXT NOT NULL)"
    }

    override fun count(): Int =
        readableDatabase.rawQuery("SELECT count(*) FROM memories", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
}
