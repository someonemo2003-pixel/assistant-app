package com.myassistant.app.ui.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class MoonPlacementTest {
    private val screen = Area(0f, 0f, 1080f, 2200f)

    @Test fun emptySkyGivesTheWantedSizeNearThePreferredSpot() {
        val s = MoonPlacement.place(screen, emptyList(), want = 280f, least = 60f, preferX = 0.5f, preferY = 0.34f)
        assertFalse(s.tucked)
        assertEquals(280f, s.radius, 0.01f)
        assertTrue(hypot(s.x - 540f, s.y - 748f) < 120f)
    }

    @Test fun neverOverlapsWhatIsOccupied() {
        val text = Area(0f, 600f, 1080f, 2200f)
        val bar = Area(400f, 0f, 680f, 200f)
        val s = MoonPlacement.place(screen, listOf(text, bar), want = 200f, least = 60f, preferX = 0.86f, preferY = 0.05f)
        assertFalse(s.tucked)
        assertTrue(text.distanceTo(s.x, s.y) >= s.radius - 0.01f)
        assertTrue(bar.distanceTo(s.x, s.y) >= s.radius - 0.01f)
        assertTrue(s.y - s.radius >= 0f && s.x + s.radius <= 1080.01f)
    }

    @Test fun noFreeSkyHidesTheMoon() {
        val s = MoonPlacement.place(screen, listOf(Area(0f, 0f, 1080f, 2200f)), want = 200f, least = 60f, preferX = 0.86f, preferY = 0.05f)
        assertTrue(s.tucked)
        assertEquals(0f, s.radius, 0f)
    }

    @Test fun picksTheWideGapBesideShortMessagesAboveTheKeyboard() {
        val visible = Area(0f, 0f, 1080f, 1500f)
        val occupied = listOf(
            Area(0f, 0f, 1080f, 200f), Area(0f, 1300f, 1080f, 1500f),
            Area(0f, 200f, 340f, 660f), Area(0f, 690f, 320f, 1300f),
        )
        val s = MoonPlacement.place(visible, occupied, 450f, 60f, 0.1f, 0.05f, margin = 10f)
        assertTrue(s.x > 690f && s.radius > 350f)
        assertTrue(s.y + s.radius <= 1290f)
    }

    @Test fun leavesASmallFreeCornerForTheGapBetweenRows() {
        val corner = MoonPlacement.Spot(980f, 100f, 100f, false)
        val rows = listOf(Area(0f, 200f, 1080f, 900f), Area(0f, 1600f, 1080f, 2200f))
        val s = MoonPlacement.place(screen, rows, 450f, 60f, 0.9f, 0.05f, corner)
        assertTrue(s.radius > 345f)
        assertEquals(1250f, s.y, 5f)
        assertEquals(0f, MoonPlacement.clearance(screen, rows, s.x, 500f), 0f)
    }

    @Test fun hysteresisKeepsAGoodEnoughSpot() {
        val first = MoonPlacement.place(screen, emptyList(), want = 150f, least = 60f, preferX = 0.5f, preferY = 0.3f)
        // A slightly different preference must not make the moon wander.
        val again = MoonPlacement.place(screen, emptyList(), want = 150f, least = 60f, preferX = 0.53f, preferY = 0.31f, current = first)
        assertEquals(first.x, again.x, 0.01f)
        assertEquals(first.y, again.y, 0.01f)
    }

    @Test fun leavesASpotThatGetsCovered() {
        val first = MoonPlacement.place(screen, emptyList(), want = 150f, least = 60f, preferX = 0.5f, preferY = 0.3f)
        val card = Area(0f, first.y - 100f, 1080f, first.y + 100f)
        val moved = MoonPlacement.place(screen, listOf(card), want = 150f, least = 60f, preferX = 0.5f, preferY = 0.3f, current = first)
        assertTrue(card.distanceTo(moved.x, moved.y) >= moved.radius - 0.01f)
    }
}
