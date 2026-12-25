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

    /** The popup may only ask the watch module for what the bridge lets through, and each must exist. */
    @Test fun thePopupsWatchCallsExistOnBothSides() {
        val js = File("../extensions/edge/background.js").readText()
        val module = File("../modules/watch/main.js").readText()
        val asked = Regex("""api\('/watch', \{ fn: '(\w+)'""").findAll(js).map { it.groupValues[1] }.toSet()
        assertEquals(BrowserBridge.WATCH_CALLS, asked)
        asked.forEach { assertTrue(it, module.contains("function $it(")) }
    }

    /** Edge's list of extensions opens, whatever the others are called; Nova's own can still not be removed or turned off. */
    @Test fun onlyNovasOwnExtensionIsGuarded() {
        val list = listOf("block site: site blocker & focus mode", "nova for edge", "shorts blocker (standard edition)",
            "unhook - remove youtube recommended videos", "sponsorblock for youtube - skip sponsorships", "ublock origin")
        assertFalse(EdgeGuardRules.canRemoveNova(list))
        assertFalse(EdgeGuardRules.canRemoveNova(listOf("ublock origin", "remove")))
        listOf("remove", "remove extension", "remove from microsoft edge canary", "uninstall", "turn off", "disable", "tap to turn off", "إزالة", "إزالة الإضافة",
            "إلغاء التثبيت", "تعطيل", "إيقاف التشغيل", "do you want to remove \"nova for edge\" from this browser?").forEach {
            assertTrue(it, EdgeGuardRules.canRemoveNova(listOf("nova for edge", "2.12.0", it)))
            assertTrue(it, EdgeGuardRules.canRemoveNova(list + it))
        }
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
