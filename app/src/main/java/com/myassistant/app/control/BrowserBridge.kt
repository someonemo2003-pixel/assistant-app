package com.myassistant.app.control

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The link between Nova and the "Nova for Edge" extension (Edge Canary on this phone). A tiny HTTP server on
 * 127.0.0.1 only (nothing outside the phone can reach it). The extension — one copy per Edge profile — proves itself
 * with the pairing code the user copied from Nova, reports its tabs, and long-polls for commands (open, read page,
 * click…), sending each result back. Web pages can't use it: requests from a web origin are refused.
 */
object BrowserBridge {
    const val PORT = 47613
    private const val POLL_MS = 25_000L

    class Profile(val id: String) {
        @Volatile var name: String = ""
        @Volatile var email: String = ""
        @Volatile var lastSeen: Long = 0
        @Volatile var tabs: JSONArray = JSONArray()
        @Volatile var active: JSONObject? = null
        val queue = LinkedBlockingQueue<JSONObject>()
    }

    private val profiles = ConcurrentHashMap<String, Profile>()
    private val waiting = ConcurrentHashMap<Long, SynchronousQueue<JSONObject>>()
    private val ids = AtomicLong(1)
    @Volatile private var server: ServerSocket? = null
    private lateinit var app: Context

    private fun prefs() = app.getSharedPreferences("browser_bridge", Context.MODE_PRIVATE)

    /** The code the user types into the extension once (per phone). */
    fun pairCode(ctx: Context): String {
        if (!::app.isInitialized) app = ctx.applicationContext
        prefs().getString("code", null)?.let { return it }
        val r = SecureRandom()
        val code = (1..8).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"[r.nextInt(32)] }.joinToString("")
        prefs().edit().putString("code", code).apply()
        return code
    }

    fun newPairCode(ctx: Context): String {
        if (!::app.isInitialized) app = ctx.applicationContext
        prefs().edit().remove("code").apply()
        profiles.clear()
        return pairCode(ctx)
    }

