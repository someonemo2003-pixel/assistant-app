package com.myassistant.app.cycles

import com.myassistant.app.bench.World
import com.myassistant.app.reminders.AddReminderTool
import com.myassistant.app.tools.Outcome
import com.myassistant.app.tools.Tool
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek

/** The chat's Streaks tools on a real SQLite, with made-up streaks. */
class CycleToolsTest {
    private val ctx = World().tc
    private val today = CycleMath.today()
    private fun all() = Cycles.all(ctx.app)
    private fun one() = all().single()
    private fun run(t: Tool, vararg args: Pair<String, Any>) = runBlocking { t.execute(JSONObject(args.toMap()), ctx) }
    private fun save(vararg args: Pair<String, Any>) = run(CycleSaveTool(), *args)
    private fun mark(streak: String, action: String, vararg args: Pair<String, Any>) = run(CycleMarkTool(), "streak" to streak, "action" to action, *args)
    private fun plants() = save("title" to "أسقي الزرع", "every" to 3, "unit" to "day")

    @Before @After fun empty() = all().forEach { Cycles.delete(ctx.app, it.cycle.id) }

    @Test fun addsWithTheUsualValues() {
        val said = plants()
        assertEquals(Outcome.DONE, Outcome.of(said))
        val c = one()
        assertEquals("أسقي الزرع", c.cycle.title); assertEquals(20 * 60, c.cycle.remindAt)
        assertEquals(3, c.state.rule.every); assertFalse(c.state.rule.fixed); assertEquals(1, c.state.rule.grace); assertEquals(today, c.state.due)
        assertTrue(said, "كل 3 أيام" in said && "8:00 م" in said)
    }

    @Test fun addsOtherRhythms() {
        save("title" to "جيم", "weekdays" to "السبت والأربع", "remind_at" to "07:30")
        assertEquals(setOf(DayOfWeek.SATURDAY, DayOfWeek.WEDNESDAY), one().state.rule.weekdays); assertEquals(450, one().cycle.remindAt)
        empty()
        save("title" to "الملايات", "every" to 2, "unit" to "week", "dates" to "fixed", "remind_at" to "off", "target" to 10)
        assertEquals(14, one().state.rule.every); assertTrue(one().state.rule.fixed); assertNull(one().cycle.remindAt); assertEquals(10, one().cycle.target)
        empty()
        save("title" to "قراية", "every" to 1)
        assertEquals(1, one().state.rule.every); assertEquals(0, one().state.rule.grace)
    }

    @Test fun savesNothingItCannotRead() {
        for (bad in listOf(
            save("title" to "أسقي الزرع"), save("every" to 3), save("title" to "أسقي", "every" to 0), save("title" to "أسقي", "every" to 3, "unit" to "year"),
            save("title" to "أسقي", "weekdays" to "كل شوية"), save("title" to "أسقي", "every" to 3, "remind_at" to "25:00"),
            save("title" to "أسقي", "every" to 3, "start" to "2020-01-01"), save("title" to "أسقي", "every" to 60, "unit" to "week"),
        )) assertEquals(bad, Outcome.FAILED, Outcome.of(bad))
        assertTrue(all().isEmpty())
    }

    @Test fun saidTwiceIsStillOneStreak() {
        plants()
        assertEquals(Outcome.FAILED, Outcome.of(plants()))
        assertEquals(1, all().size)
    }

    @Test fun changesOnlyWhatWasAsked() {
        plants(); mark("الزرع", "done")
        val before = one()
        save("streak" to "أسقي الزرع", "remind_at" to "21:00")
        assertEquals(1260, one().cycle.remindAt); assertEquals(1, one().rules.size); assertEquals(before.state.due, one().state.due)
        save("streak" to "أسقي الزرع", "every" to 5)
        assertEquals(5, one().state.rule.every); assertEquals(1, one().state.count); assertEquals("أسقي الزرع", one().cycle.title)
        assertEquals(Outcome.FAILED, Outcome.of(save("streak" to "أسقي الزرع")))
        assertEquals(Outcome.FAILED, Outcome.of(save("streak" to "الجيم", "every" to 2)))
    }

