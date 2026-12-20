package com.myassistant.app.ui.universe

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * The real lunar phase for a moment, from the Sun's and the Moon's ecliptic longitudes (a shortened form of the
 * series in Meeus, "Astronomical Algorithms", ch. 47 and 48: the Moon's ten largest longitude terms, good to well
 * under a degree of elongation, which is far finer than a phase can be seen). Pure Kotlin, no location: the phase is
 * the same everywhere on Earth; only how the crescent is tilted in a local sky differs, and Nova never claims that.
 */
object MoonPhase {

    class Phase(
        /** Sun–Moon elongation seen from Earth, 0..180 degrees (0 = new, 180 = full). */
        val elongation: Double,
        /** Lit fraction of the disc, 0..1. */
        val illumination: Double,
        /** True from new to full (the lit side is the right-hand one in this look's fixed orientation). */
        val waxing: Boolean,
        /** Age through the cycle, 0..1 (0 new, 0.25 first quarter, 0.5 full, 0.75 last quarter). */
        val cycle: Double,
    )

    private fun rad(d: Double) = d * PI / 180.0

    /** Julian Day for Unix time in milliseconds. */
    fun julianDay(epochMillis: Long): Double = epochMillis / 86_400_000.0 + 2_440_587.5

    fun at(epochMillis: Long): Phase {
        val d = julianDay(epochMillis) - 2_451_545.0 // days from J2000.0

        // The Sun: mean anomaly and ecliptic longitude.
        val ms = rad(357.5291092 + 0.98560028 * d)
        val ls = 280.46646 + 0.98564736 * d
        val sunLon = ls + 1.914602 * sin(ms) + 0.019993 * sin(2 * ms)

        // The Moon: mean longitude, mean anomaly, elongation and argument of latitude.
        val lm = 218.3164477 + 13.17639648 * d
        val mm = rad(134.9633964 + 13.06499295 * d)
        val dd = rad(297.8501921 + 12.19074912 * d)
        val f = rad(93.2720950 + 13.22935024 * d)
        val moonLon = lm +
            6.288774 * sin(mm) +
            1.274027 * sin(2 * dd - mm) +
            0.658314 * sin(2 * dd) +
            0.213618 * sin(2 * mm) -
            0.185116 * sin(ms) -
            0.114332 * sin(2 * f) +
            0.058793 * sin(2 * dd - 2 * mm) +
            0.057066 * sin(2 * dd - ms - mm) +
            0.053322 * sin(2 * dd + mm) +
            0.045758 * sin(2 * dd - ms)
        val moonLat = 5.128122 * sin(f)

        val dLon = rad(moonLon - sunLon)
        val cosPsi = (cos(rad(moonLat)) * cos(dLon)).coerceIn(-1.0, 1.0)
        val psi = acos(cosPsi) // elongation, 0..π
        // The phase angle (Sun–Moon–Earth) is π − ψ to within a tenth of a degree (the Sun is ~390× farther).
        val illumination = (1 - cosPsi) / 2
        val waxing = sin(dLon) > 0
        val cycleDeg = ((moonLon - sunLon) % 360.0 + 360.0) % 360.0
        return Phase(psi * 180 / PI, illumination, waxing, cycleDeg / 360.0)
    }

    /**
     * Where the virtual sun sits, as a unit vector in view space (x right, y up, z toward the viewer), for a phase:
     * behind the moon at new (lit side away from you), beside it at the quarters, behind you at full. [tiltDeg] turns
     * the terminator a little, one fixed orientation for every date. Writes into [out] (x, y, z) so no frame allocates.
     */
    fun sunDirection(phase: Phase, out: FloatArray, tiltDeg: Double = -18.0) {
        val e = rad(phase.elongation)
        val side = if (phase.waxing) 1.0 else -1.0
        val x = side * sin(e)
        val z = -cos(e)
        val t = rad(tiltDeg)
        out[0] = (x * cos(t)).toFloat()
        out[1] = (x * sin(t)).toFloat()
        out[2] = z.toFloat()
    }
}
