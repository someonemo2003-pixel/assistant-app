package com.myassistant.app.library

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** What Nova knows about a file or folder that isn't in the file itself. */
data class DocRow(
    val id: Long, val key: String, val folder: Boolean,
    /** The file as it was last seen: [TextCodec.print], size and time. */
    val print: String? = null, val size: Long = 0, val modified: Long = 0,
    val opened: Long = 0, val place: Int = 0, val words: String = "", val length: Int = 0, val progress: Float? = null,
    val pinned: Boolean = false, val favourite: Boolean = false, val hidden: Boolean = false,
    val color: Int? = null, val icon: Int? = null, val tags: List<String> = emptyList(),
)

/** A mark with what's needed to find its words again. [loose] = its place isn't certain now. */
data class MarkRow(val id: Long, val kind: MarkKind, val anchor: Anchor, val note: String, val color: Int, val created: Long, val loose: Boolean) {
    fun mark() = Mark(id, kind, if (loose) null else TextSpan(anchor.start, anchor.end), anchor.quote, note, color, created)
}

/** Writing that isn't in the file yet. [key] is null for a new file. [base] is the print of the file it started from. */
data class Draft(val id: Long, val key: String?, val folder: String, val name: String, val text: String, val base: String?, val at: Long)

/**
 * The reader's own data: places, marks, tags, drafts and settings. The texts themselves stay in the user's folder.
 * Rows go by a file's path in the library, and move with it. Each folder the user ever chose has its own rows ([enter]):
 * the same path in another folder is another file. Blocking: use from IO.
 */
