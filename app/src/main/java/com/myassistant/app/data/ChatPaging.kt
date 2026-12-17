package com.myassistant.app.data

/**
 * Keyset paging of the one chat, kept apart from SQLite so it can be tested: pages go newest → oldest, and the key
 * is (created_at, rowid), so messages saved in the same millisecond are neither skipped nor shown twice.
 */
object ChatPaging {
    /** The position of a message: when it was saved, then its row number. */
    data class Key(val createdAt: Long, val rowid: Long)

    /** The WHERE clause and its arguments for the page before [before] (null = the newest page). */
    fun where(convId: Long, before: Key?): Pair<String, Array<String>> =
        if (before == null) "conv_id = ?" to arrayOf(convId.toString())
        else "conv_id = ? AND (created_at < ? OR (created_at = ? AND rowid < ?))" to
            arrayOf(convId.toString(), before.createdAt.toString(), before.createdAt.toString(), before.rowid.toString())

    /** The same test as [where], in Kotlin: is [k] older than [before]? */
    fun isBefore(k: Key, before: Key?): Boolean =
        before == null || k.createdAt < before.createdAt || (k.createdAt == before.createdAt && k.rowid < before.rowid)

    /** Newest-first order, as the query sorts. */
    val newestFirst: Comparator<Key> = compareByDescending<Key> { it.createdAt }.thenByDescending { it.rowid }

    /**
     * Turns the rows the query returned (newest first, at most [limit] + 1) into a page: the [limit] newest of them,
     * oldest first, and the key to read the page before it from (null = there is nothing older).
     */
    fun <T> cut(rows: List<Pair<T, Key>>, limit: Int): Pair<List<T>, Key?> {
        val more = rows.size > limit
        val kept = rows.take(limit)
        return kept.map { it.first }.asReversed() to (if (more) kept.lastOrNull()?.second else null)
    }
}
