package com.myassistant.app.ui.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class OrbitVehicleTest {
    @Test fun existingInstallsStillShowTheOriginalRocket() {
        assertEquals(OrbitVehicle.Rocket, OrbitVehicle.fromId(null))
        assertEquals(OrbitVehicle.Rocket, OrbitVehicle.fromId("unknown"))
        assertEquals(listOf("rocket", "iss", "hubble", "discovery", "rahhal", "shaheen"), OrbitVehicle.entries.map { it.id })
        for (vehicle in OrbitVehicle.entries) assertEquals(vehicle, OrbitVehicle.fromId(vehicle.id))
    }

    @Test fun allViewsAreDistinctAndStayWithinTheSheet() {
        val seen = mutableSetOf<Pair<Float, Float>>()
        for (frame in 0 until OrbitViews.COUNT) {
            val x = OrbitViews.left(frame)
            val y = OrbitViews.top(frame)
            assertTrue(x >= 0 && x + OrbitViews.SIZE <= 2560)
            assertTrue(y >= 0 && y + OrbitViews.SIZE <= 1920)
            assertTrue(seen.add(x to y))
        }
        assertEquals(48, seen.size)
    }

    @Test fun finalIntervalInterpolatesBackToTheFirstView() {
        val fullTurn = (2 * PI).toFloat()
        assertEquals(0f, OrbitViews.position(0f), 0f)
        assertEquals(12f, OrbitViews.position(fullTurn / 4f), 0.0001f)
        assertEquals(47.5f, OrbitViews.position(fullTurn * 47.5f / 48f), 0.0001f)
        assertEquals(47.5f, OrbitViews.position(-fullTurn / 96f), 0.0001f)
        assertEquals(0f, OrbitViews.position(fullTurn), 0.0001f)
    }
}
