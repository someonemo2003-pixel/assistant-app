package com.myassistant.app.ui.cycles

import com.myassistant.app.cycles.Cycle
import com.myassistant.app.cycles.CycleEvent
import com.myassistant.app.cycles.CycleEventKind
import com.myassistant.app.cycles.CycleInfo
import com.myassistant.app.cycles.CycleKind
import com.myassistant.app.cycles.CycleMath
import com.myassistant.app.cycles.CycleRule
import com.myassistant.app.cycles.CycleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId

class CyclesRulesTest {
    private val zone = ZoneId.of("Africa/Cairo")
    private val today = 20_824L // Wednesday 6/1/2027
    private val noon = CycleMath.time(today, 12 * 60, zone)
    private val new = CycleDraft(title = "أسقي الزرع", start = today)

    private fun info(id: Long, every: Int, vararg doneAgo: Int, grace: Int = 1): CycleInfo {
        val r = CycleRule(CycleKind.DAYS, every, start = today - (doneAgo.firstOrNull() ?: 0), grace = grace)
        val e = doneAgo.mapIndexed { i, ago -> CycleEvent(i + 1L, today - ago, CycleEventKind.DONE, null, i + 1L) }
        return CycleInfo(Cycle(id, "x$id", remindAt = 1200), listOf(r), e, CycleMath.state(listOf(r), e, today))
    }

    @Test fun theNameAndTheRepeatAreEnough() {
        val (cycle, d) = CyclesRules.check(new, today)
        assertNotNull(cycle); assertEquals(1200, cycle!!.remindAt); assertNull(cycle.target); assertNull(d.titleError)
        val r = CyclesRules.rule(new, today)!!
        assertEquals(CycleKind.DAYS, r.kind); assertEquals(3, r.every); assertEquals(1, r.grace); assertFalse(r.fixed)
    }

    @Test fun saysWhatIsWrong() {
        val (none, d) = CyclesRules.check(new.copy(title = " ", every = "0", target = "-1"), today)
        assertNull(none); assertNotNull(d.titleError); assertNotNull(d.everyError); assertNotNull(d.targetError)
        assertNotNull(CyclesRules.check(new.copy(unit = CycleUnit.WEEKDAYS), today).second.everyError)
        assertNull(CyclesRules.rule(new.copy(every = "99999999999"), today))
        assertNotNull(CyclesRules.check(new.copy(every = "٣"), today).first) // Arabic digits
    }

    @Test fun previewShowsTheNextThreeAndTheFirstReminder() {
        val d = CyclesRules.fill(new, null, noon, zone)
        assertEquals(listOf(today, today + 3, today + 6).map { CycleMath.dayText(it, today) }, d.preview)
        assertEquals(CycleMath.momentText(CycleMath.time(today, 1200, zone), noon, zone), d.firstReminder)
        assertEquals(2, d.maxGrace); assertNull(d.moved)
        assertNull(CyclesRules.fill(new.copy(remindOn = false), null, noon, zone).firstReminder)
        assertTrue(CyclesRules.fill(new.copy(every = ""), null, noon, zone).preview.isEmpty())
    }

    @Test fun graceFollowsTheRepeat() {
        assertEquals(0, CyclesRules.fill(new.copy(every = "1"), null, noon, zone).shownGrace)
        assertEquals(1, CyclesRules.fill(new.copy(every = "2", grace = 5), null, noon, zone).shownGrace)
        assertEquals(6, CyclesRules.fill(new.copy(unit = CycleUnit.WEEK, every = "1", grace = 7), null, noon, zone).shownGrace)
    }

    @Test fun weekdaysStartOnOneOfThem() {
        val r = CyclesRules.rule(new.copy(unit = CycleUnit.WEEKDAYS, weekdays = setOf(DayOfWeek.FRIDAY)), today)!!
        assertEquals(today + 2, r.start)
    }

