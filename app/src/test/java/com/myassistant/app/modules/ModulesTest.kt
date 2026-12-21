package com.myassistant.app.modules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class ModulesTest {
    private class Watch(clock: String = "") : ModuleScript.Bridge {
        val store = mutableMapOf<String, String>()
        val calls = mutableListOf<String>()
        var slow = 0L
        var offline = false
        var savedBeforeAi = false
        val script = ModuleScript("watch", listOf("../modules/watch/main.js", "modules/watch/main.js")
            .map { java.io.File(it) }.first { it.exists() }.readText() + "\n" + clock, this)

        override fun call(moduleId: String, name: String, argsJson: String): String {
            calls += name
            val a = org.json.JSONObject(argsJson)
            val key = a.optString("key")
            if (name in setOf("http", "ai", "browser.run")) Thread.sleep(slow)
            return when (name) {
                "storage.get" -> store[key] ?: "null"
                "storage.set" -> { store[key] = a.opt("value").toString(); "true" }
                "settings.get" -> if (key == "interests") """["علوم","تاريخ"]""" else "null"
                "memory" -> "[]"
                "browser.run" -> """{"error":"Edge offline"}"""
                "ai" -> {
                    savedBeforeAi = savedBeforeAi || store.keys.any { it.startsWith("pool_") }
                    if (offline) """{"error":"offline"}""" else ModuleScript.quote("2 | مفيد")
                }
                "http" -> {
                    if (offline) return """{"status":503}"""
                    val items = (1..25).joinToString(",") {
                        """{"videoRenderer":{"videoId":"video_$it","title":{"simpleText":"علوم $it"},"lengthText":{"simpleText":"8:00"},"ownerText":{"runs":[{"text":"channel $it"}]}}}"""
                    }
                    org.json.JSONObject().put("status", 200).put("body", "[$items]").toString()
                }
                else -> "null"
            }
        }
    }

    @Test fun watchEmptyIsLocalAndNeverNull() {
        val w = Watch().apply { slow = 350 }
        val start = System.nanoTime()
        val answer = w.script.invoke("suggest")
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("refresh" in w.calls)
        assertTrue(answer.isNotBlank() && !answer.contains("null") && !answer.startsWith("Error"))
        assertTrue(w.calls.none { it in setOf("http", "ai", "browser.run", "memory") })
        assertTrue(ms < 1000)
    }

    @Test fun watchDeadlineCannotBeSwallowed() {
        val w = Watch().apply { slow = 250 }
        val result = runCatching { w.script.invoke("every15", "{}", 100) }
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("too long"))
        assertTrue(result.exceptionOrNull() is ModuleScript.ScriptError)
        assertTrue(w.store["stash"].isNullOrBlank() || w.store["stash"] == "null")
    }

    @Test fun watchRefillAndNextThree() {
        val w = Watch().apply { slow = 40 }
        w.script.invoke("every15", timeoutMs = ModuleScript.JOB_TIMEOUT_MS)
        assertTrue(w.savedBeforeAi)
        for (duration in listOf(10, 20, 45)) for (mood in listOf("night", "day")) {
            val pool = org.json.JSONObject(w.store.getValue("pool_${duration}_$mood")).getJSONArray("picks")
            assertTrue(pool.length() in 20..30)
            assertEquals("video_2", pool.getJSONObject(0).getString("id"))
            for (i in 0 until pool.length()) for (key in listOf("title", "channel", "length", "url", "why"))
                assertTrue(pool.getJSONObject(i).getString(key).isNotBlank())
        }
        w.calls.clear()
        fun ids(answer: String) = answer.lines().filter { it.startsWith("VIDEO:") }
            .map { org.json.JSONObject(it.removePrefix("VIDEO:")).getString("id") }
        val first = ids(w.script.invoke("suggest"))
        val next = ids(w.script.invoke("suggest", """{"fresh":"yes"}"""))
        assertEquals(3, first.size)
        assertEquals(3, next.size)
        assertEquals(6, (first + next).distinct().size)
        assertTrue(w.calls.none { it in setOf("http", "ai", "browser.run") })
        assertTrue(w.script.invoke("openPick", """{"n":"2"}""").contains(next[1]))
    }

    @Test fun staleLegacyPoolSurvivesFailedRefreshAndTasteChanges() {
        val w = Watch().apply { offline = true }
        val videos = (1..10).joinToString(",") {
            """{"id":"old_$it","title":"title $it","channel":"ch$it","length":"6:00","url":"https://www.youtube.com/watch?v=old_$it"}"""
        }
        w.store["stash"] = """{"minutes":20,"at":1,"key":"old","picks":[$videos]}"""
        w.store["seen"] = """["old_1"]"""
        w.store["excluded"] = """[{"id":"old_2","reason":"مش بحبه"}]"""
        w.store["blocked_cache"] = """[{"name":"ch3"}]"""
        w.store["history"] = """[{"id":"old_4"}]"""
        w.script.invoke("taste", """{"dislikes":"ch5"}""")
        w.script.invoke("feedback", """{"liked":"no","video":"title 6"}""")
        w.script.invoke("refill", timeoutMs = ModuleScript.JOB_TIMEOUT_MS)
        w.calls.clear()
        val answer = w.script.invoke("suggest")
        assertTrue(answer, answer.contains("old_7") && answer.contains("old_8") && answer.contains("old_9"))
        assertTrue(w.calls.none { it in setOf("http", "ai", "browser.run") })
    }

    @Test fun watchAtNightFiltersOldPicksAndNotifiesOnlyOnce() {
        val w = Watch("nova.now = function() { return new Date(2026, 10, 17, 20, 15).getTime(); };")
        w.offline = true
        val videos = listOf("AI-generated film", "كورس تاريخ", "قصة #shorts", "عن مصر", "رحلة", "بودكاست").mapIndexed { i, title ->
            """{"id":"pick_$i","title":"$title","channel":"ch$i","length":"٦:١٠"}"""
        }
        w.store["pool_20_night"] = """{"at":1,"picks":[${videos.joinToString(",")}]}"""
        repeat(2) { w.script.invoke("every15", timeoutMs = ModuleScript.JOB_TIMEOUT_MS) }
        assertEquals(1, w.calls.count { it == "notify" })
        val cards = w.script.invoke("suggest")
        assertEquals(3, cards.lines().count { it.startsWith("VIDEO:") })
        assertTrue(cards.contains("pick_3") && cards.contains("pick_4") && cards.contains("pick_5"))
        val remaining = org.json.JSONObject(w.store.getValue("pool_20_night")).getJSONArray("picks")
        assertEquals(0, remaining.length())
    }

    @Test fun watchQueuesAfterPreferenceChangesAndPreservesReasons() {
        val w = Watch()
        w.script.invoke("taste", """{"likes":"قصص"}""")
        w.script.invoke("feedback", """{"video":"foo","liked":"no"}""")
        w.script.invoke("exclude", """{"id":"abc12345","title":"foo","reason":"مكرر"}""")
        assertTrue(w.script.invoke("excludedList").contains("مكرر"))
        assertEquals(3, w.calls.count { it == "refresh" })
        assertTrue(w.calls.none { it in setOf("http", "ai", "browser.run") })
    }

    @Test fun evenAScriptCatchingBridgeErrorsCannotIgnoreDeadline() {
        val s = ModuleScript("test", """function run() { try { nova.sleep(100); } catch(e) {} return 'late'; }""") { _,_,_ ->
            Thread.sleep(3000)
            "true"
        }
        val start = System.nanoTime()
        val error = runCatching { s.invoke("run", timeoutMs = 100) }.exceptionOrNull()
        assertTrue((System.nanoTime() - start) / 1_000_000 < 1500)
        assertFalse(Thread.currentThread().isInterrupted)
        assertTrue(error is ModuleScript.ScriptError && error.message.orEmpty().contains("too long"))
    }

    private val manifest = """
        {"id":"rates","name":"أسعار","version":"1.2.0","api":1,
         "permissions":["net","tools:get_location","bogus"],
         "tools":[{"name":"exchange_rate","title":"سعر","description":"d","params":{"from":"x"},"required":["from"],"function":"rate"}],
         "commands":[{"phrases":["سعر الدولار"],"tool":"exchange_rate","args":{"from":"USD"}}],
         "schedules":[{"function":"tick","every_minutes":60}]}
    """.trimIndent()

    @Test fun parsesManifest() {
        val m = ModuleManifest.parse(manifest)
        assertEquals("rates", m.id)
        assertTrue(m.may("net"))
        assertFalse(m.may("bogus"))
        assertTrue(m.mayUseTool("get_location"))
        assertFalse(m.mayUseTool("send_sms"))
        assertEquals("rate", m.tools.single().function)
        assertEquals(60, m.schedules.single().everyMinutes)
    }

    @Test fun parsesSettings() {
        val m = ModuleManifest.parse(java.io.File("../modules/autoreply/manifest.json").readText())
        val keys = m.settings.map { it.key }
        assertTrue("on" in keys && "people" in keys && "away" in keys)
        val away = m.settings.first { it.key == "away" }
        assertEquals("auto_reply.away", away.bind)
        assertEquals(listOf("when", "from", "to", "days", "text", "scope"), away.fields.map { it.key })
        assertEquals("fast", m.settings.first { it.key == "mode" }.default)
        assertEquals("model", m.settings.first { it.key == "model" }.type)
        assertEquals(2.0, m.events.single().settleSeconds, 0.0)
        assertEquals("message", m.events.single().on)
        assertTrue(m.may("status") && m.may("messages"))
        assertEquals("10", m.settings.first { it.key == "cancel_seconds" }.default)
        assertEquals(listOf("person", "relation", "nickname", "notes"), m.settings.first { it.key == "profiles" }.fields.map { it.key })
        assertEquals(15, m.schedules.single().everyMinutes)
        assertTrue(m.tools.any { it.function == "personTool" })
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsBadId() {
        ModuleManifest.parse("""{"id":"../x"}""")
    }

    @Test fun versions() {
        assertTrue(ModuleManifest.newer("1.2.10", "1.2.9"))
        assertFalse(ModuleManifest.newer("1.2.0", "1.2"))
        assertFalse(ModuleManifest.newer("1.0", "2.0"))
    }

    @Test fun signature() {
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val data = "{\"modules\":[]}".toByteArray()
        val sig = Signature.getInstance("SHA256withECDSA").run { initSign(kp.private); update(data); sign() }
        val pub = Base64.getEncoder().encodeToString(kp.public.encoded)
        val s = Base64.getEncoder().encodeToString(sig)
        assertTrue(ModuleSignature.verify(data, s, pub))
        assertFalse(ModuleSignature.verify("{\"modules\":[1]}".toByteArray(), s, pub))
        assertFalse(ModuleSignature.verify(data, s)) // a random key isn't the owner's
    }

    @Test fun scriptRunsSandboxed() {
        val calls = mutableListOf<String>()
        val s = ModuleScript("t", """
            function hi(a) { const n = [1, 2].map(x => x * 2); return 'ok ' + a.name + ' ' + n.join(','); }
            function net(a) { var r = nova.http.get('https://x.test'); return r.status; }
            function escape(a) { try { return String(java.lang.Runtime.getRuntime()); } catch (e) { return 'blocked'; } }
            function obj(a) { return { a: 1 }; }
            function loop(a) { while (true) {} }
        """.trimIndent()) { _, name, json -> calls += name; if (name == "http") "{\"status\":200,\"body\":\"\"}" else "{}" }
        assertEquals("ok Ali 2,4", s.invoke("hi", "{\"name\":\"Ali\"}"))
        assertEquals("200", s.invoke("net"))
        assertEquals("blocked", s.invoke("escape"))
        assertEquals("{\"a\":1}", s.invoke("obj"))
        val t = System.currentTimeMillis()
        assertTrue(runCatching { s.invoke("loop", "{}", 500) }.isFailure)
        assertTrue(System.currentTimeMillis() - t < 5_000)
        assertEquals(listOf("http"), calls)
    }

    @Test fun normalizesArabic() {
        assertEquals(ModuleHost.normalize("سعر الدولار؟"), ModuleHost.normalize("سِعر الدولار"))
    }
}
