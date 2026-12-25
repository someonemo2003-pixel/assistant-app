package com.myassistant.app.cycles

import com.myassistant.app.bench.FakeContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** The store on a real SQLite, with made-up streaks. */
class CycleStoreTest {
    private val store = CycleStore(FakeContext(File(System.getProperty("java.io.tmpdir"), "cycles-test")))
    private val day = 20_819L
    private var clock = 1_000L
    private fun tick() = ++clock
    private fun plants(grace: Int = 1) = store.add(Cycle(0, " أسقي الزرع ", remindAt = 1200), CycleRule(CycleKind.DAYS, 3, start = day, grace = grace), day, tick())
    private fun token(id: Long, today: Long) = store.get(id, today)!!.token
    private fun done(id: Long, today: Long) = store.settle(token(id, today), CycleEventKind.DONE, today, tick())

    @Test fun keepsWhatWasSaved() {
        val id = store.add(
            Cycle(0, "جيم", "رجل", 1_170, 30), CycleRule(CycleKind.WEEKDAYS, weekdays = setOf(DayOfWeek.SUNDAY, DayOfWeek.WEDNESDAY), start = day, grace = 2), day, tick(),
        )
        val c = store.get(id, day)!!
        assertEquals("جيم", c.cycle.title); assertEquals("رجل", c.cycle.notes); assertEquals(1_170, c.cycle.remindAt); assertEquals(30, c.cycle.target)
        assertEquals(setOf(DayOfWeek.SUNDAY, DayOfWeek.WEDNESDAY), c.state.rule.weekdays); assertEquals(2, c.state.rule.grace)
        assertEquals(1, store.all(day).size)
    }

    @Test fun keepsTheDayItMustBeDoneOn() {
        val r = CycleRule(CycleKind.DAYS, 3, start = day, grace = 1, must = setOf(DayOfWeek.FRIDAY)) // day is a Friday
        val id = store.add(Cycle(0, "الاستحمام", remindAt = 1200, mustAt = 540), r, day, tick())
        assertEquals(setOf(DayOfWeek.FRIDAY), store.get(id, day)!!.state.rule.must); assertEquals(540, store.get(id, day)!!.cycle.mustAt)
        done(id, day); done(id, day + 3); done(id, day + 4)
        assertEquals(CycleOutcome.SAVED, done(id, day + 6)) // Thursday, while Friday is the open date
        val c = store.get(id, day + 6)!!
        assertEquals(day + 7, c.state.due); assertEquals(day + 6, c.events.last().due); assertEquals(4, c.state.count)
        assertEquals(CycleOutcome.STALE, done(id, day + 6)) // a second press
        assertEquals(CycleOutcome.SAVED, done(id, day + 7)); assertEquals(5, store.get(id, day + 7)!!.state.count)
    }

    /** Streaks saved by the version before keep everything, a skipped time included. */
    @Test fun olderStreaksComeThroughTheUpgrade() {
        val s = CycleStore(FakeContext(File(System.getProperty("java.io.tmpdir"), "cycles-old")))
        val db = s.writableDatabase
        for (t in listOf("cycles", "cycle_rules", "cycle_events")) db.execSQL("DROP TABLE $t")
        db.execSQL("CREATE TABLE cycles (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '', remind_at INTEGER, " +
            "target INTEGER, created INTEGER NOT NULL, shown_at INTEGER NOT NULL DEFAULT 0, snooze_at INTEGER, snooze_due INTEGER)")
        db.execSQL("CREATE TABLE cycle_rules (id INTEGER PRIMARY KEY AUTOINCREMENT, cycle_id INTEGER NOT NULL, from_day INTEGER NOT NULL, kind TEXT NOT NULL, " +
            "every INTEGER NOT NULL, weekdays TEXT NOT NULL DEFAULT '', fixed INTEGER NOT NULL, start INTEGER NOT NULL, grace INTEGER NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE cycle_events (id INTEGER PRIMARY KEY AUTOINCREMENT, cycle_id INTEGER NOT NULL, day INTEGER NOT NULL, kind TEXT NOT NULL, due INTEGER, at INTEGER NOT NULL)")
        db.execSQL("INSERT INTO cycles VALUES (7, 'الاستحمام', 'ملاحظة', 1200, 30, 1, 5, NULL, NULL)")
        db.execSQL("INSERT INTO cycle_rules VALUES (3, 7, $day, 'days', 3, '', 0, $day, 1, 1)")
        db.execSQL("INSERT INTO cycle_events VALUES (1, 7, $day, 'done', $day, 2), (2, 7, ${day + 3}, 'skip', ${day + 3}, 3), (3, 7, ${day + 6}, 'done', ${day + 6}, 4)")
        s.onUpgrade(db, 1, 2)
        val c = s.get(7, day + 6)!!
        assertEquals("الاستحمام", c.cycle.title); assertEquals("ملاحظة", c.cycle.notes); assertEquals(1200, c.cycle.remindAt); assertEquals(30, c.cycle.target); assertNull(c.cycle.mustAt)
        assertEquals(2, c.state.count); assertEquals(day + 9, c.state.due); assertEquals(3, c.events.size); assertTrue(c.state.rule.must.isEmpty())
        // And the new rule can be put on it.
        s.update(c.cycle.copy(mustAt = 540), c.state.rule.copy(must = setOf(DayOfWeek.FRIDAY), start = c.state.plain), day + 6, 9_000)
        assertEquals(day + 7, s.get(7, day + 6)!!.state.due); assertEquals(2, s.get(7, day + 6)!!.state.count)
    }

