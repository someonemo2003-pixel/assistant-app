package com.myassistant.app.prayer

import com.myassistant.app.modules.ModuleManifest
import com.myassistant.app.modules.ModuleScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The real modules/prayer against the built-in rules, and what happens when the module misbehaves. */
class PrayerPolicyTest {
    private val source = File("../modules/prayer/main.js").readText()
    private val manifest = ModuleManifest.parse(File("../modules/prayer/manifest.json").readText())

    private fun module(js: String) = ModuleScript("prayer", js) { _, name, _ -> error("the prayer module called nova.$name") }

    private val yesNo = listOf(false, true)
    private val every = buildList {
        for (m in PrayerMoment.entries) for (p in Prayer.entries) for (fri in yesNo) for (mosque in yesNo)
            for (here in yesNo) for (moving in yesNo) for (on in yesNo) for (detect in yesNo) add(PrayerFacts(m, p, fri, mosque, here, moving, on, detect))
    }

    private val home = PrayerFacts(PrayerMoment.ADHAN, Prayer.ASR, friday = false, atMosque = false, lockHere = true, moving = false, screenOn = true)

    /** Without location readings around the adhan: the behaviour before the module, from Prayers.kt at 311a49f. */
    private fun before(f: PrayerFacts): PrayerAction {
        if (f.moment == PrayerMoment.WATCH) return PrayerAction.Watch
        if (f.moment == PrayerMoment.STAY) return if (f.stayed >= f.minStay) PrayerAction.Mosque else PrayerAction.Nothing
        // The only thing readings change: in a mosque there is no lock, and the recording waits for the stay.
        if (f.detect && f.atMosque && f.moment != PrayerMoment.HALF) return if (f.moment == PrayerMoment.ADHAN) PrayerAction.Stay else PrayerAction.Nothing
        if (f.moment == PrayerMoment.HALF) return PrayerAction.Remind
        if (f.moment == PrayerMoment.ADHAN) {
            if (f.atMosque) return PrayerAction.Mosque
            if (!f.lockHere) return PrayerAction.Notify
        }
        if (!f.lockHere) return PrayerAction.Nothing
        if (f.moving) return PrayerAction.Wait(3)
        if (!f.screenOn) return PrayerAction.Hold
        val (min, max) = if (f.prayer == Prayer.DHUHR && f.friday) 25 to 60 else 7 to 20
        return PrayerAction.Lock(if (f.moment == PrayerMoment.UNLOCK) 0 else min, max)
    }

    @Test fun moduleAndBuiltInRulesMatchTheOldBehaviourInEveryCase() {
        val script = module(source)
        assertEquals(6 * 5 * 64, every.size)
        for (f in every) {
            assertEquals("built in: $f", before(f), PrayerPolicy.native(f))
            assertTrue("limits refuse the usual answer: $f", PrayerPolicy.allowed(f, before(f)))
            val said = script.invoke("decide", f.json())
            assertEquals("module: $f", before(f), PrayerPolicy.parse(said))
        }
    }

    @Test fun anOldPlaceNeverRecordsAFollowedPrayer() {
        for (m in PrayerMoment.entries) for (tracked in listOf(false, true)) {
            assertEquals("not followed: as before", tracked, PrayerPolicy.atMosque(m, false, null, tracked))
            assertEquals("no reading", tracked && m == PrayerMoment.ADHAN, PrayerPolicy.atMosque(m, true, null, tracked))
            for (seen in listOf(false, true)) assertEquals("a reading wins", seen, PrayerPolicy.atMosque(m, true, seen, tracked))
        }
        val f = home.copy(moment = PrayerMoment.ADHAN, atMosque = true, detect = true)
        assertEquals("not recorded at the adhan", PrayerAction.Stay, PrayerPolicy.native(f))
        assertFalse(PrayerPolicy.allowed(f, PrayerAction.Mosque))
    }

    @Test fun goingEarlyForAsrDoesNotMoveADhuhrPrayedAtHome() {
        assertTrue("tapped, then walked to the mosque", PrayerPolicy.mayRecordStay(PrayerStatus.ON_TIME, 15 * 60_000L))
        assertTrue(PrayerPolicy.mayRecordStay(PrayerStatus.ON_TIME, 40 * 60_000L))
        assertFalse("40 minutes and a second", PrayerPolicy.mayRecordStay(PrayerStatus.ON_TIME, 40 * 60_000L + 1_000))
        for (s in listOf(null, PrayerStatus.UNSURE)) assertTrue(PrayerPolicy.mayRecordStay(s, 170 * 60_000L))
        assertFalse(PrayerPolicy.mayRecordStay(PrayerStatus.MOSQUE, 0))
    }

    @Test fun aStayIsRecordedOnlyAfterTheChosenMinutes() {
        val script = module(source)
        for (min in listOf(5, 7, 10)) for (stayed in 0..20) {
            val f = home.copy(moment = PrayerMoment.STAY, atMosque = true, detect = true, stayed = stayed, minStay = min)
            val want = if (stayed >= min) PrayerAction.Mosque else PrayerAction.Nothing
            assertEquals(want, PrayerPolicy.native(f))
            assertEquals(want, PrayerPolicy.choose(f, { throw AssertionError(it) }) { script.invoke("decide", it) })
            // A module can't record it sooner than the user chose.
            assertEquals(want, PrayerPolicy.choose(f) { """{"do":"mosque"}""" })
        }
        assertEquals("the module can switch following off", PrayerAction.Nothing, PrayerPolicy.choose(home.copy(moment = PrayerMoment.WATCH)) { """{"do":"none"}""" })
    }

