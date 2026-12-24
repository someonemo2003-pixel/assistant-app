package com.myassistant.app.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuranPlayerTest {
    /** A deleted file is passed over; it used to throw and close Nova inside the strict mode. */
    @Test fun aMissingFileIsSkipped() {
        val tried = mutableListOf<Int>()
        assertEquals(3, QuranPlayer.firstThatOpens(1, 5) { tried += it; it == 3 })
        assertEquals(listOf(1, 2, 3), tried)
    }

    @Test fun allMissingEndsQuietly() {
        assertNull(QuranPlayer.firstThatOpens(0, 3) { false })
        assertNull(QuranPlayer.firstThatOpens(0, 0) { true })
    }
}