    @Synchronized
    fun start(ctx: Context) {
        app = ctx.applicationContext
        if (server?.isClosed == false) return
        pairCode(app)
        // Remembered profiles (names), so Nova knows them even before Edge says hello again.
        runCatching {
            val saved = JSONArray(prefs().getString("profiles", "[]"))
            for (i in 0 until saved.length()) {
                val o = saved.getJSONObject(i)
                profiles.getOrPut(o.getString("id")) { Profile(o.getString("id")) }.apply {
                    name = o.optString("name"); email = o.optString("email"); lastSeen = o.optLong("lastSeen")
                }
            }
        }
        val s = runCatching { ServerSocket(PORT, 16, InetAddress.getByName("127.0.0.1")) }.getOrNull() ?: return
        server = s
        Thread({
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: continue
                Thread({ runCatching { handle(c) }; runCatching { c.close() } }, "edge-bridge-conn").apply { isDaemon = true }.start()
            }
        }, "edge-bridge").apply { isDaemon = true }.start()
    }

    private fun saveProfiles() {
        val a = JSONArray()
        profiles.values.forEach { p ->
            a.put(JSONObject().put("id", p.id).put("name", p.name).put("email", p.email).put("lastSeen", p.lastSeen))
        }
        prefs().edit().putString("profiles", a.toString()).apply()
    }

    // ---------- HTTP ----------

    private fun handle(c: Socket) {
        c.soTimeout = 35_000
        val inp = BufferedInputStream(c.getInputStream())
        val head = readHead(inp) ?: return
        val lines = head.split("\r\n")
        val (method, path) = lines.first().split(' ').let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "/") }
        val headers = lines.drop(1).mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }.toMap()
        val len = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 2_000_000) ?: 0
        val body = ByteArray(len).also { b -> var r = 0; while (r < len) { val n = inp.read(b, r, len - r); if (n < 0) break; r += n } }
        val origin = headers["origin"].orEmpty()
        // Only the extension (or no origin at all) — never a web page.
        if (origin.isNotEmpty() && !origin.startsWith("chrome-extension://") && !origin.startsWith("extension://")) {
            return respond(c, 403, JSONObject().put("error", "forbidden"))
        }
        val json = runCatching { JSONObject(String(body, Charsets.UTF_8).ifBlank { "{}" }) }.getOrDefault(JSONObject())
        if (json.optString("code") != pairCode(app)) return respond(c, 401, JSONObject().put("error", "bad pairing code"))
        val out = when (method to path.substringBefore('?')) {
            "POST" to "/hello" -> hello(json)
            "POST" to "/report" -> report(json)
            "POST" to "/next" -> next(json)
            "POST" to "/result" -> result(json)
            else -> JSONObject().put("error", "unknown")
        }
        respond(c, 200, out)
    }

    private fun readHead(inp: BufferedInputStream): String? {
        val buf = ByteArrayOutputStream()
        var last4 = 0
        while (buf.size() < 16_384) {
            val b = inp.read()
            if (b < 0) return null
            buf.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) return buf.toString("UTF-8")
        }
        return null
    }

    private fun respond(c: Socket, code: Int, body: JSONObject) {
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        val o = c.getOutputStream()
        o.write(("HTTP/1.1 $code OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray())
        o.write(bytes)
        o.flush()
    }

    private fun profileOf(j: JSONObject): Profile {
        val id = j.optString("profile").take(64).ifBlank { "default" }
        return profiles.getOrPut(id) { Profile(id) }.also { it.lastSeen = System.currentTimeMillis() }
    }

    private fun hello(j: JSONObject): JSONObject {
        val p = profileOf(j)
        j.optString("name").takeIf { it.isNotBlank() }?.let { p.name = it.take(40) }
        j.optString("email").takeIf { it.isNotBlank() }?.let { p.email = it.take(80) }
        saveProfiles()
        return JSONObject().put("ok", true)
    }

    private fun report(j: JSONObject): JSONObject {
        val p = profileOf(j)
        j.optJSONArray("tabs")?.let { p.tabs = it }
        p.active = j.optJSONObject("active")
        return JSONObject().put("ok", true)
    }

    /** Long poll: the next command for this profile, or nothing after ~25 s. */
    private fun next(j: JSONObject): JSONObject {
        val p = profileOf(j)
        val cmd = p.queue.poll(POLL_MS, TimeUnit.MILLISECONDS)
        p.lastSeen = System.currentTimeMillis()
        return cmd ?: JSONObject().put("none", true)
    }

    private fun result(j: JSONObject): JSONObject {
        waiting.remove(j.optLong("id"))?.offer(j.optJSONObject("result") ?: JSONObject().put("error", j.optString("error", "no result")))
        return JSONObject().put("ok", true)
    }

    // ---------- for Nova ----------

    private fun online(p: Profile) = System.currentTimeMillis() - p.lastSeen < 90_000

    fun profilesJson(): JSONArray = JSONArray(profiles.values.sortedByDescending { it.lastSeen }.map { p ->
        JSONObject().put("id", p.id).put("name", p.name.ifBlank { p.email.ifBlank { p.id } }).put("email", p.email)
            .put("online", online(p)).put("tabs", p.tabs.length()).put("lastSeen", p.lastSeen)
    })

    /** Picks a profile by name, email or id; else the one used most recently. */
    fun pick(q: String?): Profile? {
        val all = profiles.values.sortedByDescending { it.lastSeen }
        if (q.isNullOrBlank()) return all.firstOrNull { online(it) } ?: all.firstOrNull()
        val s = q.trim().lowercase()
        return all.firstOrNull { it.id == q || it.name.lowercase() == s || it.email.lowercase() == s }
            ?: all.firstOrNull { it.name.lowercase().contains(s) || it.email.lowercase().contains(s) }
    }

    fun tabsJson(q: String?): JSONObject {
        val p = pick(q) ?: return JSONObject().put("error", "No Edge profile is connected yet.")
        return JSONObject().put("profile", p.name.ifBlank { p.id }).put("online", online(p)).put("tabs", p.tabs).put("active", p.active ?: JSONObject.NULL)
    }

    /** Sends a command to the extension of a profile and waits for its answer. */
    fun command(q: String?, cmd: String, args: JSONObject, timeoutMs: Long = 20_000): JSONObject {
        val p = pick(q) ?: return JSONObject().put("error", "No Edge profile is connected. Ask the user to open Edge Canary (the Nova extension connects by itself).")
        if (!online(p)) return JSONObject().put("error", "Edge (${p.name.ifBlank { p.id }}) isn't running right now. Ask the user to open Edge Canary.")
        val id = ids.getAndIncrement()
        val box = SynchronousQueue<JSONObject>()
        waiting[id] = box
        p.queue.offer(JSONObject().put("id", id).put("cmd", cmd).put("args", args))
        val r = box.poll(timeoutMs, TimeUnit.MILLISECONDS)
        waiting.remove(id)
        return r ?: JSONObject().put("error", "Edge didn't answer in time.")
    }
}
