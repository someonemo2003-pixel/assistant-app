package com.myassistant.app.memory

import com.myassistant.app.tools.RememberTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddOnceTest {
    private class Store(var broken: Boolean = false) : MemoryStore {
        val items = java.util.concurrent.CopyOnWriteArrayList<MemoryItem>()
        var deleteFails = false
        private var next = 1L
        override fun add(text: String, category: String): Long {
            if (broken || text.isBlank()) return -1
            items += MemoryItem(next, text.trim(), next, category)
            return next++
        }
        override fun search(query: String, limit: Int) = emptyList<MemoryItem>()
        override fun recent(limit: Int) = items.sortedByDescending { it.id }.take(limit).also { Thread.sleep(2) }
        override fun delete(id: Long) {
            check(!deleteFails) { "disk error" }
            items.removeAll { it.id == id }
        }
        /** Undoes everything on an error, like the database does. */
        override fun <T> atomically(work: () -> T): T = synchronized(this) {
            val before = items.toList()
            try {
                work()
            } catch (e: RuntimeException) {
                items.clear()
                items.addAll(before)
                throw e
            }
        }
        override fun count() = items.size
    }

    @Test fun repeatedFactIsKeptOnce() {
        val s = Store()
        s.addOnce("عندي حساسية فراولة")
        s.addOnce("ساكن في المعادي")
        assertEquals("general", s.addOnce("عندي  حساسيه فراولة."))
        assertEquals(2, s.count())
        assertEquals("the repeat is the newest", "عندي  حساسيه فراولة.", s.recent().first().text)
    }

    @Test fun oldCopiesAreCleanedUp() {
        val s = Store()
        repeat(3) { s.add("بحب القهوة سادة", "general") }
        s.addOnce("بحب القهوة سادة")
        assertEquals(1, s.count())
    }

    @Test fun differentFactsAreNeverMerged() {
        val pairs = listOf(
            "بحب القهوة" to "مش بحب القهوة",
            "بحب C" to "بحب C++",
            "وزني 7.5" to "وزني 75",
            "كود الباب aB12" to "كود الباب Ab12",
            "بحب البحر" to "بحب البحر الأحمر",
        )
        for ((a, b) in pairs) {
            val s = Store()
            s.addOnce(a)
            s.addOnce(b)
            assertEquals("$a / $b", 2, s.count())
        }
    }

    @Test fun folderIsKept() {
        val s = Store()
        s.add("عندي حساسية فراولة", "health")
        assertEquals("health", s.addOnce("عندي حساسية فراولة"))
        assertEquals("work", s.addOnce("شغال في بنك", "work"))
        assertEquals("general", s.addOnce("معلومة", "not a folder"))
    }

    @Test fun failedSaveKeepsTheOldCopy() {
        val s = Store()
        s.addOnce("بحب القهوة")
        s.broken = true
        assertNull(s.addOnce("بحب القهوة"))
        assertEquals(1, s.count())
    }

    @Test fun failedCleanupUndoesTheSave() {
        val s = Store()
        s.addOnce("بحب القهوة")
        val before = s.items.toList()
        s.deleteFails = true
        assertNull(s.addOnce("بحب القهوة"))
        assertEquals(before, s.items.toList())
    }

    @Test fun savesAtTheSameMomentLeaveOneCopy() {
        val s = Store()
        val go = java.util.concurrent.CountDownLatch(1)
        val threads = List(8) { kotlin.concurrent.thread { go.await(); s.addOnce("بحب القهوة سادة") } }
        go.countDown()
        threads.forEach { it.join() }
        assertEquals(1, s.count())
    }

    @Test fun onlyRealSavesAreConfirmed() {
        assertTrue(RememberTool.isSaved("Saved (general)"))
        assertFalse(RememberTool.isSaved("Nothing to save"))
        assertFalse(RememberTool.isSaved("Error: the fact could not be saved"))
    }
}
