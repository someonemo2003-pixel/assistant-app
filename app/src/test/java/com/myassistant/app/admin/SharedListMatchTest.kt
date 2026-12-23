package com.myassistant.app.admin

import org.junit.Assert.assertEquals
import org.junit.Test

/** The shared list blocks without asking, so it must only ever find the apps it names. */
class SharedListMatchTest {
    private val phone = listOf(
        "Parallel Space Lite" to "com.example.lite", "Joshua Bible" to "com.example.bible", "Moj" to "in.mohalla.video",
        "TikTok" to "com.ss.android.ugc.trill",
    )
    private fun find(item: String, installed: List<Pair<String, String>> = phone) = DeviceOwner.exactPackages(item, installed)

    @Test fun partOfANameIsNotAMatch() {
        assertEquals(listOf("com.lbe.parallel.intl"), find("Parallel Space")) // the app it names, not the Lite one
        assertEquals(emptyList<String>(), find("Josh"))
        assertEquals(emptyList<String>(), find("Parallel"))
    }

    @Test fun wholeNamesAndPackagesMatch() {
        assertEquals(listOf("in.mohalla.video"), find("moj"))
        assertEquals(listOf("in.mohalla.video"), find("Moj", listOf(" Moj " to "in.mohalla.video")))
        assertEquals(listOf("com.igg.android.lordsmobile"), find("com.igg.android.lordsmobile"))
        assertEquals(listOf("com.lbe.parallel.intl"), find("Parallel Space", phone + ("Parallel Space" to "com.lbe.parallel.intl")))
    }

    @Test fun aSecondLauncherEntryIsNotTheAppsName() {
        val toolbox = listOf("Toolbox" to "com.example.toolbox", "Moj" to "com.example.toolbox")
        assertEquals(emptyList<String>(), find("Moj", toolbox))
        assertEquals(listOf("com.lbe.parallel.intl"), find("Parallel Space", listOf("Toolbox" to "com.example.toolbox", "Parallel Space" to "com.example.toolbox")))
    }

    @Test fun everyInstalledAppWithTheWholeNameMatches() {
        assertEquals(listOf("com.example.a", "com.example.b"), find("Moj", listOf("Moj" to "com.example.a", "Moj" to "com.example.b", "Moj Lite" to "com.example.c")))
        assertEquals(listOf("com.example.parallel"), find("Parallel Space", listOf("Parallel Space" to "com.example.parallel")))
    }

    @Test fun aKnownNameFindsWhicheverOfItsPackagesIsInstalled() {
        assertEquals(listOf("com.ss.android.ugc.trill"), find("TikTok"))
        assertEquals(listOf("com.ss.android.ugc.trill"), find("تيك توك"))
        assertEquals(listOf("com.zhiliaoapp.musically"), find("TikTok", emptyList()))
    }
}
