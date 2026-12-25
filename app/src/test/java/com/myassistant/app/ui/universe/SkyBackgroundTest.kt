package com.myassistant.app.ui.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class SkyBackgroundTest {
    @Test fun originalSkyIsTheMigrationAndUnknownIdFallback() {
        assertEquals(SkyBackground.Classic, SkyBackground.fromId(null))
        assertEquals(SkyBackground.Classic, SkyBackground.fromId("atlas"))
        assertEquals(listOf("classic", "orion", "dipper"), SkyBackground.entries.map { it.id })
        for (sky in SkyBackground.entries) assertEquals(sky, SkyBackground.fromId(sky.id))
    }

    @Test fun centeredPortraitMatchesTheApprovedBeltAndDipper() {
        val camera = SkyCamera()
        fun checkStar(ra: Float, dec: Float, expectedX: Float, expectedY: Float) {
            val m = camera.axes
            val a = ra * SkyCamera.RAD
            val b = dec * SkyCamera.RAD
            fun dot(i: Int) = cos(a) * cos(b) * m[i] + sin(a) * cos(b) * m[i + 1] + sin(b) * m[i + 2]
            assertTrue(dot(6) > 0f)
            val k = camera.focal / dot(6)
            assertEquals(expectedX, 632f + k * dot(0), 1f)
            assertEquals(expectedY, 1368f - k * dot(3), 1f)
        }
        camera.aim(SkyBackground.Orion, 1264f, 2736f, 0f, 0f)
        checkStar(83.001675f, -0.299092f, 825f, 1398f)
        checkStar(84.053385f, -1.20192f, 777f, 1439f)
        checkStar(85.189695f, -1.942572f, 725f, 1473f)
        camera.aim(SkyBackground.Dipper, 1264f, 2736f, 0f, 0f)
        checkStar(206.88531f, 49.313265f, 155f, 1527f)
        checkStar(165.460155f, 56.382427f, 1112f, 1235f)
    }

    @Test fun relativeTiltIgnoresRotationAboutTheViewingAxis() {
        val reference = TiltReference()
        reference.sample(floatArrayOf(1f,0f,0f, 0f,1f,0f, 0f,0f,1f))
        reference.sample(floatArrayOf(0f,-1f,0f, 1f,0f,0f, 0f,0f,1f))
        assertEquals(0f, reference.horizontal, 0.0001f)
        assertEquals(0f, reference.vertical, 0.0001f)
        val angle = 4f * SkyCamera.RAD
        val s = sin(angle)
        val c = cos(angle)
        reference.sample(floatArrayOf(c,0f,s, 0f,1f,0f, -s,0f,c))
        assertEquals(4f, reference.horizontal, 0.001f)
        assertEquals(0f, reference.vertical, 0.001f)
    }

    @Test fun anotherWayOfHoldingThePhoneBecomesTheNewRest() {
        fun pitched(degrees: Float): FloatArray {
            val s = sin(degrees * SkyCamera.RAD)
            val c = cos(degrees * SkyCamera.RAD)
            return floatArrayOf(1f,0f,0f, 0f,c,-s, 0f,s,c)
        }
        val reference = TiltReference()
        reference.sample(pitched(0f))
        for (d in 1..100) {
            reference.sample(pitched(d.toFloat()))
            assertEquals(minOf(d.toFloat(), 12f), reference.vertical, 0.05f)
            assertEquals(0f, reference.horizontal, 0.05f)
        }
        // Coming back answers at once, from the new place.
        reference.sample(pitched(88f))
        assertEquals(0f, reference.vertical, 0.05f)
    }

    @Test fun tiltRejectsIdleNoiseAndResetsWhenDisabled() {
        SkyTilt.reset()
        try {
            SkyTilt.set(0.02f, -0.02f)
            SkyTilt.step(0.016f, 1f)
            assertEquals(0f, SkyTilt.x, 0f)
            assertEquals(0f, SkyTilt.y, 0f)
            SkyTilt.set(30f, -20f)
            repeat(120) { SkyTilt.step(0.016f, 1f) }
            assertEquals(12f, SkyTilt.x, 0f)
            assertEquals(-10f, SkyTilt.y, 0f)
        } finally {
            SkyTilt.reset()
        }
        assertEquals(0f, SkyTilt.x, 0f)
        assertEquals(0f, SkyTilt.y, 0f)
    }
}
