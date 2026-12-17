package com.myassistant.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaultLimitTest {
    @Test fun sameFaultOnceADay() {
        val trace = "java.lang.IllegalStateException: x\n at a.b(C.kt:1)\n at d.e(F.kt:2)\n at g.h(I.kt:3)"
        val sig = FaultLimit.signature("الرد فشل", trace)
        assertEquals(sig, FaultLimit.signature("الرد فشل", trace + "\n at more(J.kt:9)")) // only the first lines count
        assertNotEquals(sig, FaultLimit.signature("تحديث نوفا فشل", trace))
        assertTrue(FaultLimit.keep(sig, emptySet(), 0))
        assertFalse(FaultLimit.keep(sig, setOf(sig), 1))
    }

    @Test fun atMostFifteenADay() {
        assertTrue(FaultLimit.keep("a", emptySet(), FaultLimit.MAX_PER_DAY - 1))
        assertFalse(FaultLimit.keep("a", emptySet(), FaultLimit.MAX_PER_DAY))
    }
}
