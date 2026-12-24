package com.myassistant.app.cycles

import com.myassistant.app.cycles.CycleEventKind.DONE
import com.myassistant.app.cycles.CycleEventKind.PAUSE
import com.myassistant.app.cycles.CycleEventKind.RESUME
import com.myassistant.app.cycles.CycleEventKind.SKIP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class CycleMathTest {
    private val cairo = ZoneId.of("Africa/Cairo")
    private fun day(s: String) = LocalDate.parse(s).toEpochDay()
    private fun at(s: String) = LocalDateTime.parse(s).atZone(cairo).toInstant().toEpochMilli()

    /** Day 1 of the plan's example is 1 January 2027 (a Friday). */
    private fun d(n: Int) = day("2027-01-01") + n - 1
    private val every3 = CycleRule(CycleKind.DAYS, 3, start = d(1), grace = 1)
    private val fixed3 = every3.copy(fixed = true)
    private var ids = 0L
    private fun e(kind: CycleEventKind, n: Int, due: Int? = null) = (++ids).let { CycleEvent(it, d(n), kind, due?.let(::d), it) }
    private fun state(r: CycleRule, today: Int, vararg e: CycleEvent) = CycleMath.state(listOf(r), e.toList(), d(today))

    // ---------- every N, counted from the last time ----------

    @Test fun nextDateCountsFromTheLastTimeDone() {
        val one = state(every3, 1, e(DONE, 1))
        assertEquals(d(4), one.due); assertEquals(1, one.count); assertEquals(CycleStatus.DONE_TODAY, one.status)
        val late = state(every3, 5, e(DONE, 1), e(DONE, 5))
        assertEquals(2, late.count); assertEquals(d(8), late.due)
    }

    @Test fun graceThenBroken() {
        val done = arrayOf(e(DONE, 1), e(DONE, 5))
        assertEquals(CycleStatus.UPCOMING, state(every3, 7, *done).status)
        assertEquals(CycleStatus.DUE, state(every3, 8, *done).status)
        val grace = state(every3, 9, *done)
        assertEquals(CycleStatus.GRACE, grace.status); assertTrue(grace.lastChance); assertEquals(2, grace.count)
        val broken = state(every3, 10, *done)
        assertEquals(CycleStatus.BROKEN, broken.status)
        assertEquals(0, broken.count); assertEquals(2, broken.best); assertEquals(d(11), broken.due) // keeps its rhythm
        val again = state(every3, 10, *done, e(DONE, 10))
        assertEquals(1, again.count); assertEquals(2, again.best); assertEquals(d(13), again.due); assertEquals(3, again.total)
    }

    @Test fun brokenAndDueAgainStartsANewRun() {
        val s = state(every3, 11, e(DONE, 1), e(DONE, 5))
        assertEquals(CycleStatus.DUE, s.status); assertTrue(s.restart)
    }

    @Test fun doneEarlyMovesTheNextDate() {
        val s = state(every3, 2, e(DONE, 1), e(DONE, 2))
        assertEquals(2, s.count); assertEquals(d(5), s.due)
    }

    @Test fun onlyOnceADay() {
        assertFalse(state(every3, 1, e(DONE, 1)).canDo)
        assertTrue(state(every3, 2, e(DONE, 1)).canDo)
    }

    @Test fun daily() {
        val r = CycleRule(CycleKind.DAYS, 1, start = d(1))
        assertEquals(3, state(r, 3, e(DONE, 1), e(DONE, 2), e(DONE, 3)).count)
        assertEquals(2, state(r, 3, e(DONE, 1), e(DONE, 2)).count) // today isn't over
        assertEquals(0, state(r, 4, e(DONE, 1), e(DONE, 2)).count)
    }

    @Test fun neverDoneIsNotCountedAndDoesNotCrashAfterYears() {
        val s = state(CycleRule(CycleKind.DAYS, 1, start = d(1)), 4000)
        assertEquals(0, s.count); assertEquals(0, s.best); assertEquals(d(4000), s.due)
        assertTrue(s.marks.size <= 60)
    }

    @Test fun startInTheFuture() {
        val s = state(every3.copy(start = d(10), from = d(1)), 1)
        assertEquals(CycleStatus.UPCOMING, s.status); assertEquals(d(10), s.due); assertFalse(s.restart)
    }

    // ---------- standing dates ----------

    @Test fun fixedDatesDoNotMoveWhenLate() {
        val s = state(fixed3, 5, e(DONE, 1), e(DONE, 5))
        assertEquals(2, s.count); assertEquals(d(7), s.due)
    }

    @Test fun fixedDoneEarlyCountsForOneDateOnly() {
        val early = state(fixed3, 2, e(DONE, 1), e(DONE, 2))
        assertEquals(2, early.count); assertEquals(d(7), early.due); assertFalse(early.canDo)
        val twice = state(fixed3, 3, e(DONE, 1), e(DONE, 2), e(DONE, 3))
        assertEquals(2, twice.count); assertEquals(d(7), twice.due); assertEquals(3, twice.total)
        assertTrue(state(fixed3, 5, e(DONE, 1), e(DONE, 2)).canDo)
    }

    @Test fun anExtraTimeIsForNoDate() {
        val events = listOf(e(DONE, 1), e(DONE, 2), e(DONE, 3))
        val dues = CycleMath.run(listOf(fixed3), events, d(3)).dues
        assertEquals(listOf(d(1), d(4), null), events.map { dues[it.id] })
    }

    @Test fun chosenWeekdays() {
        val r = CycleRule(CycleKind.WEEKDAYS, weekdays = setOf(DayOfWeek.SATURDAY, DayOfWeek.TUESDAY), start = d(1), grace = 1)
        assertEquals(listOf(d(2), d(5), d(9)), CycleMath.preview(r)) // Sat 2, Tue 5, Sat 9
        val s = state(r, 6, e(DONE, 2), e(DONE, 6))
        assertEquals(2, s.count); assertEquals(d(9), s.due)
        assertEquals(0, state(r, 7, e(DONE, 2)).count)
    }

    @Test fun monthsFromThe31st() {
        val r = CycleRule(CycleKind.MONTHS, 1, fixed = true, start = day("2027-01-31"))
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30").map(::day), CycleMath.preview(r, 4))
        val moving = r.copy(fixed = false)
        assertEquals(day("2027-03-05"), CycleMath.next(moving, day("2027-02-05")))
        assertEquals(day("2028-02-29"), CycleMath.next(moving, day("2028-01-31")))
    }

    @Test fun graceIsAlwaysOverBeforeTheNextDate() {
        assertEquals(0, CycleMath.maxGrace(CycleKind.DAYS, 1, emptySet()))
        assertEquals(2, CycleMath.maxGrace(CycleKind.DAYS, 3, emptySet()))
        assertEquals(7, CycleMath.maxGrace(CycleKind.DAYS, 30, emptySet()))
        assertEquals(7, CycleMath.maxGrace(CycleKind.MONTHS, 1, emptySet()))
        assertEquals(6, CycleMath.maxGrace(CycleKind.WEEKDAYS, 1, setOf(DayOfWeek.FRIDAY)))
        assertEquals(0, CycleMath.maxGrace(CycleKind.WEEKDAYS, 1, setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.THURSDAY)))
        assertEquals(0, CycleMath.maxGrace(CycleKind.WEEKDAYS, 1, setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY))) // across the week's end
        assertEquals(2, CycleMath.maxGrace(CycleKind.WEEKDAYS, 1, setOf(DayOfWeek.SATURDAY, DayOfWeek.TUESDAY)))
    }

    // ---------- skip, pause, edits ----------

    @Test fun skipKeepsTheRunWithoutAddingToIt() {
        val s = state(every3, 4, e(DONE, 1), e(SKIP, 4))
        assertEquals(1, s.count); assertEquals(d(7), s.due)
        assertEquals(listOf(MarkResult.DONE, MarkResult.SKIPPED), s.marks.map { it.result })
        assertEquals(2, state(every3, 7, e(DONE, 1), e(SKIP, 4), e(DONE, 7)).count)
    }

    @Test fun nothingIsMissedWhilePaused() {
        val s = state(every3, 60, e(DONE, 1), e(PAUSE, 3))
        assertEquals(CycleStatus.PAUSED, s.status); assertEquals(1, s.count); assertFalse(s.canDo)
        val back = state(every3, 62, e(DONE, 1), e(PAUSE, 3), e(RESUME, 60, 62))
        assertEquals(d(62), back.due); assertEquals(CycleStatus.DUE, back.status)
        assertEquals(2, state(every3, 62, e(DONE, 1), e(PAUSE, 3), e(RESUME, 60, 62), e(DONE, 62)).count)
    }

    @Test fun pausingAfterAMissDoesNotSaveTheRun() {
        assertEquals(0, state(every3, 7, e(DONE, 1), e(PAUSE, 6)).count)
    }

    @Test fun resumedStandingDatesStayOnTheirDays() {
        val s = state(fixed3, 60, e(DONE, 1), e(PAUSE, 3), e(RESUME, 60, 60))
        assertEquals(0, (s.due - d(1)) % 3); assertTrue(s.due >= d(60))
    }

    @Test fun aStandingDateSettledEarlyDoesNotComeBackAfterAPause() {
        val early = arrayOf(e(DONE, 1), e(DONE, 2), e(PAUSE, 3)) // day 2 was for day 4
        val paused = state(fixed3, 3, *early)
        assertEquals(d(5), CycleMath.earliest(paused))
        val back = state(fixed3, 3, *early, e(RESUME, 3, 3))
        assertEquals(d(7), back.due); assertEquals(2, back.count); assertFalse(back.canDo)
        assertEquals(CycleMath.first(fixed3, CycleMath.earliest(paused)), back.due) // what the question showed
        val skipped = state(fixed3, 3, e(DONE, 1), e(SKIP, 2), e(PAUSE, 3), e(RESUME, 3, 3))
        assertEquals(d(7), skipped.due)
    }

    @Test fun aNewScheduleLeavesThePastAlone() {
        val events = listOf(e(DONE, 1), e(DONE, 4), e(DONE, 7))
        // On day 8 it becomes every 10 days. Under that rule alone the first three would look the same or worse.
        val daily = CycleRule(CycleKind.DAYS, 1, start = d(9), from = d(8), at = 100)
        val s = CycleMath.state(listOf(every3, daily), events, d(8))
        assertEquals(3, s.count); assertEquals(d(9), s.due); assertEquals(1, s.rule.every)
        assertEquals(0, CycleMath.state(listOf(every3, daily), events, d(10)).count)
    }

    @Test fun editingOnADayAlreadyDoneKeepsThatDay() {
        val done = listOf(e(DONE, 1)) // at = its id
        val edited = CycleRule(CycleKind.DAYS, 5, fixed = true, start = d(6), from = d(1), at = 1_000_000)
        val s = CycleMath.state(listOf(every3, edited), done, d(1))
        assertEquals(1, s.count); assertEquals(d(6), s.due); assertTrue(s.doneToday)
    }

    @Test fun correctingThePastRecountsEverything() {
        val events = listOf(e(DONE, 1), e(DONE, 7))
        assertEquals(1, CycleMath.state(listOf(every3), events, d(7)).count) // day 4 was missed
        val fixed = CycleEdits.apply(events, CycleEdit.Add(d(4)), d(7))!!
        assertEquals(3, CycleMath.state(listOf(every3), fixed, d(7)).count)
        assertNull(CycleEdits.apply(events, CycleEdit.Add(d(8)), d(7))) // not yet
        assertNull(CycleEdits.apply(events, CycleEdit.Add(d(1)), d(7))) // already there
        assertNull(CycleEdits.apply(events, CycleEdit.Remove(999), d(7)))
    }

    // ---------- reminders ----------

    private val eight = 20 * 60

    @Test fun remindsOnTheDateAndItsGraceThenKeepsTheRhythm() {
        val done = e(DONE, 1)
        fun next(today: Int, now: String) = CycleMath.nextReminder(state(every3, today, done), eight, at(now), cairo)
        assertEquals(at("2027-01-04T20:00"), next(1, "2027-01-01T21:00"))
        assertEquals(at("2027-01-05T20:00"), next(4, "2027-01-04T20:00"))
        assertEquals(at("2027-01-07T20:00"), next(5, "2027-01-05T20:01")) // missed: the next date, not every day
        assertNull(CycleMath.nextReminder(state(every3, 5, done, e(PAUSE, 2)), eight, at("2027-01-05T10:00"), cairo))
    }

    @Test fun aReminderThatCameWhileThePhoneWasOffStillCounts() {
        val s = state(every3, 4, e(DONE, 1))
        assertNull(CycleMath.reminderDue(s, eight, at("2027-01-04T19:59"), cairo))
        assertEquals(at("2027-01-04T20:00"), CycleMath.reminderDue(s, eight, at("2027-01-04T23:00"), cairo))
        assertNull(CycleMath.reminderDue(state(every3, 1, e(DONE, 1)), eight, at("2027-01-01T23:00"), cairo))
    }

    @Test fun afterMidnightBelongsToTheNightBefore() {
        assertEquals(d(4), CycleMath.today(at("2027-01-05T02:59"), cairo))
        assertEquals(d(5), CycleMath.today(at("2027-01-05T03:00"), cairo))
        assertEquals(at("2027-01-05T01:00"), CycleMath.time(d(4), 60, cairo))
        assertEquals(at("2027-01-04T03:00"), CycleMath.time(d(4), 180, cairo))
    }

    // ---------- wording ----------

    @Test fun wording() {
        fun text(kind: CycleKind, n: Int) = CycleMath.repeatText(CycleRule(kind, n, start = d(1)))
        assertEquals("كل يوم", text(CycleKind.DAYS, 1)); assertEquals("كل يومين", text(CycleKind.DAYS, 2))
        assertEquals("كل 3 أيام", text(CycleKind.DAYS, 3)); assertEquals("كل 11 يوم", text(CycleKind.DAYS, 11))
        assertEquals("كل أسبوع", text(CycleKind.DAYS, 7)); assertEquals("كل أسبوعين", text(CycleKind.DAYS, 14))
        assertEquals("كل 6 شهور", text(CycleKind.MONTHS, 6))
        assertEquals("كل السبت والتلات", CycleMath.repeatText(CycleRule(CycleKind.WEEKDAYS, weekdays = setOf(DayOfWeek.TUESDAY, DayOfWeek.SATURDAY), start = d(1))))
        assertEquals("8:00 م", CycleMath.clock(eight)); assertEquals("12:05 ص", CycleMath.clock(5)); assertEquals("12:00 م", CycleMath.clock(720))
        assertEquals("النهارده", CycleMath.dayText(d(1), d(1))); assertEquals("بكرة، السبت 2/1", CycleMath.dayText(d(2), d(1)))
        assertEquals("مرتين ورا بعض", CycleMath.countText(2))
    }
}