    @Test fun addsAndTakesOffADayItMustBeDoneOn() {
        val i = info(1, 3, 1) // done on Tuesday: due on Friday anyway
        val j = info(2, 3, 0) // done today, Wednesday: due on Saturday
        for ((x, due) in listOf(i to today + 2, j to today + 2)) {
            val opened = CyclesRules.draft(x)
            val d = opened.copy(must = setOf(DayOfWeek.FRIDAY), mustAt = 540)
            val rule = CyclesRules.changedRule(d, opened, x)!!
            val after = CycleMath.state(x.rules + rule.copy(at = 99), x.events, today)
            assertEquals(due, after.due); assertEquals(x.state.count, after.count)
            assertEquals(CycleMath.dayText(due, today), CyclesRules.fill(d, x, noon, zone, opened).startText)
            assertEquals(540, CyclesRules.check(d, today).first!!.mustAt)
            val y = x.copy(rules = x.rules + rule.copy(at = 99, id = 2), state = after)
            assertNull(CyclesRules.changedRule(CyclesRules.draft(y).copy(title = "ص"), CyclesRules.draft(y), y))
            val off = CyclesRules.changedRule(CyclesRules.draft(y).copy(must = emptySet()), CyclesRules.draft(y), y)!!
            assertEquals(x.state.due, CycleMath.state(y.rules + off.copy(at = 100, id = 3), y.events, today).due)
        }
        // Thursday passed and today is Friday, its last chance: the card says the time the notification really comes.
        val r = CycleRule(CycleKind.DAYS, 3, start = today - 2, grace = 1, must = setOf(DayOfWeek.FRIDAY))
        val e = listOf(CycleEvent(1, today - 2, CycleEventKind.DONE, null, 1))
        val late = CycleInfo(Cycle(3, "x", remindAt = 1200, mustAt = 540), listOf(r), e, CycleMath.state(listOf(r), e, today + 2))
        assertEquals(CycleStatus.GRACE, late.state.status); assertEquals(CycleMath.clock(540), CyclesRules.item(late, noon, zone).remindAt)
        // Standing dates have no use for one.
        val fixed = new.copy(must = setOf(DayOfWeek.FRIDAY), mustAt = 540, fixed = true)
        assertTrue(CyclesRules.rule(fixed, today)!!.must.isEmpty()); assertNull(CyclesRules.check(fixed, today).first!!.mustAt)
    }

    @Test fun editingOnlyTheNameTouchesNoSchedule() {
        val i = info(1, 3, 1)
        val d = CyclesRules.draft(i)
        fun CyclesRules.changedRule(edited: CycleDraft, i: CycleInfo) = changedRule(edited, d, i)
        assertNull(CyclesRules.changedRule(d.copy(title = "اسم تاني", remindAt = 600, target = "10"), i))
        assertNotNull(CyclesRules.changedRule(d.copy(every = "4"), i))
        assertNotNull(CyclesRules.changedRule(d.copy(start = d.start + 1), i))
        assertNotNull(CyclesRules.changedRule(d.copy(grace = 0), i))
        assertNotNull(CyclesRules.fill(d.copy(start = d.start + 1), i, noon, zone).moved)
        assertNull(CyclesRules.fill(d, i, noon, zone).moved)
    }

    @Test fun doneFromTheNotificationWhileEditing() {
        val opened = CyclesRules.draft(info(1, 3, 3)) // due today
        val after = info(1, 3, 3, 0) // done meanwhile
        assertNull(CyclesRules.changedRule(opened.copy(title = "اسم تاني"), opened, after))
        assertEquals(today + 3, CyclesRules.changedRule(opened.copy(grace = 0), opened, after)!!.start)
    }

    @Test fun theOpenEditorFollowsWhatWasDoneMeanwhile() {
        val opened = CyclesRules.draft(info(1, 3, 3))
        val typed = CyclesRules.fill(opened.copy(every = "4"), info(1, 3, 3), noon, zone, opened)
        assertEquals("النهارده", typed.startText)
        val after = info(1, 3, 3, 0)
        val again = CyclesRules.fill(typed, after, noon, zone, opened)
        assertEquals("4", again.every)
        assertEquals(CycleMath.dayText(CyclesRules.changedRule(again, opened, after)!!.start, today), again.startText)
    }

