package com.myassistant.app.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppListsTest {
    private val pkg = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+")
    private val packages = AppLists.KNOWN.keys + AppLists.REELS_PKGS + AppLists.SHORT_VIDEO_PKGS + AppLists.SOCIAL_PKGS +
        AppLists.DEFAULT_BLOCKED + AppLists.KNOWN_BROWSERS + AppLists.SITE_OF.keys

    @Test fun packageNamesLookRight() {
        for (p in packages) assertTrue("bad package name: $p", pkg.matches(p))
    }

    @Test fun noDuplicatesInsideALIst() {
        for ((name, list) in mapOf(
            "REELS_PKGS" to AppLists.REELS_PKGS, "SHORT_VIDEO_PKGS" to AppLists.SHORT_VIDEO_PKGS,
            "SOCIAL_PKGS" to AppLists.SOCIAL_PKGS, "DEFAULT_BLOCKED" to AppLists.DEFAULT_BLOCKED,
            "BROWSER_NAMES" to AppLists.BROWSER_NAMES, "LIVE_NAMES" to AppLists.LIVE_NAMES,
        )) assertEquals("duplicates in $name", list.size, list.toSet().size)
    }

    @Test fun edgeCanaryIsNeverBlocked() {
        // Nova's extension lives in Edge Canary: blocking it would leave the phone with no allowed browser.
        val c = "com.microsoft.emmx.canary"
        assertFalse(c in AppLists.SHORT_VIDEO_PKGS || c in AppLists.SOCIAL_PKGS || c in AppLists.REELS_PKGS || c in AppLists.DEFAULT_BLOCKED)
    }

    @Test fun unblockedAppsAreNotInAnyBlockList() {
        val blocked = AppLists.SHORT_VIDEO_PKGS + AppLists.SOCIAL_PKGS + AppLists.REELS_PKGS + AppLists.DEFAULT_BLOCKED
        val shared = java.io.File("../modules/blocklist/main.js").readText()
        for (p in AppLists.UNBLOCKED) {
            assertFalse("$p is still blocked", p in blocked)
            assertFalse("$p is still in the shared list", "'$p'" in shared)
        }
    }

    @Test fun oldBlocksOfUnblockedAppsAreRecognised() {
        assertTrue(AppLists.isUnblocked("com.chess", "com.chess"))
        assertTrue(AppLists.isUnblocked(null, "chess"))
        assertTrue(AppLists.isUnblocked(null, "Lichess"))
        assertFalse(AppLists.isUnblocked("com.facebook.katana", "Facebook"))
        assertFalse(AppLists.isUnblocked("com.some.other", "Chess"))
        assertFalse(AppLists.isUnblocked(null, "TikTok"))
    }

    @Test fun sitesAreBareDomains() {
        for ((p, sites) in AppLists.SITE_OF) for (s in sites) {
            assertFalse("$p: $s", s.startsWith("http") || s.startsWith("www.") || s.contains('/') || s.contains(' '))
            assertTrue("$p: $s", '.' in s)
        }
    }
}
