package com.myassistant.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LastTextsTest {
    @Test fun sameTextOnce() {
        val t = LastTexts()
        assertTrue(t.isNew("k1", "تذكير: اشتري عيش"))
        assertFalse(t.isNew("k1", "تذكير: اشتري عيش"))
        assertTrue(t.isNew("k1", "تذكير: اشتري لبن")) // the notification changed
        assertTrue(t.isNew("k2", "تذكير: اشتري عيش")) // another notification
    }

    @Test fun emptyIsNeverWritten() {
        assertFalse(LastTexts().isNew("k", ""))
    }

    @Test fun staysSmall() {
        val t = LastTexts(max = 3)
        for (i in 1..10) assertTrue(t.isNew("k$i", "text $i"))
        assertFalse(t.isNew("k10", "text 10")) // the newest is still remembered after a clear
    }
}