    @Test fun aNewGraceKeepsTheEndOfTheMonth() {
        val jan31 = java.time.LocalDate.of(2027, 1, 31).toEpochDay()
        val r = CycleRule(CycleKind.MONTHS, 1, fixed = true, start = jan31, grace = 1)
        val done = listOf(CycleEvent(1, jan31, CycleEventKind.DONE))
        val now = jan31 + 5
        val i = CycleInfo(Cycle(1, "x"), listOf(r), done, CycleMath.state(listOf(r), done, now))
        val opened = CyclesRules.draft(i)
        val changed = CyclesRules.changedRule(opened.copy(grace = 3), opened, i)!!.copy(from = now, at = 9)
        val s = CycleMath.state(listOf(r, changed), done, now)
        assertEquals(i.state.due, s.due); assertEquals(3, s.rule.grace); assertEquals(1, s.count)
        assertEquals(java.time.LocalDate.of(2027, 3, 31).toEpochDay(), CycleMath.next(s.rule, s.due))
        assertEquals(CycleMath.dayText(java.time.LocalDate.of(2027, 3, 31).toEpochDay(), now),
            CyclesRules.fill(opened.copy(grace = 3), i, CycleMath.time(now, 720, zone), zone).preview[1])
    }

    @Test fun weeksComeBackAsWeeks() {
        val d = CyclesRules.draft(info(1, 14, 0))
        assertEquals(CycleUnit.WEEK, d.unit); assertEquals("2", d.every)
    }

    @Test fun whatNeedsTheUserComesFirst() {
        val items = listOf(info(1, 9, 0), info(2, 3, 8), info(3, 3, 3), info(4, 5, 2), info(5, 3, 4), info(6, 6, 9, grace = 5)).map { CyclesRules.item(it, noon, zone) }
        val sorted = CyclesRules.order(items)
        assertEquals(listOf(CycleStatus.GRACE, CycleStatus.GRACE, CycleStatus.DUE, CycleStatus.BROKEN, CycleStatus.UPCOMING, CycleStatus.DONE_TODAY), sorted.map { it.status })
        assertEquals(listOf(5L, 6L), sorted.take(2).map { it.id }) // the one that ends today is first
    }

    @Test fun earlyAndUndo() {
        val upcoming = CyclesRules.item(info(1, 5, 2), noon, zone)
        assertTrue(upcoming.early); assertTrue(upcoming.canDo); assertNull(upcoming.undoId)
        val done = CyclesRules.item(info(1, 5, 5, 0), noon, zone)
        assertFalse(done.canDo); assertEquals(2L, done.undoId)
        assertTrue(CyclesRules.earlyEffect(info(1, 5, 2)).startsWith("العدد كان 1 وهيبقى 2"))
    }

    @Test fun aBrokenOneAheadOfItsDateIsStillEarly() {
        val c = CyclesRules.item(info(2, 3, 8), noon, zone)
        assertEquals(CycleStatus.BROKEN, c.status); assertTrue(c.restart); assertTrue(c.early)
    }

    @Test fun thePreviewIsWhatSavingDoes() {
        val i = info(1, 3, 7, 4) // due yesterday, in its one day of grace
        assertEquals(CycleStatus.GRACE, i.state.status)
        val opened = CyclesRules.draft(i)
        val d = opened.copy(grace = 0)
        val saved = CycleMath.state(i.rules + CyclesRules.changedRule(d, opened, i)!!.copy(from = today, at = 99), i.events, today)
        val shown = CyclesRules.fill(d, i, noon, zone)
        assertEquals(today + 2, saved.due); assertEquals(0, saved.count)
        assertEquals(CycleMath.dayText(saved.due, today), shown.startText); assertEquals(shown.startText, shown.preview.first())
        assertTrue(shown.moved!!.contains("هتقف"))
    }

    @Test fun theRecordShowsWhatWasMissed() {
        val c = CyclesRules.item(info(2, 3, 8), noon, zone)
        assertEquals(listOf(CycleRecordKind.MISSED, CycleRecordKind.MISSED, CycleRecordKind.DONE), c.history.map { it.kind })
        assertFalse(c.history.first().editable)
    }

    @Test fun afterMidnightThePreviewShowsTheRealDate() {
        val d = CyclesRules.fill(new.copy(remindAt = 60), null, noon, zone)
        assertTrue(d.firstReminder!!.contains("بكرة")) // 1 AM of the night after today
    }

    @Test fun samplesCoverEveryStatus() {
        assertEquals(CycleStatus.entries.toSet(), CyclesSamples.items.map { it.status }.toSet())
        assertTrue(CyclesSamples.states.values.all { s -> s.openId == null || s.open != null })
    }
}
