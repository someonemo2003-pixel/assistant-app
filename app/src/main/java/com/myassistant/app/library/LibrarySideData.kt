package com.myassistant.app.library

import org.json.JSONArray
import org.json.JSONObject

/** Places, marks, tags and pins as one file the user can keep, and back. The texts themselves aren't in it (pure, for tests). */
object LibrarySideData {
    private const val KIND = "nova-library-reading"
    private const val VERSION = 1

    class Item(val row: DocRow, val marks: List<MarkRow>)

    fun write(items: List<Item>): String = JSONObject().put("kind", KIND).put("version", VERSION).put("files", JSONArray(items.map { i ->
        val r = i.row
        JSONObject().put("path", r.key).put("folder", r.folder).put("print", r.print ?: JSONObject.NULL).put("opened", r.opened).put("place", r.place).put("words", r.words)
            .put("length", r.length).put("progress", r.progress?.toDouble() ?: JSONObject.NULL).put("pinned", r.pinned).put("favourite", r.favourite).put("hidden", r.hidden)
            .put("color", r.color ?: JSONObject.NULL).put("icon", r.icon ?: JSONObject.NULL).put("tags", JSONArray(r.tags))
            .put("marks", JSONArray(i.marks.map { m ->
                JSONObject().put("kind", m.kind.name).put("start", m.anchor.start).put("end", m.anchor.end).put("quote", m.anchor.quote).put("before", m.anchor.before)
                    .put("after", m.anchor.after).put("note", m.note).put("color", m.color).put("created", m.created).put("loose", m.loose)
            }))
    })).toString(1)

    fun read(text: String): List<Item> {
        val o = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.optString("kind") == KIND } ?: throw LibraryException(LibraryProblem.BROKEN)
        if (o.optInt("version") > VERSION) throw LibraryException(LibraryProblem.UNSUPPORTED)
        val files = o.optJSONArray("files") ?: JSONArray()
        return (0 until files.length()).mapNotNull { files.optJSONObject(it) }.mapNotNull { f ->
            val path = f.optString("path").trim('/')
            if (path.isEmpty() || path.split('/').any { it.isEmpty() || it == ".." || it == "." }) return@mapNotNull null
            fun int(k: String) = if (f.isNull(k)) null else f.optInt(k)
            val tags = f.optJSONArray("tags") ?: JSONArray()
            val marks = f.optJSONArray("marks") ?: JSONArray()
            Item(
                DocRow(0, path, f.optBoolean("folder"), if (f.isNull("print")) null else f.optString("print"), opened = f.optLong("opened"), place = f.optInt("place").coerceAtLeast(0),
                    words = f.optString("words"), length = f.optInt("length").coerceAtLeast(0), progress = if (f.isNull("progress")) null else f.optDouble("progress").toFloat().coerceIn(0f, 1f),
                    pinned = f.optBoolean("pinned"), favourite = f.optBoolean("favourite"), hidden = f.optBoolean("hidden"), color = int("color"), icon = int("icon"),
                    tags = (0 until tags.length()).map { tags.optString(it) }),
                (0 until marks.length()).mapNotNull { marks.optJSONObject(it) }.mapNotNull { m ->
                    val kind = MarkKind.entries.firstOrNull { it.name == m.optString("kind") } ?: return@mapNotNull null
                    val a = m.optInt("start", -1)
                    val z = m.optInt("end", -1)
                    if (a < 0 || z <= a) null else MarkRow(0, kind, Anchor(a, z, m.optString("quote"), m.optString("before"), m.optString("after")), m.optString("note"), m.optInt("color"), m.optLong("created"), true)
                },
            )
        }
    }

    /**
     * Adds what was kept to what is here. Nothing here is removed or replaced by something older, and doing it twice adds
     * nothing. [present] are the files in the library with their prints: a file that was renamed is found by its content.
     */
    fun merge(store: LibraryStore, items: List<Item>, present: Map<String, String?>): Int {
        val byPrint = present.entries.filter { it.value != null }.groupBy({ it.value!! }, { it.key })
        var n = 0
        for (i in items) {
            val r = i.row
            val key = if (r.folder || r.key in present) r.key else r.print?.let { byPrint[it]?.singleOrNull() } ?: r.key
            val here = store.get(key)
            if (r.pinned) store.pinned(key, r.folder, true)
            if (r.favourite) store.favourite(key, r.folder, true)
            if (r.hidden && here == null) store.hidden(key, r.folder, true)
            if (r.folder && here?.color == null && here?.icon == null && (r.color != null || r.icon != null)) store.look(key, r.color, r.icon)
            if (r.tags.isNotEmpty()) store.tags(key, here?.tags.orEmpty() + r.tags, r.folder)
            if (r.progress != null && r.opened > (here?.opened ?: 0)) {
                store.reading(key, r.place, r.words, r.length, r.progress); store.opened(key, r.opened)
                // The place is from another version of the text: it's looked for when the file is next read.
                if (r.print == null || r.print != here?.print) store.unfollow(key)
            }
            val have = store.marks(key).mapTo(HashSet()) { Triple(it.kind, it.anchor.quote, it.created) }
            // Loose until the file is opened and its words are found.
            for (m in i.marks) if (have.add(Triple(m.kind, m.anchor.quote, m.created))) store.keepMark(key, m)
            n++
        }
        return n
    }
}
