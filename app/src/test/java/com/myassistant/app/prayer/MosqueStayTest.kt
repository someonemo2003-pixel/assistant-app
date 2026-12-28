package com.myassistant.app.prayer

import com.myassistant.app.places.PlaceTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up walks around a made-up mosque: when a stay starts, how long it counts, and what never counts. */
class MosqueStayTest {
    private val adhan = 1_800_000_000_000L
    private val upAtAdhan = 50_000_000L
    private val lat = 30.0; private val lng = 31.0
    private val mosque = MosqueStay.Known("m:1", "مسجد النور", lat, lng, 60, mosque = true)

    /** [north] = metres north of the mosque, [min] = minutes after the adhan. */
    private fun fix(min: Int, north: Double, accuracy: Float = 20f, speed: Float = 0f, clock: Long = 0) =
        Fix(adhan + min * 60_000L + clock, upAtAdhan + min * 60_000L, lat + north / 111_195.0, lng, accuracy, speed)

    private fun walk(vararg fixes: Fix, known: List<MosqueStay.Known> = listOf(mosque), map: List<MosqueStay.Mapped> = emptyList()): Stay? =
        fixes.fold(null as Stay?) { s, f -> MosqueStay.next(s, f, MosqueStay.spot(f, known, map)) }

    private fun minutes(s: Stay?) = s!!.minutesAfter(adhan)

    @Test fun distanceIsRight() = assertEquals(1000.0, MosqueStay.meters(lat, lng, lat + 1000 / 111_195.0, lng), 1.0)

    @Test fun arrivingBeforeTheAdhanCountsFromTheAdhan() {
        val s = walk(fix(-10, 500.0), fix(-5, 5.0), fix(0, 5.0), fix(5, 10.0))
        assertTrue(s!!.sure)
        assertEquals(5, minutes(s))
        assertEquals(adhan - 5 * 60_000L, s.arriveAt)
        assertEquals("nothing counts before the adhan", 0, minutes(walk(fix(-10, 5.0), fix(-5, 5.0))))
    }

    @Test fun arrivingAfterTheAdhanCountsFromTheFirstReadingInside() {
        assertEquals(0, minutes(walk(fix(0, 500.0), fix(5, 5.0))))
        assertEquals(5, minutes(walk(fix(0, 500.0), fix(5, 5.0), fix(10, 5.0))))
    }

    @Test fun oneJumpIsForgivenAndTwoEndTheStay() {
        val jumped = walk(fix(0, 5.0), fix(5, 400.0))
        assertTrue(jumped!!.missed && jumped.sure)
        assertEquals("time outside isn't counted yet", 0, minutes(jumped))
        assertEquals(10, minutes(walk(fix(0, 5.0), fix(5, 400.0), fix(10, 5.0))))
        assertFalse(walk(fix(0, 5.0), fix(5, 400.0), fix(10, 400.0))?.sure ?: false)
    }

    @Test fun theSameOutsideReadingTwiceIsOneMiss() {
        val out = fix(5, 400.0)
        val s = walk(fix(0, 5.0), out, out.copy(at = out.at + 3))!!
        assertTrue(s.sure && s.missed)
        assertEquals(10, minutes(MosqueStay.next(s, fix(10, 5.0), Spot.Sure("m:1", null))))
    }

    @Test fun aLongSilenceProvesNothing() {
        assertEquals(0, minutes(walk(fix(0, 5.0), fix(30, 5.0))))
        assertEquals(15, minutes(walk(fix(0, 5.0), fix(15, 5.0))))
    }

    @Test fun homeNextToTheMosqueWins() {
        val home = MosqueStay.Known("p:البيت", "البيت", lat + 50 / 111_195.0, lng, 100, mosque = false)
        assertNull(walk(fix(0, 5.0), fix(5, 5.0), fix(10, 5.0), known = listOf(mosque, home)))
        val said = MosqueStay.Known("m:2", null, lat, lng, 60, mosque = false)
        assertNull("the user said it isn't one", walk(fix(0, 5.0), fix(10, 5.0), known = listOf(said), map = listOf(MosqueStay.Mapped(lat, lng, "x"))))
    }

