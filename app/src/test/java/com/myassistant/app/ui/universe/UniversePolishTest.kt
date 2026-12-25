package com.myassistant.app.ui.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UniversePolishTest {
    @Test fun leadingSymbolsKeepTheRestOfTheLabel() {
        for ((label, expected) in mapOf(
            "⬆️ التحديث" to SpaceMark.Comet, "⬆ التحديث" to SpaceMark.Comet,
            "🔔 إشعار" to SpaceMark.Satellite, "🔔 تذكير" to SpaceMark.Planet,
            "⚡ فهمت: اضبط المنبه" to SpaceMark.Flash, "🛡️ حماية تليجرام" to SpaceMark.Shield,
            "✗ فشل" to SpaceMark.Cross, "✅ جاهز" to SpaceMark.Check, "💚" to SpaceMark.Pulse,
        )) {
            val mark = requireNotNull(UniverseGlyphs.match(label))
            assertEquals(expected, mark.icon)
            assertEquals(0, mark.start)
            assertEquals(label.substringAfter(" ", ""), label.substring(mark.end).trimStart())
        }
    }

    @Test fun unknownAndUnmarkedLabelsStayIntact() {
        for (label in listOf("", "تحديث", "🦋 فراشة", "🔔abc", "نص فيه ⚡ اختصار", "🎤")) {
            assertNull(UniverseGlyphs.match(label))
        }
    }

    @Test fun trailingStatusKeepsText() {
        val label = "اتحفظ ✓"
        val mark = requireNotNull(UniverseGlyphs.match(label))
        assertEquals(SpaceMark.Check, mark.icon)
        assertEquals("اتحفظ ", label.removeRange(mark.start, mark.end))
    }

    @Test fun everySphereFitsTheOrbitAndFallsBackToTheOriginalMoon() {
        assertEquals(CelestialBody.Moon, CelestialBody.fromId(null))
        assertEquals(CelestialBody.Moon, CelestialBody.fromId("unknown"))
        // The saved ids and their order: a new body only goes last.
        assertEquals(listOf("moon", "ice", "copper", "giant", "ocean", "atlas"), CelestialBody.entries.map { it.id })
        for (body in CelestialBody.entries) {
            assertEquals(body, CelestialBody.fromId(body.id))
            assertEquals(1.95f, body.extent(), 0.0001f)
            for (orbit in listOf(1.4f, 1.55f, 1.85f, 2.1f)) {
                assertTrue(body.extent(orbit) >= orbit + 0.4f)
            }
        }
    }
}
