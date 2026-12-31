package com.myassistant.app.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramDayTest {
    private val day = InstagramDay.DAY_MS
    private val start = 1_798_718_400_000L

    @Test fun runsForOneDayOnly() {
        assertFalse(InstagramDay.runs(0, start, null))
        assertTrue(InstagramDay.runs(start, start, 0))
        assertTrue(InstagramDay.runs(start, start + day - 1, day - 1))
        assertFalse(InstagramDay.runs(start, start + day, null))
        assertFalse(InstagramDay.runs(start, start + 30 * day, null))
    }

    @Test fun movingTheClockBackDoesNotMakeItLonger() {
        // The phone has been up for a day since the start, whatever its clock says.
        assertFalse(InstagramDay.runs(start, start + 1_000, day))
        assertFalse(InstagramDay.runs(start, start - 3_600_000, null))
        // The clock setting itself right by a few seconds doesn't end the day.
        assertTrue(InstagramDay.runs(start, start - 5_000, 1_000))
    }

    @Test fun onlyTheRightCodeCounts() {
        // Made-up code and its own hash, not the real one.
        val hash = "c8705eb5ef6959675679b8387f531af2fb3cfe369f654abdd9159f66ef02cd04"
        assertTrue(InstagramDay.isCode("TEST-CODE-1234", hash))
        assertTrue(InstagramDay.isCode(" test code 1234 ", hash))
        assertFalse(InstagramDay.isCode("TEST-CODE-1235", hash))
        for (wrong in listOf("", "/insta", "TEST-CODE-1234", "انستجرام")) assertFalse(wrong, InstagramDay.isCode(wrong))
    }

    @Test fun onlyInstagramItselfIsLetThrough() {
        val social = AppLists.SOCIAL_PKGS.map { BlockedApp(AppLists.KNOWN[it]?.first() ?: it, it) }
        val list = social + BlockedApp("Instagram", null) + BlockedApp("انستا", null) + BlockedApp("ReelShort", null)
        val left = DeviceOwner.enforced(list, true)
        assertEquals(AppLists.SOCIAL_PKGS - InstagramDay.PKG, left.mapNotNull { it.pkg })
        assertEquals(listOf("ReelShort"), left.filter { it.pkg == null }.map { it.name })
        assertEquals(list, DeviceOwner.enforced(list, false))
    }

    @Test fun anotherAppWithItsNameIsNotIt() {
        assertTrue(InstagramDay.isLookalike("com.fake.insta", "Instagram"))
        assertTrue(InstagramDay.isLookalike("com.fake.insta", " انستجرام "))
        assertTrue(InstagramDay.isLookalike("com.fake.insta", "Instagram - Video"))
        assertTrue(InstagramDay.isLookalike("com.fake.insta", "Insta gram"))
        assertFalse(InstagramDay.isLookalike(InstagramDay.PKG, "Instagram"))
        assertFalse(InstagramDay.isLookalike("com.whatsapp", "WhatsApp"))
        assertFalse(InstagramDay.isLookalike("com.fake.insta", null))
    }
}
