package com.myassistant.app.streaks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class StreakMathTest {
    private val cairo = ZoneId.of("Africa/Cairo")
    private val walk = Streak("walking", "المشي", 60.0, "minutes")
    private fun at(s: String) = LocalDateTime.parse(s).atZone(cairo).toInstant().toEpochMilli()
    private fun day(s: String) = LocalDate.parse(s).toEpochDay()

    @Test fun daysInARow() {
        assertEquals(0, StreakMath.current(emptySet(), 100))
        assertEquals(3, StreakMath.current(setOf(98, 99, 100), 100))
        // today isn't over: yesterday's run still stands
        assertEquals(2, StreakMath.current(setOf(98, 99), 100))
        // a missed day ends it
        assertEquals(0, StreakMath.current(setOf(97, 98), 100))
        assertEquals(1, StreakMath.current(setOf(97, 98, 100), 100))
    }

    @Test fun bestRun() {
        assertEquals(0, StreakMath.best(emptySet()))
        assertEquals(3, StreakMath.best(setOf(1, 2, 3, 7, 8)))
    }

    @Test fun dayStartsAtThree() {
        assertEquals(day("2026-12-23"), StreakMath.day(at("2026-12-24T01:30:00"), cairo))
        assertEquals(day("2026-12-24"), StreakMath.day(at("2026-12-24T03:00:00"), cairo))
        // across the change to summer time
        assertEquals(day("2026-04-24"), StreakMath.day(at("2026-04-24T03:30:00"), cairo))
    }

    @Test fun yesterdayIsTheDayBeforeEvenWhenClocksChange() {
        for (now in listOf("2026-04-24T03:30:00", "2026-04-25T03:30:00", "2026-10-30T03:30:00", "2026-12-24T01:30:00", "2026-12-24T22:00:00")) {
            assertEquals(now, StreakMath.day(at(now), cairo) - 1, StreakMath.day(StreakMath.yesterday(at(now), cairo), cairo))
        }
    }

    @Test fun progressAddsUpEntriesInAnyTimeUnitAndName() {
        val rows = listOf(
            HabitRow("walking", 30.0, "minutes", at("2026-12-23T10:00:00")),
            HabitRow("walk", 0.5, "hours", at("2026-12-24T00:30:00")),
            HabitRow("walking", 2.0, "pages", at("2026-12-23T11:00:00")), // can't be compared
            HabitRow("study", 60.0, "minutes", at("2026-12-23T12:00:00")),
            HabitRow("walking", 60.0, "minutes", at("2026-12-22T12:00:00")),
        )
        val p = StreakMath.progress(walk, rows, day("2026-12-23"), cairo)
        assertEquals(60.0, p, 0.001)
        assertTrue(StreakMath.reached(p, walk.goal))
        // a correction takes it back
        val fixed = rows + HabitRow("walking", -30.0, "minutes", at("2026-12-23T13:00:00"))
        assertFalse(StreakMath.reached(StreakMath.progress(walk, fixed, day("2026-12-23"), cairo), walk.goal))
    }

    @Test fun onceADayCountsAnyEntry() {
        val s = Streak("exercise", "التمرين", 1.0, StreakMath.TIMES)
        assertEquals(1.0, StreakMath.progress(s, listOf(HabitRow("exercise", 45.0, "minutes", at("2026-12-23T10:00:00"))), day("2026-12-23"), cairo), 0.0)
    }

    @Test fun namesAndUnits() {
        listOf("walk", "Walking", "المشي", "السير").forEach { assertEquals(it, "walking", StreakMath.key(it)) }
        assertEquals("prayers", StreakMath.key("الصلاة"))
        assertEquals("piano", StreakMath.key("Piano"))
        assertEquals("minutes", StreakMath.unit("دقيقة"))
        assertEquals(null, StreakMath.unit(""))
    }

    @Test fun wording() {
        assertEquals("المشي: 5 أيام ورا بعض · النهارده 30 من 60 دقيقة · أحسن رقم 12", StreakMath.line(StreakState(walk, 5, 12, 30.0)))
        assertEquals("المشي: يوم واحد · النهارده تم ✓", StreakMath.line(StreakState(walk, 1, 1, 60.0)))
    }
}
