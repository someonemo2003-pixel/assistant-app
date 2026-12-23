package com.myassistant.app.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The shared list blocks without asking, so it must only ever find the app it names. */
class SharedListMatchTest {
    private val phone = listOf(
        "Parallel Space Lite" to "com.example.lite", "Joshua Bible" to "com.example.bible", "Moj" to "in.mohalla.video",
        "TikTok" to "com.ss.android.ugc.trill",
    )
    private fun find(item: String, installed: List<Pair<String, String>> = phone) = DeviceOwner.exactPackage(item, installed)

    @Test fun partOfANameIsNotAMatch() {
        assertEquals("com.lbe.parallel.intl", find("Parallel Space")) // the app it names, not the Lite one
        assertNull(find("Josh"))
        assertNull(find("Parallel"))
    }

    @Test fun wholeNamesAndPackagesMatch() {
        assertEquals("in.mohalla.video", find("moj"))
        assertEquals("in.mohalla.video", find("Moj", listOf(" Moj " to "in.mohalla.video")))
        assertEquals("com.igg.android.lordsmobile", find("com.igg.android.lordsmobile"))
        assertEquals("com.lbe.parallel.intl", find("Parallel Space", phone + ("Parallel Space" to "com.lbe.parallel.intl")))
    }

    @Test fun aSecondLauncherEntryIsNotTheAppsName() {
        val toolbox = listOf("Toolbox" to "com.example.toolbox", "Moj" to "com.example.toolbox")
        assertNull(find("Moj", toolbox))
        assertEquals("com.lbe.parallel.intl", find("Parallel Space", listOf("Toolbox" to "com.example.toolbox", "Parallel Space" to "com.example.toolbox")))
    }

    @Test fun anInstalledAppWithTheWholeNameComesBeforeAKnownPackage() {
        assertEquals("com.example.parallel", find("Parallel Space", listOf("Parallel Space" to "com.example.parallel")))
    }

    @Test fun aKnownNameFindsWhicheverOfItsPackagesIsInstalled() {
        assertEquals("com.ss.android.ugc.trill", find("TikTok"))
        assertEquals("com.ss.android.ugc.trill", find("تيك توك"))
        assertEquals("com.zhiliaoapp.musically", find("TikTok", emptyList()))
    }
}
