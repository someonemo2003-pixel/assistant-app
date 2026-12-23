package com.myassistant.app.ui.daily

import com.myassistant.app.streaks.StreakMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DailyRulesTest {
    @Test fun amounts() {
        assertEquals(2.5, DailyRules.amount("٢٫٥")!!, 0.0)
        assertEquals(2.5, DailyRules.amount(" 2,5 ")!!, 0.0)
        assertEquals(0.25, DailyRules.amount(".25")!!, 0.0)
        for (s in listOf("", "0", "-3", "abc", "1e5", "NaN", "9999999", "1.2.3")) assertNull(s, DailyRules.amount(s))
    }

    @Test fun anUntouchedNumberComesBackTheSame() {
        for (n in listOf(1.0, 2.25, 0.5, 100.0, 12.125)) assertEquals(n, DailyRules.amount(DailyRules.exact(n))!!, 0.0)
        assertEquals("100", DailyRules.exact(100.0))
    }

    @Test fun times() {
        assertEquals("09:05", DailyRules.time("9:05"))
        assertEquals("21:00", DailyRules.time("٢١:٠٠"))
        for (s in listOf("24:00", "9:60", "9", "")) assertNull(s, DailyRules.time(s))
    }

    @Test fun milestonesOnlyWhenTheRunGrows() {
        assertEquals(7, DailyRules.milestone(6, 7))
        assertEquals(200, DailyRules.milestone(199, 200))
        assertNull(DailyRules.milestone(7, 7))
        assertNull(DailyRules.milestone(8, 7))
        assertNull(DailyRules.milestone(7, 8))
    }

    @Test fun checksAHabit() {
        val (none, blank) = DailyRules.check(DailySheet.EditStreak(null, " ", "0"), emptySet())
        assertNull(none); assertNotNull(blank.titleError); assertNotNull(blank.goalError)

        val (ok, clean) = DailyRules.check(DailySheet.EditStreak(null, "المشي", "٣٠", "minutes", titleError = "x"), emptySet())
        assertEquals("walking", ok!!.habit); assertEquals(30.0, ok.goal, 0.0); assertNull(clean.titleError)

        // "السير" is the same habit as "المشي"
        assertNotNull(DailyRules.check(DailySheet.EditStreak(null, "السير", "1"), setOf("walking")).second.titleError)
        // changing one keeps its key, whatever it's called now
        assertEquals("walking", DailyRules.check(DailySheet.EditStreak("walking", "رياضة", "1"), setOf("walking")).first!!.habit)
    }

    @Test fun prayersStayPrayers() {
        val s = DailyRules.check(DailySheet.EditStreak(null, "الصلاة", "5", "minutes"), emptySet()).first!!
        assertEquals(StreakMath.PRAYERS, s.unit)
        assertNotNull(DailyRules.check(DailySheet.EditStreak(null, "الصلاة", "6"), emptySet()).second.goalError)
        assertNotNull(DailyRules.check(DailySheet.EditStreak(null, "الصلاة", "2.5"), emptySet()).second.goalError)
    }

    @Test fun checksATask() {
        assertNotNull(DailyRules.check(DailySheet.EditTask(null, " ")).titleError)
        assertNotNull(DailyRules.check(DailySheet.EditTask(null, "a".repeat(121))).titleError)
        assertNull(DailyRules.check(DailySheet.EditTask(null, "أجيب عيش", titleError = "x")).titleError)
    }
}
