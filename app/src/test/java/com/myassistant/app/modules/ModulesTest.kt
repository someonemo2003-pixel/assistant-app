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
