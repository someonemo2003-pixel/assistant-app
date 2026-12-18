package com.myassistant.app.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class RepeatTest {
    private fun at(y: Int, m: Int, d: Int, h: Int = 9) =
        Calendar.getInstance().apply { clear(); set(y, m - 1, d, h, 0, 0) }.timeInMillis

    @Test fun dailyGoesToTomorrow() {
        assertEquals(at(2026, 12, 19), Repeat.next(at(2026, 12, 18), "daily", at(2026, 12, 18, 10)))
    }

    @Test fun dailySkipsDaysAlreadyPassed() {
        // The phone was off for 3 days: the next one is after now, not one of the missed ones.
        assertEquals(at(2026, 12, 22), Repeat.next(at(2026, 12, 18), "daily", at(2026, 12, 21, 12)))
    }

    @Test fun weeklyKeepsTheWeekday() {
        val next = Repeat.next(at(2026, 12, 18), "weekly", at(2026, 12, 18, 10))
        assertEquals(at(2026, 12, 25), next)
    }

    @Test fun monthlyKeepsTheDay() {
        assertEquals(at(2027, 1, 18), Repeat.next(at(2026, 12, 18), "monthly", at(2026, 12, 20)))
    }

    @Test fun noRepeatStaysPut() {
        val t = at(2026, 12, 18)
        assertEquals(t, Repeat.next(t, "none", t + 1))
    }

    @Test fun alwaysAfterNow() {
        val now = at(2026, 12, 18, 9)
        for (r in listOf("daily", "weekly", "monthly")) assertTrue(r, Repeat.next(now, r, now) > now)
    }
}
