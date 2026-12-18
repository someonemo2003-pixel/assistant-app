package com.myassistant.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkDownloadTest {
    private val size = 100_000_000L

    @Test fun resumesWhereItStopped() {
        assertTrue(ApkDownload.keepPart(40_000_000, size))
        assertTrue(ApkDownload.needsMore(40_000_000, size))
        assertEquals("bytes=40000000-", ApkDownload.range(40_000_000))
        assertNull(ApkDownload.range(0))
    }

    @Test fun finishedPartIsNotDownloadedAgain() {
        assertFalse(ApkDownload.needsMore(size, size))
        assertTrue(ApkDownload.isComplete(size, size))
    }

    @Test fun wrongSizeIsNeverInstalled() {
        assertFalse(ApkDownload.isComplete(size - 1, size))
        assertFalse(ApkDownload.keepPart(size + 1, size)) // too big: start over
    }

    @Test fun unknownSizeDownloadsWhole() {
        assertTrue(ApkDownload.needsMore(5, 0))
        assertTrue(ApkDownload.isComplete(5, 0))
    }
}