    @Test fun asksBeforeAChangeThatEndsTheRun() {
        plants(); mark("أسقي الزرع", "done", "day" to CycleTalk.date(today - 4))
        assertEquals(CycleStatus.GRACE, one().state.status); assertEquals(1, one().state.count)
        assertEquals(Outcome.OPEN, Outcome.of(save("streak" to "أسقي الزرع", "grace" to 0)))
        assertEquals(1, one().rules.size)
        save("streak" to "أسقي الزرع", "grace" to 0, "end_run" to "yes")
        assertEquals(0, one().state.count)
    }

    @Test fun recordsTodayOnceAndTakesItBack() {
        plants()
        assertTrue(mark("أسقي الزرع", "done").startsWith("Recorded."))
        assertTrue(mark("أسقي الزرع", "done").startsWith("Already recorded"))
        assertEquals(1, one().state.total); assertEquals(today + 3, one().state.due)
        mark("أسقي الزرع", "undo")
        assertEquals(0, one().state.total); assertEquals(today, one().state.due)
        assertEquals(Outcome.OPEN, Outcome.of(mark("أسقي الزرع", "undo")))
    }

    @Test fun recordsAForgottenDay() {
        plants()
        assertTrue(mark("أسقي الزرع", "done", "day" to "yesterday").startsWith("Recorded for"))
        assertEquals(today - 1, one().state.lastDone); assertEquals(today + 2, one().state.due)
        assertTrue(mark("أسقي الزرع", "done", "day" to "امبارح").startsWith("Already"))
        assertEquals(Outcome.FAILED, Outcome.of(mark("أسقي الزرع", "done", "day" to "tomorrow")))
        assertEquals(1, one().state.total)
    }

    /** Ahead of its date: the user hears what it changes first. */
    @Test fun asksBeforeRecordingAhead() {
        plants(); mark("أسقي الزرع", "done", "day" to "yesterday")
        val asked = mark("أسقي الزرع", "done")
        assertEquals(asked, Outcome.OPEN, Outcome.of(asked)); assertEquals(1, one().state.total)
        assertEquals(Outcome.OPEN, Outcome.of(mark("أسقي الزرع", "done", "ahead_of" to "yes")))
        val due = CycleTalk.date(one().state.due)
        assertTrue(due in asked)
        mark("أسقي الزرع", "done", "ahead_of" to due)
        assertEquals(2, one().state.total); assertEquals(today + 3, one().state.due)
    }

