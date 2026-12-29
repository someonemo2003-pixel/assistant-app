package com.myassistant.app.modules

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppLockModuleTest {
    private fun status(answer: JSONObject?, before: String = ""): String {
        val js = File("../modules/applock/main.js").readText()
        return ModuleScript("applock", js + "\n" + before) { _, name, args ->
            assertEquals("applock.sync", name)
            assertTrue(JSONObject(args).getJSONArray("search").length() > 0)
            answer.toString()
        }.invoke("statusText")
    }

    private fun phone(store: Boolean, usage: Boolean, vararg apps: String) =
        JSONObject().put("store", store).put("usage_access", usage).put("apps", JSONArray(apps.toList())).put("problems", JSONArray())

    @Test fun saysWhatIsLocked() {
        assertEquals("🔓 مفيش تطبيقات مقفولة", status(phone(store = false, usage = false)))
        assertEquals("🔒 المقفول: Google Play، يوتيوب", status(phone(true, true, "يوتيوب")))
        assertTrue("القفل مش شغال" in status(phone(true, false)))
        assertTrue("ما اتقفلش «x»: ليه" in status(phone(false, true).put("problems", JSONArray(listOf("«x»: ليه")))))
    }

    @Test fun waitsForANewerNova() = assertEquals("محتاجة تحديث نوفا الأول", status(null, "nova = { applock: undefined };"))

    @Test fun manifestAsksOnlyForTheLock() {
        val m = ModuleManifest.parse(File("../modules/applock/manifest.json").readText())
        assertEquals(setOf("applock"), m.permissions)
        assertTrue(m.tools.isEmpty() && m.commands.isEmpty() && m.schedules.isEmpty())
        assertTrue(m.settings.all { it.bind in ModuleHost.BINDINGS })
    }
}
