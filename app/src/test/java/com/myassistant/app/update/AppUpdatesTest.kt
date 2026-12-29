package com.myassistant.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class AppUpdatesTest {
    @Test fun onlyHigherVersionsAreUpdates() {
        val before = mapOf("a" to 1L, "b" to 5L, "gone" to 2L, "back" to 9L)
        assertEquals(listOf("a"), AppUpdates.updated(before, mapOf("a" to 3L, "b" to 5L, "new" to 1L, "back" to 8L)))
        assertTrue(AppUpdates.updated(emptyMap(), mapOf("a" to 1L)).isEmpty())
    }

    @Test fun saysEachThingOnce() {
        assertNull(AppUpdates.message(first = true, names = emptyList(), quietDays = 0))
        assertEquals("اتحدّث من آخر فحص (2): A، B", AppUpdates.message(false, listOf("B", "A"), 0))
        assertEquals(listOf(3), (1..10).filter { AppUpdates.message(false, emptyList(), it) != null })
    }

    @Test fun runsInTheMorning() {
        assertEquals(60, AppUpdates.minutesUntilMorning(LocalDateTime.of(2026, 12, 29, 8, 0)))
        assertEquals(24 * 60, AppUpdates.minutesUntilMorning(LocalDateTime.of(2026, 12, 29, 9, 0)))
        assertEquals(10 * 60, AppUpdates.minutesUntilMorning(LocalDateTime.of(2026, 12, 29, 23, 0)))
    }
}