    @Test fun addsADayItMustBeDoneOn() {
        val said = save("title" to "الاستحمام", "every" to 3, "unit" to "day", "must_days" to "الجمعة", "must_remind_at" to "09:00")
        assertTrue(said, "كل 3 أيام، ولازم الجمعة" in said && "9:00 ص" in said)
        assertEquals(setOf(DayOfWeek.FRIDAY), one().state.rule.must); assertEquals(540, one().cycle.mustAt)
        save("streak" to "الاستحمام", "remind_at" to "21:00")
        assertEquals(setOf(DayOfWeek.FRIDAY), one().state.rule.must); assertEquals(540, one().cycle.mustAt)
        save("streak" to "الاستحمام", "must_days" to "none")
        assertTrue(one().state.rule.must.isEmpty()); assertNull(one().cycle.mustAt)
        save("streak" to "الاستحمام", "must_days" to "fri")
        assertEquals(setOf(DayOfWeek.FRIDAY), one().state.rule.must); assertEquals(3, one().state.rule.every)
        save("streak" to "الاستحمام", "every" to 2, "unit" to "week", "must_days" to "الاتنين والخميس")
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), one().state.rule.must); assertEquals(14, one().state.rule.every)
        for (bad in listOf(
            save("title" to "جيم", "weekdays" to "sat", "must_days" to "fri"), save("title" to "جيم", "every" to 3, "dates" to "fixed", "must_days" to "fri"),
            save("title" to "جيم", "every" to 3, "must_days" to "كل شوية"), save("title" to "جيم", "every" to 3, "must_remind_at" to "09:00"),
            save("title" to "جيم", "every" to 3, "must_days" to "fri", "remind_at" to "off", "must_remind_at" to "09:00"),
        )) assertEquals(bad, Outcome.FAILED, Outcome.of(bad))
        assertEquals(1, all().size)
    }

    @Test fun pausesAndGoesOnButNeverSkips() {
        plants()
        assertEquals(Outcome.FAILED, Outcome.of(mark("أسقي الزرع", "skip"))); assertTrue(one().events.isEmpty())
        mark("أسقي الزرع", "pause")
        assertTrue(one().state.paused); assertEquals(Outcome.FAILED, Outcome.of(mark("أسقي الزرع", "done")))
        mark("أسقي الزرع", "resume", "day" to "tomorrow")
        assertFalse(one().state.paused); assertEquals(today + 1, one().state.due)
    }

    @Test fun neverGuessesWhichOne() {
        plants(); save("title" to "أسقي زرع المكتب", "every" to 2); save("title" to "أمشي الكلب", "every" to 1)
        assertEquals(Outcome.OPEN, Outcome.of(mark("زرع", "done")))
        assertEquals(Outcome.OPEN, Outcome.of(mark("مشي", "done"))) // like "أمشي", so it asks
        assertEquals(0, all().sumOf { it.state.total })
        mark("#${all().first { "المكتب" in it.cycle.title }.cycle.id}", "done")
        assertEquals("أسقي زرع المكتب", all().single { it.state.total == 1 }.cycle.title)
    }

    @Test fun deletesOnlyTheNameTheUserRead() {
        val t = CycleDeleteTool()
        assertTrue(t.requiresConfirmation); assertTrue("أسقي الزرع" in t.describe(JSONObject().put("title", "أسقي الزرع")))
        plants()
        run(t, "title" to "الزرع"); run(t, "title" to "#${one().cycle.id}")
        assertEquals(1, all().size)
        run(t, "title" to "أسقي الزرع")
        assertTrue(all().isEmpty())
    }

    @Test fun answersWhenItWasLastDone() {
        assertTrue("مفيش ستريكات" in run(CycleListTool()))
        save("title" to "أسقي الزرع", "every" to 3, "notes" to "سر صغير"); mark("أسقي الزرع", "done", "day" to "yesterday")
        assertTrue("آخر مرة امبارح" in run(CycleListTool())); assertFalse("سر صغير" in run(CycleListTool()))
        assertTrue("اتعملت" in run(CycleListTool(), "streak" to "الزرع"))
        val line = CycleTalk.contextLine(all())!!
        assertTrue("أسقي الزرع" in line); assertFalse("سر صغير" in line)
    }

    @Test fun knowsWhatAMessageIsAbout() {
        for (t in listOf("ستريكس", "فكرني أسقي الزرع كل 3 أيام", "كل ٣ ايام", "كل يومين", "كل سبت وأربع", "every 3 days")) assertTrue(t, CycleTalk.mentions(t))
        for (t in listOf("فكرني بكرة الساعة 5", "كل يوم", "كلمت أحمد", "كل الناس")) assertFalse(t, CycleTalk.mentions(t))
        for (t in listOf("عاوز عادة يومية قراية 5 صفحات", "عاداتي", "وريني العادات")) assertTrue(t, CycleTalk.mentionsHabit(t))
        for (t in listOf("عادي", "إعادة تشغيل", "ستريك")) assertFalse(t, CycleTalk.mentionsHabit(t))
        val titles = listOf("أسقي الزرع", "المشي")
        for (t in listOf("سقيت الزرع", "مشيت ساعة", "آخر مرة سقيت إمتى")) assertTrue(t, CycleTalk.named(t, titles))
        for (t in listOf("ذاكرت ساعتين", "صباح الخير", "افتح الكاميرا")) assertFalse(t, CycleTalk.named(t, titles))
    }

    /** It used to be saved as a reminder that comes once. */
    @Test fun aReminderCannotRepeatEveryThreeDays() {
        val said = run(AddReminderTool(), "text" to "أسقي الزرع", "at" to "2099-01-01 10:00", "repeat" to "every 3 days")
        assertEquals(Outcome.OPEN, Outcome.of(said))
        // The model's other ways to say "once" are taken as that: only a one-time reminder minds a past time.
        for (r in listOf("once", "no", "")) assertEquals("That time is in the past", run(AddReminderTool(), "text" to "أسقي الزرع", "at" to "2020-01-01 10:00", "repeat" to r))
    }
}
