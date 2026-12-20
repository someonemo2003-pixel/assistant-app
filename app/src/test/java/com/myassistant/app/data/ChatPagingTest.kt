package com.myassistant.app.data

import com.myassistant.app.data.ChatPaging.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPagingTest {
    /** The same test as [ChatPaging.where], in Kotlin: is [k] older than [before]? */
    private fun isBefore(k: Key, before: Key?): Boolean =
        before == null || k.createdAt < before.createdAt || (k.createdAt == before.createdAt && k.rowid < before.rowid)

    /** Newest-first order, as the query sorts. */
    private val newestFirst: Comparator<Key> = compareByDescending<Key> { it.createdAt }.thenByDescending { it.rowid }

    /** Reads [all] page by page exactly as ChatStore does (same order, same "before" test, limit + 1 rows). */
    private fun readAll(all: List<Key>, limit: Int): List<List<Key>> {
        val pages = mutableListOf<List<Key>>()
        var before: Key? = null
        do {
            val rows = all.filter { isBefore(it, before) }.sortedWith(newestFirst).take(limit + 1).map { it to it }
            val (page, older) = ChatPaging.cut(rows, limit)
            if (page.isNotEmpty()) pages += page
            before = older
        } while (before != null)
        return pages
    }

    @Test fun everyMessageComesOnceInOrder() {
        // 1,000 messages, with many saved in the same millisecond (tool steps), rowids not in time order.
        val all = (0 until 1000).map { i -> Key(createdAt = 1_000L + i / 7, rowid = (i * 37L) % 1000 + 1) }
        val pages = readAll(all, 100)
        val seen = pages.flatten()
        assertEquals(all.size, seen.size)
        assertEquals(all.toSet(), seen.toSet())
        // Pages come newest first, each page oldest first: reversed, the whole thing is one oldest-first list.
        val oldestFirst = pages.asReversed().flatten()
        assertEquals(all.sortedWith(newestFirst).asReversed(), oldestFirst)
        assertEquals(10, pages.size)
    }

    @Test fun lastPageHasNoOlderKey() {
        val rows = (1..5).map { Key(it.toLong(), it.toLong()) }.sortedWith(newestFirst).map { it to it }
        val (page, older) = ChatPaging.cut(rows, 100)
        assertEquals(5, page.size)
        assertEquals(1L, page.first().createdAt) // oldest first
        assertNull(older)
    }

    @Test fun fullPageGivesTheOldestKeptAsKey() {
        val rows = (1..101).map { Key(it.toLong(), it.toLong()) }.sortedWith(newestFirst).map { it to it }
        val (page, older) = ChatPaging.cut(rows, 100)
        assertEquals(100, page.size)
        assertEquals(Key(2, 2), older)
    }

    @Test fun sameMillisecondUsesRowid() {
        val cursor = Key(50, 10)
        assertTrue(isBefore(Key(50, 9), cursor))
        assertFalse(isBefore(Key(50, 10), cursor))
        assertFalse(isBefore(Key(50, 11), cursor))
        assertTrue(isBefore(Key(49, 99), cursor))
    }

    @Test fun whereClauseMatchesTheKey() {
        val (first, a1) = ChatPaging.where(7, null)
        assertEquals("conv_id = ?", first)
        assertEquals(listOf("7"), a1.toList())
        val (next, a2) = ChatPaging.where(7, Key(123, 45))
        assertEquals("conv_id = ? AND (created_at < ? OR (created_at = ? AND rowid < ?))", next)
        assertEquals(listOf("7", "123", "123", "45"), a2.toList())
    }
}