    @Test fun doneRecordsTheRealDayAndTheDateItWasFor() {
        val id = plants()
        assertEquals(CycleOutcome.SAVED, done(id, day))
        assertEquals(CycleOutcome.SAVED, done(id, day + 4)) // a day late
        val c = store.get(id, day + 4)!!
        assertEquals(2, c.state.count); assertEquals(day + 7, c.state.due)
        assertEquals(listOf(day to day, day + 4 to day + 3), c.events.map { it.day to it.due })
    }

    @Test fun anOldOrRepeatedButtonDoesNothing() {
        val id = plants()
        val first = token(id, day)
        assertEquals(CycleOutcome.SAVED, store.settle(first, CycleEventKind.DONE, day, tick()))
        assertEquals(CycleOutcome.STALE, store.settle(first, CycleEventKind.DONE, day, tick()))
        assertEquals(CycleOutcome.STALE, store.settle(first, CycleEventKind.DONE, day + 3, tick()))
        val second = token(id, day + 3)
        store.update(Cycle(id, "أسقي الزرع"), CycleRule(CycleKind.DAYS, 5, start = day + 3), day + 3, tick())
        assertEquals(CycleOutcome.STALE, store.settle(second, CycleEventKind.DONE, day + 3, tick())) // the schedule changed
        store.pause(id, day + 3, tick())
        assertEquals(CycleOutcome.STALE, done(id, day + 3))
        store.delete(id)
        assertEquals(CycleOutcome.GONE, store.settle(first, CycleEventKind.DONE, day, tick()))
        assertNull(store.get(id, day))
    }

