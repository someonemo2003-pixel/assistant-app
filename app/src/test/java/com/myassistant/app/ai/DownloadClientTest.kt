package com.myassistant.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadClientTest {
    /** The update APK and the meaning model take minutes on a slow network; a limit on the whole request cut them. */
    @Test fun bigDownloadsHaveNoTotalLimit() {
        assertEquals(0, Http.downloads.callTimeoutMillis)
        assertTrue("a stalled download must still end", Http.downloads.readTimeoutMillis in 1..90_000)
    }

    @Test fun modelRequestsKeepTheirLimitAndTheConnectionsAreShared() {
        assertEquals(100_000, Http.client.callTimeoutMillis)
        assertSame(Http.client.dns, Http.downloads.dns)
        assertSame(Http.client.connectionPool, Http.downloads.connectionPool)
    }
}
