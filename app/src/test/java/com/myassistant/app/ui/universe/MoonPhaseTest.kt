package com.myassistant.app.ui.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class MoonPhaseTest {
    private fun at(iso: String) = MoonPhase.at(Instant.parse(iso).toEpochMilli())

    @Test fun newMoon() {
        // 2024-01-11 11:57 UTC: new moon.
        val p = at("2024-01-11T11:57:00Z")
        assertTrue("lit ${p.illumination}", p.illumination < 0.01)
    }

    @Test fun fullMoon() {
        // 2024-01-25 17:54 UTC: full moon.
        val p = at("2024-01-25T17:54:00Z")
        assertTrue("lit ${p.illumination}", p.illumination > 0.99)
    }

    @Test fun firstQuarterIsHalfAndWaxing() {
        // 2024-01-18 03:53 UTC: first quarter.
        val p = at("2024-01-18T03:53:00Z")
        assertEquals(0.5, p.illumination, 0.03)
        assertTrue(p.waxing)
        assertEquals(0.25, p.cycle, 0.02)
    }

    @Test fun lastQuarterIsHalfAndWaning() {
        // 2024-02-02 23:18 UTC: last quarter.
        val p = at("2024-02-02T23:18:00Z")
        assertEquals(0.5, p.illumination, 0.03)
        assertFalse(p.waxing)
    }

    @Test fun sunSitsBehindAtNewAndInFrontAtFull() {
        val v = FloatArray(3)
        MoonPhase.sunDirection(at("2024-01-11T11:57:00Z"), v)
        assertTrue("z ${v[2]}", v[2] < -0.98f)
        MoonPhase.sunDirection(at("2024-01-25T17:54:00Z"), v)
        assertTrue("z ${v[2]}", v[2] > 0.98f)
        // The lit fraction of the sphere, (1 + z) / 2, matches the computed illumination.
        val q = at("2024-01-18T03:53:00Z")
        MoonPhase.sunDirection(q, v)
        assertEquals(q.illumination, (1.0 + v[2]) / 2.0, 0.001)
        assertTrue("waxing lights the right side", v[0] > 0f)
    }
}
