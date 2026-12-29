package com.myassistant.app.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {
    @Test fun paymentAppsAreNeverLocked() {
        val pay = listOf("com.egyptianbanks.instapay", "com.redotpay", "com.vipera.ts.starter.MashreqEG", "com.emeint.android.myservices", "com.fawry.myfawry")
        assertTrue(pay.all(AppLock::isPayment))
        assertFalse(AppLock.isPayment("com.google.android.youtube"))
    }

    @Test fun thePhoneItselfIsNeverLocked() {
        assertTrue(listOf("android", "com.android.settings", "com.android.systemui", "com.google.android.permissioncontroller", "com.android.incallui").all(AppLock::isSystemPart))
        assertFalse(AppLock.isSystemPart("com.google.android.youtube"))
    }

    @Test fun closesOnlyTheAppsOwnScreens() {
        assertTrue(AppLock.isOwnScreen("com.example.game.MainActivity"))
        // A toast or menu, a call, an alarm, and what isn't known.
        for (c in listOf("android.widget.Toast\$TN", "android.widget.FrameLayout", "com.whatsapp.voipcalling.VoipActivityV2", "com.example.IncomingCallActivity", "com.example.AlarmScreen", null)) {
            assertFalse(c.toString(), AppLock.isOwnScreen(c))
        }
    }

    @Test fun onlyTheSystemsSearchCountsAsByHand() {
        assertTrue(AppLock.isSearchApp("com.hihonor.search", system = true))
        assertFalse(AppLock.isSearchApp("com.hihonor.search", system = false))
        assertFalse(AppLock.isSearchApp("com.android.chrome", system = true))
        assertFalse(AppLock.isSearchApp("com.bank.search", system = true))
    }

    @Test fun findsOneAppOrNone() {
        val phone = listOf("YouTube" to "com.google.android.youtube", "الإعدادات" to "com.android.settings", "Notes" to "a.notes", "Notes" to "b.notes")
        assertEquals("com.google.android.youtube", AppLock.match(" youtube ", phone, null))
        assertEquals("com.android.settings", AppLock.match("الاعدادات", phone, null))
        assertEquals("b.notes", AppLock.match("b.notes", phone, null))
        assertEquals("com.google.android.youtube", AppLock.match("يوتيوب", phone, "com.google.android.youtube"))
        assertNull(AppLock.match("يوتيوب", phone, "com.not.installed"))
        assertNull(AppLock.match("Notes", phone, null)) // two of them
        assertNull(AppLock.match("You", phone, null))
    }
}