    @Test fun settingsAndMapAreReadable() {
        assertEquals(listOf("detect" to true, "min_stay" to "5", "ask" to true), manifest.settings.map { it.key to it.default })
        assertEquals(listOf("5", "7", "10"), manifest.settings[1].options.map { it.first })
        assertTrue("OpenStreetMap must be credited", "OpenStreetMap" in manifest.description)
        val text = File("../modules/prayer/mosques.tsv").readText()
        val map = MosqueStay.parseMap(text)
        assertEquals("every line is a mosque", text.lines().count { it.isNotBlank() && !it.startsWith("#") }, map.size)
        assertTrue("all in Egypt", map.size > 2000 && map.all { it.lat in 21.5..32.0 && it.lng in 24.5..37.5 })
    }

    @Test fun manifestOnlyAnswersPrayer() {
        assertEquals("prayer", manifest.id)
        assertEquals(1, manifest.api)
        assertEquals(listOf("prayer" to "decide"), manifest.events.map { it.on to it.function })
        assertTrue(manifest.permissions.isEmpty() && manifest.tools.isEmpty() && manifest.schedules.isEmpty() && manifest.prompt.isEmpty())
    }

    @Test fun aBrokenOrSlowModuleLeavesTheBuiltInRules() {
        val broken = mapOf(
            "no function" to "function other() {}",
            "throws" to "function decide() { throw new Error('x'); }",
            "nothing" to "function decide() {}",
            "text" to "function decide() { return 'lock'; }",
            "unknown" to "function decide() { return { do: 'dance' }; }",
            "no numbers" to "function decide() { return { do: 'lock' }; }",
            "text numbers" to "function decide() { return { do: 'lock', min: '7', max: '20' }; }",
            "never ends" to "function decide() { while (true) { try { while (true) {} } catch (e) {} } }",
        )
        for ((name, js) in broken) {
            val script = module(js)
            val start = System.nanoTime()
            assertEquals(name, PrayerPolicy.native(home), PrayerPolicy.choose(home) { script.invoke("decide", it, 500) })
            assertTrue("$name took too long", System.nanoTime() - start < 5_000_000_000L)
        }
        assertEquals("module off", PrayerPolicy.native(home), PrayerPolicy.choose(home) { null })
        assertEquals("newer facts", "", module(source).invoke("decide", home.json().replace("\"v\":1", "\"v\":2")))
    }

    @Test fun answersOutsideTheLimitsAreRefusedAndReported() {
        val refusedAnswers = listOf(
            home to """{"do":"none"}""", home to """{"do":"notify"}""", home to """{"do":"mosque"}""", home to """{"do":"hold"}""",
            home to """{"do":"wait","waitMinutes":3}""",
            home to """{"do":"lock","min":7,"max":21}""", home to """{"do":"lock","min":0,"max":20}""",
            home to """{"do":"lock","min":7,"max":11}""", home to """{"do":"lock","min":8,"max":20}""",
            home to """{"do":"lock","min":6.5,"max":20}""",
            home.copy(moving = true) to """{"do":"lock","min":7,"max":20}""",
            home.copy(moving = true) to """{"do":"wait","waitMinutes":11}""",
            home.copy(moving = true) to """{"do":"wait","waitMinutes":0}""",
            home.copy(screenOn = false) to """{"do":"lock","min":7,"max":20}""",
            home.copy(lockHere = false) to """{"do":"lock","min":7,"max":20}""",
            home.copy(atMosque = true) to """{"do":"lock","min":7,"max":20}""",
            home.copy(moment = PrayerMoment.UNLOCK, atMosque = true) to """{"do":"mosque"}""",
            home.copy(moment = PrayerMoment.UNLOCK) to """{"do":"none"}""",
            home.copy(moment = PrayerMoment.HALF) to """{"do":"lock","min":7,"max":20}""",
        )
        for ((f, answer) in refusedAnswers) {
            val heard = mutableListOf<String>()
            assertEquals("$answer for $f", PrayerPolicy.native(f), PrayerPolicy.choose(f, { heard += it }) { answer })
            assertEquals("$answer wasn't reported", listOf(answer), heard)
        }
    }

    /** The point of the module: a later version may change these without a new APK. */
    @Test fun aLaterModuleCanChangeTheRulesInsideTheLimits() {
        fun with(f: PrayerFacts, old: String, new: String): PrayerAction {
            assertTrue(old in source)
            val script = module(source.replace(old, new))
            return PrayerPolicy.choose(f, { throw AssertionError("refused: $it") }) { script.invoke("decide", it) }
        }
        assertEquals(PrayerAction.Wait(5), with(home.copy(moving = true), "waitMinutes: 3", "waitMinutes: 5"))
        assertEquals(PrayerAction.Lock(5, 15), with(home, "friday ? 25 : 7, max: friday ? 60 : 20", "friday ? 25 : 5, max: friday ? 60 : 15"))
        val arrived = home.copy(moment = PrayerMoment.UNLOCK, atMosque = true)
        assertEquals(PrayerAction.Nothing, with(arrived, "if (f.moving)", "if (f.atMosque) return { do: 'none' }; if (f.moving)"))
    }

    @Test fun parseRejectsWhatIsNotAnAnswer() {
        for (bad in listOf("", "null", "[]", "7", "{}", "{\"do\":\"lock\",\"min\":7}", "{\"do\":\"wait\",\"waitMinutes\":-1}")) assertNull(bad, PrayerPolicy.parse(bad))
        assertFalse(PrayerPolicy.allowed(home, PrayerAction.Lock(25, 60)))
        assertTrue(PrayerPolicy.allowed(home.copy(prayer = Prayer.DHUHR, friday = true), PrayerAction.Lock(25, 60)))
    }
}
