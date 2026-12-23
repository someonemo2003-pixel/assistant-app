package com.myassistant.app.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Values shared with things outside the app: changing one side alone breaks Edge control or loses the user's files. */
class EdgeLinkTest {
    @Test fun bridgeListensOnThePortTheEdgeExtensionCalls() {
        assertEquals(47613, BrowserBridge.PORT)
        val js = File("../extensions/edge/background.js").readText()
        assertTrue(js.contains("'http://127.0.0.1:${BrowserBridge.PORT}'"))
    }

    @Test fun savedFilesGoToNovasDownloadsFolder() = assertEquals("Download/Nova/", NovaFiles.FOLDER)

    @Test fun extensionUpdateOnlyTouchesEdgeCanary() {
        assertTrue(EdgeUpdater.isEdge("com.microsoft.emmx.canary"))
        listOf("com.google.android.youtube", "com.microsoft.emmx", "com.whatsapp", "", null).forEach { assertFalse(EdgeUpdater.isEdge(it)) }
    }

    @Test fun automaticExtensionUpdateStartsOnlyFromTheHomeScreen() {
        assertTrue(EdgeUpdater.isHome("com.hihonor.android.launcher"))
        listOf("com.google.android.youtube", "com.microsoft.emmx.canary", "").forEach { assertFalse(EdgeUpdater.isHome(it)) }
    }
}