    @Test fun thePageAndTheNotificationTogetherCountOnce() {
        val id = plants()
        val t = token(id, day)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val out = pool.invokeAll(List(16) { Callable { synchronized(this) { tick() }.let { now -> store.settleSafely(t, now) } } }).map { it.get() }
            assertEquals(1, out.count { it == CycleOutcome.SAVED })
            assertEquals(1, store.get(id, day)!!.state.total)
        } finally { pool.shutdown() }
    }

    /**
     * Android's database lets one transaction in at a time. The test stand-in shares one connection, so the lock here
     * stands for that: this checks that the second press finds the date settled, not Android's own locking.
     */
    private fun CycleStore.settleSafely(t: CycleToken, now: Long) = synchronized(this) { settle(t, CycleEventKind.DONE, day, now) }

    @Test fun aButtonCarriesItsOwnDate() {
        val id = plants()
        val first = token(id, day)
        done(id, day)
        val second = token(id, day + 3)
        assertFalse(first.key == second.key) // so Android keeps two separate buttons
        assertEquals(first, CycleToken.of(first.key))
        for (bad in listOf("", "1", "1:2", "1:2:x", "1:2:3:4")) assertNull(CycleToken.of(bad))
        assertEquals(CycleOutcome.STALE, store.settle(CycleToken.of(first.key)!!, CycleEventKind.DONE, day + 3, tick()))
        assertEquals(CycleOutcome.SAVED, store.settle(CycleToken.of(second.key)!!, CycleEventKind.DONE, day + 3, tick()))
    }

    @Test fun aNotificationNeverRecordsAheadOfItsDate() {
        val id = plants()
        done(id, day)
        val t = token(id, day + 3) // shown on day 3, then the clock went back a day
        assertEquals(CycleOutcome.STALE, store.settle(t, CycleEventKind.DONE, day + 2, tick(), early = false))
        assertEquals(CycleOutcome.STALE, store.snooze(t, 9_999, day + 2))
        assertEquals(CycleOutcome.SAVED, store.settle(t, CycleEventKind.DONE, day + 3, tick(), early = false))
    }

    @Test fun undoAndCorrectionsRelinkTheRest() {
        val id = plants()
        done(id, day); done(id, day + 3); done(id, day + 6)
        val e = store.get(id, day + 6)!!.events
        assertEquals(CycleOutcome.SAVED, store.correct(id, CycleEdit.Remove(e.last().id), day + 6, tick()))
        assertEquals(CycleStatus.DUE, store.get(id, day + 6)!!.state.status)
        // The middle one was really a day late: the next date moves with it.
        assertEquals(CycleOutcome.SAVED, store.correct(id, CycleEdit.Move(e[1].id, day + 4), day + 6, tick()))
        val moved = store.get(id, day + 6)!!
        assertEquals(2, moved.state.count); assertEquals(day + 7, moved.state.due); assertEquals(day + 3, moved.events[1].due)
        assertEquals(CycleOutcome.STALE, store.correct(id, CycleEdit.Add(day + 4), day + 6, tick()))
        assertEquals(CycleOutcome.SAVED, store.correct(id, CycleEdit.Add(day - 2), day + 6, tick()))
        val added = store.get(id, day + 6)!!
        assertEquals(3, added.state.total)
        assertTrue(added.events.all { it.due != null })
    }

    @Test fun aNewNameKeepsTheScheduleAndTheRecord() {
        val id = plants()
        done(id, day)
        store.update(store.get(id, day)!!.cycle.copy(title = "أروي الزرع", notes = "البلكونة"), null, day, tick())
        val c = store.get(id, day)!!
        assertEquals("أروي الزرع", c.cycle.title); assertEquals(1, c.state.count); assertEquals(1, c.rules.size)
    }

    @Test fun pauseAndResume() {
        val id = plants()
        done(id, day)
        assertEquals(CycleOutcome.SAVED, store.pause(id, day + 1, tick()))
        assertEquals(CycleOutcome.STALE, store.pause(id, day + 1, tick()))
        assertEquals(CycleOutcome.SAVED, store.resume(id, day + 42, day + 40, tick()))
        val c = store.get(id, day + 40)!!
        assertEquals(1, c.state.count); assertEquals(day + 42, c.state.due); assertFalse(c.state.paused)
    }

    @Test fun aNewDateNeverOpensOnADayAlreadyRecorded() {
        val id = plants()
        done(id, day)
        store.update(store.get(id, day)!!.cycle, CycleRule(CycleKind.DAYS, 5, start = day, grace = 1), day, tick())
        assertEquals(day + 1, store.get(id, day)!!.state.due)
        store.pause(id, day, tick()); store.resume(id, day, day, tick())
        assertEquals(day + 1, store.get(id, day)!!.state.due)
    }

    // ---------- reminders ----------

    @Test fun aClockSetBackDoesNotSilenceReminders() {
        val id = plants()
        store.claim(id, CycleMath.time(day + 365, 1200))
        val at = CycleMath.time(day, 1200)
        assertNull(CycleReminders.waiting(store.get(id, day)!!, at))
        store.forgetFuture(at - 1)
        assertEquals(at, CycleReminders.waiting(store.get(id, day)!!, at))
    }

    @Test fun eachReminderIsShownOnce() {
        val id = plants()
        val at = CycleMath.time(day, 1200)
        val c = store.get(id, day)!!
        assertNull(CycleReminders.waiting(c, at - 1))
        assertEquals(at, CycleReminders.waiting(c, at + 60_000))
        assertTrue(store.claim(id, at)); assertFalse(store.claim(id, at))
        assertNull(CycleReminders.waiting(store.get(id, day)!!, at + 60_000))
    }

    @Test fun puttingOffHoldsForThatDateOnly() {
        val id = plants()
        val at = CycleMath.time(day, 1200)
        store.claim(id, at)
        assertEquals(CycleOutcome.SAVED, store.snooze(token(id, day), at + 3_600_000, day))
        val put = store.get(id, day)!!
        assertEquals(at + 3_600_000, CycleReminders.next(put, at + 1)); assertNull(CycleReminders.waiting(put, at + 1))
        assertEquals(at + 3_600_000, CycleReminders.waiting(put, at + 3_600_000))
        done(id, day)
        val after = store.get(id, day)!!
        assertNull(after.cycle.snoozeAt); assertNull(CycleReminders.waiting(after, at + 3_600_000))
        assertEquals(CycleMath.time(day + 3, 1200), CycleReminders.next(after, at + 1))
    }

    @Test fun savingAfterTodaysTimeDoesNotRingAtOnce() {
        val late = CycleMath.time(day, 1200) + 3_600_000
        val id = store.add(Cycle(0, "x", remindAt = 1200), CycleRule(CycleKind.DAYS, 3, start = day, grace = 1), day, late)
        val c = store.get(id, day)!!
        assertNull(CycleReminders.waiting(c, late + 1))
        assertNotNull(CycleReminders.next(c, late))
        assertEquals(CycleMath.time(day + 1, 1200), CycleReminders.next(c, late))
    }
}
