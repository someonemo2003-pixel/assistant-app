package com.myassistant.app.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What happens when an app is installed: every app the list names is caught, and none is saved twice. */
class InstallMatchTest {
    private val forced = setOf("moj", "parallel space", "com.chess")

    @Test fun aReinstalledAppUsesItsOwnEntry() {
        val saved = BlockedApp("moj", "com.example.video")
        assertEquals(saved, DeviceOwner.blockedBy("com.example.video", "moj", listOf(BlockedApp("Moj", null), saved), forced))
    }

    @Test fun aListedNameKeepsCatchingNewApps() {
        val list = listOf(BlockedApp("Moj", "com.example.a"), BlockedApp("Moj", "com.example.b"))
        assertEquals(BlockedApp("Moj", null), DeviceOwner.blockedBy("com.example.c", "Moj", list, forced))
        assertEquals(BlockedApp("Parallel", null), DeviceOwner.blockedBy("com.lbe.parallel.intl", "Parallel", list, forced))
    }

    @Test fun aNameTheUserBlockedStillWorks() {
        val byName = BlockedApp("Some Game", null)
        assertEquals(byName, DeviceOwner.blockedBy("com.example.game", "some game", listOf(byName), emptySet()))
    }

    @Test fun otherAppsAreLeftAlone() {
        assertNull(DeviceOwner.blockedBy("com.example.lite", "Moj Lite", listOf(BlockedApp("Moj", null)), forced))
        assertNull(DeviceOwner.blockedBy("com.example.nolabel", null, listOf(BlockedApp("Moj", null)), forced))
    }
}
