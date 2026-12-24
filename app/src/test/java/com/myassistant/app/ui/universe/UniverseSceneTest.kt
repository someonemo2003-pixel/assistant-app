package com.myassistant.app.ui.universe

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UniverseSceneTest {
    private val scene = UniverseScene
    private val settings = UniverseSettings

    @After fun restoreSettings() {
        settings.changeStarDensity(1f)
        settings.changeMotion(0.8f)
        settings.changeBrightness(1f)
        settings.changeSpacecraftSpeed(1f)
        settings.changeSpacecraft(true)
        settings.changeReducedMotion(false)
    }

    private fun uniforms() = buildMap<String, Float> {
        scene.skyUniforms { name, value -> put(name, value) }
        scene.flameUniforms { name, value -> put("flame.$name", value) }
    }

    @Test fun timeAdvancesForBothShadersAndStillModeDoesNotCatchUp() {
        val start = scene.time
        for (i in 1..4) {
            scene.tick(0.016f)
            val frame = uniforms()
            assertEquals(start + i * 0.016f, frame.getValue("time"), 0.00001f)
            assertEquals(frame.getValue("time"), frame.getValue("flame.time"))
        }
        val time = scene.time
        scene.settleStill()
        assertEquals(time, scene.time, 0f)
        scene.tick(0.1f)
        assertEquals(time + 0.1f, scene.time, 0.00001f)
    }

    @Test fun aNewMessageIsClearEvenBeforeTheSpringHasMoved() {
        val screen = Area(0f, 0f, 1080f, 2200f)
        scene.setViewport(screen.width, screen.height, 3f, screen)
        scene.settleStill()
        val y = scene.moonY
        val message = Area(0f, y - 100f, screen.width, y + 100f)
        try {
            assertTrue(scene.visibleRadius() > 0f)
            scene.occupy("reply", message)
            assertEquals(0f, scene.visibleRadius(), 0f)
            repeat(90) {
                scene.tick(0.016f)
                val distance = message.distanceTo(scene.moonX + scene.driftX, scene.moonY + scene.driftY)
                assertTrue(scene.visibleRadius() * scene.orbitK <= distance)
            }
            assertTrue(scene.visibleRadius() > 0f)
        } finally {
            scene.occupy("reply", null)
        }
    }

    /** A 360 dp phone, text from edge to edge: the open corner of the chat's top bar still holds the moon. */
    @Test fun aFullChatKeepsTheMoonInTheTopCorner() {
        val screen = Area(0f, 0f, 1080f, 2200f)
        val held = mapOf(
            "menu" to Area(918f, 42f, 1062f, 186f),
            "wordmark" to Area(223f, 30f, 857f, 198f),
            "message" to Area(0f, 228f, 1080f, 1900f),
            "composer" to Area(0f, 1900f, 1080f, 2200f),
        )
        scene.setViewport(screen.width, screen.height, 3f, screen)
        scene.setChatMood(MoonMood.Companion)
        try {
            held.forEach { (key, area) -> scene.occupy(key, area) }
            for (reading in listOf(false, true)) {
                scene.reading = reading
                repeat(120) { scene.tick(0.016f) }
                assertTrue(scene.visibleRadius() > 12f * scene.density)
                assertTrue(scene.moonX < 223f && scene.moonY < 228f)
            }
        } finally {
            scene.reading = false
            held.keys.forEach { scene.occupy(it, null) }
            scene.setChatMood(MoonMood.Hero)
        }
    }

    @Test fun settingsReachTheNextDrawAndControlTheOrbit() {
        val before = uniforms()
        settings.changeStarDensity(1.5f)
        settings.changeBrightness(1.2f)
        settings.changeMotion(0.5f)
        settings.changeSpacecraftSpeed(2f)
        val frame = uniforms()
        assertTrue(frame != before)
        assertEquals(1.5f, frame.getValue("starDensity"), 0f)
        assertEquals(1.2f, frame.getValue("bright"), 0f)
        assertEquals(0.5f, frame.getValue("motion"), 0f)
        assertEquals(2f, frame.getValue("flame.spacecraftSpeed"), 0f)

        val offset = scene.skyX
        val start = scene.orbitAngle
        scene.tick(0.02f)
        assertTrue(offset != scene.skyX)
        val fast = scene.orbitAngle - start
        assertTrue(fast > 0f)
        settings.changeSpacecraftSpeed(1f)
        val middle = scene.orbitAngle
        scene.tick(0.02f)
        assertEquals(fast * 0.5f, scene.orbitAngle - middle, 0.00001f)
        settings.changeSpacecraft(false)
        val end = scene.orbitAngle
        scene.tick(0.02f)
        assertEquals(end, scene.orbitAngle, 0f)
        settings.changeReducedMotion(true)
        assertEquals(0.075f, uniforms().getValue("motion"), 0.00001f)
    }
}