    @Test fun passingByCarOrAVagueReadingDoesNotCount() {
        assertNull(walk(fix(0, 5.0, speed = 9f), fix(5, 5.0, speed = 9f)))
        assertNull(walk(fix(0, 5.0, accuracy = 400f)))
        val s = walk(fix(0, 5.0), fix(5, 5.0, accuracy = 400f))
        assertEquals("a vague reading adds nothing", 0, minutes(s))
    }

    @Test fun oldRepeatedOrMovedClockReadingsAddNothing() {
        val s = walk(fix(0, 5.0), fix(5, 5.0))
        assertEquals(s, MosqueStay.next(s, fix(5, 5.0), MosqueStay.Known("m:1", null, lat, lng, 60, true).let { Spot.Sure(it.key, null) }))
        assertEquals(s, MosqueStay.next(s, fix(2, 5.0), Spot.Other))
        assertEquals("the clock jumped an hour ahead", 5, minutes(walk(fix(0, 5.0), fix(5, 5.0, clock = 3_600_000L))))
        val restarted = fix(8, 5.0).copy(up = 60_000L)
        assertEquals("the phone restarted", 0, minutes(MosqueStay.next(s, restarted, Spot.Sure("m:1", null))))
    }

    @Test fun unknownPlacesAreAskedAboutOnlyAfterAWhile() {
        val map = listOf(MosqueStay.Mapped(lat, lng, "مسجد السلام"))
        val onMap = walk(fix(0, 5.0), fix(5, 5.0), known = emptyList(), map = map)!!
        assertFalse(onMap.sure); assertEquals("مسجد السلام", onMap.name)
        assertTrue(MosqueStay.worthAsking(onMap, adhan, 5))
        val nowhere5 = walk(fix(0, 5.0), fix(5, 5.0), known = emptyList())!!
        assertFalse(MosqueStay.worthAsking(nowhere5, adhan, 5))
        assertTrue(MosqueStay.worthAsking(walk(fix(0, 5.0), fix(5, 5.0), fix(10, 5.0), known = emptyList())!!, adhan, 5))
        val late = walk(fix(45, 5.0), fix(55, 5.0), known = emptyList())!!
        assertFalse("long after the adhan", MosqueStay.worthAsking(late, adhan, 5))
        assertFalse("already known", MosqueStay.worthAsking(walk(fix(0, 5.0), fix(10, 5.0))!!, adhan, 5))
        assertEquals("walked away", 0, minutes(walk(fix(0, 5.0), fix(5, 300.0), fix(6, 600.0), known = emptyList())))
    }

    @Test fun aStaySurvivesBeingSaved() {
        for (s in listOf(walk(fix(0, 5.0), fix(5, 5.0)), walk(fix(0, 5.0), known = emptyList()))) assertEquals(s, Stay.of(s!!.json()))
        assertNull(Stay.of(null)); assertNull(Stay.of("{}")); assertNotNull(mosque)
    }

    @Test fun namesAreMatchedByWholeWords() {
        for (yes in listOf("الجامع", "جامع الأزهر", "مسجد النور", "المسجد", "Al Noor Mosque", "masjid", "جامعنا", "مسجدنا")) assertTrue(yes, PlaceTracker.isMosque(yes))
        for (no in listOf("الجامعة", "جامعة القاهرة", "البيت", "الشغل", "", null)) assertFalse("$no", PlaceTracker.isMosque(no))
    }

    @Test fun brokenMapLinesAreSkipped() =
        assertEquals(listOf(MosqueStay.Mapped(30.0, 31.0, "أ"), MosqueStay.Mapped(30.1, 31.1, null)), MosqueStay.parseMap("# c\n30.0\t31.0\tأ\nx\ty\n\n30.1\t31.1\n999\t1\tz"))
}