class LibraryStore(ctx: Context) : SQLiteOpenHelper(ctx, "library.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) { runCatching { db.execSQL("PRAGMA foreign_keys = ON") } }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE docs (id INTEGER PRIMARY KEY AUTOINCREMENT, root INTEGER NOT NULL, path TEXT NOT NULL, folder INTEGER NOT NULL DEFAULT 0, print TEXT, " +
                "size INTEGER NOT NULL DEFAULT 0, modified INTEGER NOT NULL DEFAULT 0, opened INTEGER NOT NULL DEFAULT 0, place INTEGER NOT NULL DEFAULT 0, " +
                "words TEXT NOT NULL DEFAULT '', length INTEGER NOT NULL DEFAULT 0, progress REAL, pinned INTEGER NOT NULL DEFAULT 0, " +
                "favourite INTEGER NOT NULL DEFAULT 0, hidden INTEGER NOT NULL DEFAULT 0, color INTEGER, icon INTEGER, UNIQUE (root, path))",
        )
        db.execSQL("CREATE TABLE tags (doc INTEGER NOT NULL REFERENCES docs(id) ON DELETE CASCADE, tag TEXT NOT NULL, PRIMARY KEY (doc, tag))")
        db.execSQL(
            "CREATE TABLE marks (id INTEGER PRIMARY KEY AUTOINCREMENT, doc INTEGER NOT NULL REFERENCES docs(id) ON DELETE CASCADE, kind TEXT NOT NULL, " +
                "a INTEGER NOT NULL, z INTEGER NOT NULL, quote TEXT NOT NULL, before TEXT NOT NULL, after TEXT NOT NULL, note TEXT NOT NULL DEFAULT '', " +
                "color INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL, loose INTEGER NOT NULL DEFAULT 0)",
        )
        db.execSQL("CREATE INDEX marks_of ON marks(doc)")
        db.execSQL(
            "CREATE TABLE drafts (id INTEGER PRIMARY KEY AUTOINCREMENT, root INTEGER NOT NULL, path TEXT, folder TEXT NOT NULL DEFAULT '', name TEXT NOT NULL, " +
                "body TEXT NOT NULL, base TEXT, at INTEGER NOT NULL, UNIQUE (root, path))",
        )
        db.execSQL("CREATE TABLE roots (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE)")
        db.execSQL("CREATE TABLE settings (name TEXT PRIMARY KEY, value TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun <T> write(block: SQLiteDatabase.() -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        return try { db.block().also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }

    private fun <T> rows(sql: String, vararg args: String, read: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(read(c)) } }

    private fun Cursor.int(i: Int) = if (isNull(i)) null else getInt(i)

    /** The chosen folder's number in roots; 0 before one is open. */
    @Volatile private var root = 0L

    /** From now on everything but the settings is about the folder called [name]; what is kept about others waits for them. */
    fun enter(name: String) {
        root = write {
            execSQL("INSERT OR IGNORE INTO roots (name) VALUES (?)", arrayOf<Any>(name))
            rawQuery("SELECT id FROM roots WHERE name = ?", arrayOf(name)).use { it.moveToNext(); it.getLong(0) }
        }
    }

    // ---------- settings ----------

    fun setting(name: String): String? = rows("SELECT value FROM settings WHERE name = ?", name) { it.getString(0) }.firstOrNull()
    fun set(name: String, value: String?) = write {
        if (value == null) { delete("settings", "name = ?", arrayOf(name)); Unit }
        else execSQL("INSERT OR REPLACE INTO settings (name, value) VALUES (?, ?)", arrayOf<Any>(name, value))
    }

    // ---------- files ----------

    private val fields = "id, path, folder, print, size, modified, opened, place, words, length, progress, pinned, favourite, hidden, color, icon"

    private fun row(c: Cursor, tags: Map<Long, List<String>>) = DocRow(
        c.getLong(0), c.getString(1), c.getInt(2) == 1, c.getString(3), c.getLong(4), c.getLong(5), c.getLong(6), c.getInt(7), c.getString(8), c.getInt(9),
        if (c.isNull(10)) null else c.getFloat(10), c.getInt(11) == 1, c.getInt(12) == 1, c.getInt(13) == 1, c.int(14), c.int(15), tags[c.getLong(0)].orEmpty(),
    )

    fun all(): Map<String, DocRow> {
        val tags = rows("SELECT doc, tag FROM tags ORDER BY tag") { it.getLong(0) to it.getString(1) }.groupBy({ it.first }, { it.second })
        return rows("SELECT $fields FROM docs WHERE root = $root") { row(it, tags) }.associateBy { it.key }
    }

    fun get(key: String): DocRow? {
        val tags = rows("SELECT t.doc, t.tag FROM tags t JOIN docs d ON d.id = t.doc WHERE d.root = $root AND d.path = ? ORDER BY t.tag", key) { it.getLong(0) to it.getString(1) }
            .groupBy({ it.first }, { it.second })
        return rows("SELECT $fields FROM docs WHERE root = $root AND path = ?", key) { row(it, tags) }.firstOrNull()
    }

    private fun SQLiteDatabase.idOf(key: String, folder: Boolean = false): Long {
        execSQL("INSERT OR IGNORE INTO docs (root, path, folder) VALUES ($root, ?, ?)", arrayOf<Any>(key, if (folder) 1 else 0))
        return rawQuery("SELECT id FROM docs WHERE root = $root AND path = ?", arrayOf(key)).use { it.moveToNext(); it.getLong(0) }
    }

    private fun SQLiteDatabase.put(key: String, folder: Boolean = false, fill: ContentValues.() -> Unit) {
        val id = idOf(key, folder)
        update("docs", ContentValues().apply(fill), "id = ?", arrayOf(id.toString()))
    }

    /** The version of the file that places and marks now belong to. */
    fun seen(key: String, print: String, size: Long, modified: Long) = write { put(key) { put("print", print); put("size", size); put("modified", modified) } }

    fun opened(key: String, at: Long) = write { put(key) { put("opened", at) } }

    fun reading(key: String, place: Int, words: String, length: Int, progress: Float) = write {
        put(key) { put("place", place); put("words", words); put("length", length); put("progress", progress) }
    }

    fun pinned(key: String, folder: Boolean, on: Boolean) = write { put(key, folder) { put("pinned", if (on) 1 else 0) } }
    fun favourite(key: String, folder: Boolean, on: Boolean) = write { put(key, folder) { put("favourite", if (on) 1 else 0) } }
    fun hidden(key: String, folder: Boolean, on: Boolean) = write { put(key, folder) { put("hidden", if (on) 1 else 0) } }
    fun look(key: String, color: Int?, icon: Int?) = write { put(key, true) { put("color", color); put("icon", icon) } }

    fun tags(key: String, tags: List<String>, folder: Boolean = false) = write {
        val id = idOf(key, folder)
        delete("tags", "doc = ?", arrayOf(id.toString()))
        for (t in tags.map { it.trim().take(40) }.filter { it.isNotEmpty() }.distinct().take(20)) insertOrThrow("tags", null, ContentValues().apply { put("doc", id); put("tag", t) })
    }

    /** A file or folder has a new path; everything under it goes along. Data already at the new path was for something that's gone. */
    fun moved(from: String, to: String) = write {
        if (from == to) return@write
        for (table in listOf("docs", "drafts")) {
            // By length and not LIKE: "%" and "_" are ordinary letters in a file's name.
            execSQL("DELETE FROM $table WHERE root = $root AND (path = ? OR substr(path, 1, ?) = ?) AND NOT (path = ? OR substr(path, 1, ?) = ?)",
                arrayOf<Any>(to, units(to) + 1, "$to/", from, units(from) + 1, "$from/"))
            execSQL("UPDATE $table SET path = ? || substr(path, ?) WHERE root = $root AND (path = ? OR substr(path, 1, ?) = ?)",
                arrayOf<Any>(to, units(from) + 1, from, units(from) + 1, "$from/"))
        }
        execSQL("UPDATE drafts SET folder = ? || substr(folder, ?) WHERE root = $root AND (folder = ? OR substr(folder, 1, ?) = ?)",
            arrayOf<Any>(to, units(from) + 1, from, units(from) + 1, "$from/"))
    }

    /** SQLite counts an emoji as one letter where Kotlin counts two. */
    private fun units(s: String) = s.codePointCount(0, s.length)

    fun removed(key: String) = write {
        for (table in listOf("docs", "drafts")) execSQL("DELETE FROM $table WHERE root = $root AND (path = ? OR substr(path, 1, ?) = ?)", arrayOf<Any>(key, units(key) + 1, "$key/"))
    }

    fun markCount(key: String): Int = rows("SELECT COUNT(*) FROM marks m JOIN docs d ON d.id = m.doc WHERE d.root = $root AND (d.path = ? OR substr(d.path, 1, ?) = ?)",
        key, (units(key) + 1).toString(), "$key/") { it.getInt(0) }.first()

    // ---------- marks ----------

    fun marks(key: String): List<MarkRow> = rows(
        "SELECT m.id, m.kind, m.a, m.z, m.quote, m.before, m.after, m.note, m.color, m.created, m.loose FROM marks m JOIN docs d ON d.id = m.doc WHERE d.root = $root AND d.path = ? ORDER BY m.a, m.id", key,
    ) { c ->
        MarkKind.entries.firstOrNull { it.name == c.getString(1) }?.let { k ->
            MarkRow(c.getLong(0), k, Anchor(c.getInt(2), c.getInt(3), c.getString(4), c.getString(5), c.getString(6)), c.getString(7), c.getInt(8), c.getLong(9), c.getInt(10) == 1)
        }
    }.filterNotNull()

    private fun ContentValues.anchor(a: Anchor) { put("a", a.start); put("z", a.end); put("quote", a.quote); put("before", a.before); put("after", a.after) }

    fun addMark(key: String, kind: MarkKind, a: Anchor, note: String, color: Int, now: Long): Long = write {
        insertOrThrow("marks", null, ContentValues().apply { put("doc", idOf(key)); put("kind", kind.name); anchor(a); put("note", note.trim()); put("color", color); put("created", now) })
    }

    /** A mark from a kept file. Its place is looked for when the file is next read ([follow]), so the print is forgotten. */
    fun keepMark(key: String, m: MarkRow) = write {
        insertOrThrow("marks", null, ContentValues().apply {
            put("doc", idOf(key)); put("kind", m.kind.name); anchor(m.anchor); put("note", m.note); put("color", m.color); put("created", m.created); put("loose", 1)
        })
        put(key) { putNull("print") }
    }

    /** Marks and the place were just written for another version of the file: the next [follow] looks for them all. */
    fun unfollow(key: String) = write { put(key) { putNull("print") } }

    fun changeMark(id: Long, note: String, color: Int) = write { update("marks", ContentValues().apply { put("note", note.trim()); put("color", color) }, "id = ?", arrayOf(id.toString())); Unit }
    fun placeMark(id: Long, a: Anchor) = write { update("marks", ContentValues().apply { anchor(a); put("loose", 0) }, "id = ?", arrayOf(id.toString())); Unit }
    fun removeMark(id: Long) = write { delete("marks", "id = ?", arrayOf(id.toString())); Unit }

    /**
     * The file's text is [text] now: marks and the reading place go to where their words are. A mark that has no certain
     * place is kept as loose, with what it remembered, and is looked for again the next time.
     */
    fun follow(key: String, text: String, print: String, size: Long, modified: Long) {
        val doc = get(key)
        if (doc?.print == print) return
        val marks = marks(key)
        write {
            for (m in marks) {
                val at = Anchors.find(text, m.anchor)
                update("marks", ContentValues().apply { if (at != null) anchor(Anchors.of(text, at)); put("loose", if (at == null) 1 else 0) }, "id = ?", arrayOf(m.id.toString()))
            }
            put(key) {
                put("print", print); put("size", size); put("modified", modified)
                if (doc != null && doc.length > 0) { put("place", Anchors.place(text, doc.place, doc.words, doc.length)); put("length", text.length) }
            }
        }
    }

    /**
     * Files renamed or moved outside Nova: a path that is gone and a new one with the very same content are the same file,
     * when there is only one of each. [prints] are the contents of files Nova has no row for.
     */
    fun rejoin(present: Set<String>, prints: Map<String, String>): List<Pair<String, String>> {
        val rows = all()
        val lost = rows.values.filter { !it.folder && it.print != null && it.key !in present }.groupBy { it.print!! }
        val new = prints.filterKeys { it in present && it !in rows }.entries.groupBy({ it.value }, { it.key })
        val pairs = lost.mapNotNull { (print, old) -> val to = new[print]?.singleOrNull(); if (old.size == 1 && to != null) old[0].key to to else null }
        pairs.forEach { (from, to) -> moved(from, to) }
        return pairs
    }

    // ---------- drafts ----------

    /** The text comes in pieces: Android can't hand over a row of more than 2 MB at once, and a draft can be 5. */
    private fun drafts(where: String, vararg args: String): List<Draft> =
        rows("SELECT id, path, folder, name, base, at, length(body) FROM drafts WHERE root = $root AND $where", *args) { c ->
            Draft(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), "", c.getString(4), c.getLong(5)) to c.getInt(6)
        }.map { (d, length) ->
            d.copy(text = buildString { for (at in 1..length step PIECE) rows("SELECT substr(body, $at, $PIECE) FROM drafts WHERE id = ${d.id}") { append(it.getString(0)) } })
        }

    fun draft(key: String): Draft? = drafts("path = ?", key).firstOrNull()
    /** Files begun and never saved, the last one first. */
    fun newDrafts(): List<Draft> = drafts("path IS NULL ORDER BY at DESC")

    /** [id] is 0 the first time. Returns the draft's id. */
    fun keepDraft(d: Draft): Long = write {
        val v = ContentValues().apply { put("root", root); put("path", d.key); put("folder", d.folder); put("name", d.name); put("body", d.text); put("base", d.base); put("at", d.at) }
        val id = if (d.id != 0L) d.id else d.key?.let { k -> rawQuery("SELECT id FROM drafts WHERE root = $root AND path = ?", arrayOf(k)).use { if (it.moveToNext()) it.getLong(0) else 0L } } ?: 0L
        if (id != 0L && update("drafts", v, "id = ?", arrayOf(id.toString())) > 0) id else insertOrThrow("drafts", null, v)
    }

    fun dropDraft(id: Long) = write { delete("drafts", "id = ?", arrayOf(id.toString())); Unit }

    private companion object { const val PIECE = 200_000 }
}
