package com.myassistant.app.core

import com.myassistant.app.BuildConfig
import com.myassistant.app.core.DevIsolation.Feature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DevIsolationTest {
    @Test fun productionAllowsEverything() {
        Feature.entries.forEach { assertTrue(it.name, DevIsolation.allowed(dev = false, optIns = "", feature = it)) }
    }

    @Test fun devIsOffByDefault() {
        Feature.entries.forEach { assertFalse(it.name, DevIsolation.allowed(dev = true, optIns = "", feature = it)) }
    }

    @Test fun devOptInsAreExplicit() {
        val opt = " Browser, background ;"
        assertTrue(DevIsolation.allowed(true, opt, Feature.BROWSER))
        assertTrue(DevIsolation.allowed(true, opt, Feature.BACKGROUND))
        assertFalse(DevIsolation.allowed(true, opt, Feature.VPN))
        assertFalse(DevIsolation.allowed(true, opt, Feature.AUTO_REPLY))
        assertFalse(DevIsolation.allowed(true, opt, Feature.TELEGRAM))
        Feature.entries.forEach { assertTrue(it.name, DevIsolation.allowed(true, "all", it)) }
    }

    @Test fun devUsesItsOwnPortAndFolder() {
        assertEquals(47613, DevIsolation.browserPort(dev = false)) // the Edge extension's fixed port
        assertEquals(47614, DevIsolation.browserPort(dev = true))
        assertEquals("Download/Nova/", DevIsolation.downloadsPath(dev = false))
        assertEquals("Download/Nova Dev/", DevIsolation.downloadsPath(dev = true))
    }

    @Test fun thisBuildFollowsItsType() {
        if (!BuildConfig.DEV) {
            // debug/release: exactly like Nova
            Feature.entries.forEach { assertTrue(it.name, DevIsolation.allowed(it)) }
            assertEquals(47613, DevIsolation.browserPort)
        } else {
            // Nova Dev: only what was opted in when building
            val opt = DevIsolation.parse(BuildConfig.DEV_OPT_INS)
            Feature.entries.forEach { assertEquals(it.name, "all" in opt || it.key in opt, DevIsolation.allowed(it)) }
            assertEquals(47614, DevIsolation.browserPort)
        }
    }
}
