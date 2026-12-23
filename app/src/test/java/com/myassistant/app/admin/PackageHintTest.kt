package com.myassistant.app.admin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageHintTest {
    @Test fun unknownNameCanUseItsSuppliedPackage() {
        assertFalse(DeviceOwner.packageHintConflicts("Example Video", "com.example.video", emptyList()))
        assertFalse(DeviceOwner.packageHintConflicts("شاهد", "net.example.shahid", listOf("Shahid" to "net.example.shahid")))
    }

    @Test fun anyExactInstalledMatchCanUseItsPackage() {
        val apps = listOf("Chat" to "com.a.chat", "Chat" to "com.b.chat")
        assertFalse(DeviceOwner.packageHintConflicts("Chat", "com.b.chat", apps))
        assertTrue(DeviceOwner.packageHintConflicts("Chat", "com.other", apps))
    }

    @Test fun knownMismatchIsRejectedWithoutRejectingKnownAlternate() {
        assertTrue(DeviceOwner.packageHintConflicts("TikTok", "com.whatsapp", emptyList()))
        assertFalse(DeviceOwner.packageHintConflicts("TikTok", "com.ss.android.ugc.trill", emptyList()))
    }
}
