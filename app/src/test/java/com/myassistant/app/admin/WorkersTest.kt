package com.myassistant.app.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit

class WorkersTest {
    /** The DNS filter stopped and started again on the same service object: its questions must still be answered. */
    @Test fun worksAgainAfterAStop() {
        val w = Workers(2)
        assertEquals(1, w.open().submit(Callable { 1 }).get(5, TimeUnit.SECONDS))
        w.close()
        assertEquals(2, w.open().submit(Callable { 2 }).get(5, TimeUnit.SECONDS))
        w.close()
    }

    @Test fun oldThreadsAreStopped() {
        val w = Workers(1)
        val first = w.open()
        val second = w.open()
        assertTrue(first.isShutdown)
        w.close(); w.close()
        assertTrue(second.isShutdown)
    }
}
