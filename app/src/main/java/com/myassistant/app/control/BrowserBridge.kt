package com.myassistant.app.control

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import kotlinx.coroutines.launch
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
@SuppressLint("StaticFieldLeak") // app is only ever the application context
object BrowserBridge {
    /** Fixed: the Edge extension has the same number (extensions/edge/background.js). */
    const val PORT = 47613
    private const val POLL_MS = 25_000L
    internal val WATCH_CALLS = setOf("page_edge", "page_add", "page_open")

    class Profile(val id: String) {
        @Volatile var name: String = ""
        @Volatile var email: String = ""
        @Volatile var lastSeen: Long = 0
        @Volatile var tabs: JSONArray = JSONArray()
        @Volatile var active: JSONObject? = null
        @Volatile var version: String = ""
        @Volatile var stats: JSONObject = JSONObject()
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
        prefs().edit { putString("code", code) }
        return code
    }

    fun newPairCode(ctx: Context): String {
        if (!::app.isInitialized) app = ctx.applicationContext
        prefs().edit { remove("code") }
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
        prefs().edit { putString("profiles", a.toString()) }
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
            "POST" to "/visits" -> visits(json)
            "POST" to "/update" -> updateRequest(json)
            "POST" to "/watch" -> watch(json)
            "POST" to "/alert" -> {
                // The extension saw a porn site or search: strict mode (the user asked for it).
                if (json.optString("why") == "adult") com.myassistant.app.focus.AdultTrigger.fire(app, "edge")
                JSONObject().put("ok", true)
            }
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
        j.optString("version").takeIf { it.isNotBlank() }?.let { p.version = it.take(20) }
        saveProfiles()
        // The popup asks "is there an update?": look for a newer extension with the modules (at most every 20 minutes).
        (app as? com.myassistant.app.AssistantApp)?.graph?.moduleUpdater?.let { u ->
            if (System.currentTimeMillis() - u.lastCheck() > 20 * 60_000) {
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { runCatching { u.check() } }
            }
        }
        return JSONObject().put("ok", true).put("latest", EdgeExtension.latestVersion(app))
    }

    /** «حدّث» in the extension: Nova opens its chat and does the update there (build in Termux, install with the screen). */
    private fun updateRequest(j: JSONObject): JSONObject {
        val have = j.optString("version")
        val bundled = EdgeExtension.latestVersion(app)
        if (bundled.isBlank() || !com.myassistant.app.modules.ModuleManifest.newer(bundled, have)) {
            return JSONObject().put("ok", false).put("error", "دي آخر نسخة عند نوفا ($bundled). حدّث نوفا الأول لو فيه نسخة أجدد.")
        }
        val i = com.myassistant.app.MainActivity.askIntent(app, "حدّث إضافة Edge لنسخة $bundled (أنا طالب ده من زرار التحديث في الإضافة)")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val ok = runCatching { app.startActivity(i) }.isSuccess || runCatching {
            com.myassistant.app.terminal.Termux.notifyDone(app, "تحديث إضافة Edge", "افتح نوفا وقوله: «حدّث إضافة Edge».")
        }.isSuccess
        return JSONObject().put("ok", ok)
    }

    /** The popup's «أتفرج على إيه»: its lists, and links sent to it, without opening Nova. Only these functions of that module. */
    private fun watch(j: JSONObject): JSONObject {
        val fn = j.optString("fn").takeIf { it in WATCH_CALLS } ?: return JSONObject().put("error", "not allowed")
        val modules = (app as? com.myassistant.app.AssistantApp)?.graph?.modules ?: return JSONObject().put("error", "not ready")
        val args = j.optJSONObject("args") ?: JSONObject()
        if (fn == "page_open") args.put("mark", true) // it's already open in Edge
        val r = kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeoutOrNull(25_000L) { modules.pageCall("watch", fn, args.toString()) }
        } ?: return JSONObject().put("error", "timeout")
        return runCatching { JSONObject(r) }.getOrDefault(JSONObject().put("error", "no answer"))
    }

    private fun report(j: JSONObject): JSONObject {
        val p = profileOf(j)
        j.optJSONArray("tabs")?.let { p.tabs = it }
        j.optString("version").takeIf { it.isNotBlank() }?.let { p.version = it.take(20); maybeOfferUpdate(it) }
        j.optJSONObject("stats")?.let { p.stats = it; prefs().edit { putString("stats_" + p.id, it.toString()) } }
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

    /** Once per new version: "a newer Edge extension is ready — tell Nova to update it". */
    private fun maybeOfferUpdate(have: String) {
        val bundled = EdgeExtension.latestVersion(app)
        if (bundled.isBlank() || !com.myassistant.app.modules.ModuleManifest.newer(bundled, have)) return
        EdgeUpdater.markPending(app, bundled)
    }

    // ---------- every page the user opened (kept on the phone, newest 20 000) ----------

    private fun visitsFile() = java.io.File(app.filesDir, "edge_visits.jsonl")

    @Synchronized
    private fun visits(j: JSONObject): JSONObject {
        val p = profileOf(j)
        val list = j.optJSONArray("visits") ?: return JSONObject().put("ok", true)
        val f = visitsFile()
        f.appendText(buildString {
            for (i in 0 until list.length()) {
                val v = list.optJSONObject(i) ?: continue
                append(JSONObject().put("at", v.optLong("at")).put("url", v.optString("url").take(500))
                    .put("title", v.optString("title").take(150)).put("profile", p.name.ifBlank { p.id }).toString()).append('\n')
            }
        })
        if (f.length() > 6_000_000) runCatching {
            val keep = f.readLines().takeLast(20_000)
            f.writeText(keep.joinToString("\n", postfix = "\n"))
        }
        return JSONObject().put("ok", true)
    }

    /** Opened pages, newest first, optionally only the last [hours] or matching [query]. */
    fun visitsJson(query: String?, hours: Int, limit: Int): JSONArray {
        val f = visitsFile()
        if (!::app.isInitialized || !f.exists()) return JSONArray()
        val since = System.currentTimeMillis() - hours.coerceIn(1, 24 * 90) * 3_600_000L
        val q = query?.trim()?.lowercase().orEmpty()
        val out = JSONArray()
        f.readLines().asReversed().asSequence()
            .mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
            .takeWhile { it.optLong("at") >= since }
            .filter { q.isEmpty() || it.optString("url").lowercase().contains(q) || it.optString("title").lowercase().contains(q) }
            .take(limit.coerceIn(1, 2000))
            .forEach { out.put(it) }
        return out
    }

    fun anyOnline() = profiles.values.any { online(it) }

    /** What the extension blocked so far, all profiles together (adult, social, shorts, channel, emptyClosed). */
    fun blockStats(): Map<String, Int> {
        val out = HashMap<String, Int>()
        profiles.values.forEach { p ->
            val s = if (p.stats.length() > 0) p.stats else runCatching { JSONObject(prefs().getString("stats_" + p.id, "{}")!!) }.getOrDefault(JSONObject())
            s.keys().forEach { k -> out[k] = (out[k] ?: 0) + s.optInt(k) }
        }
        return out
    }
    fun hasProfiles() = profiles.isNotEmpty()

    /**
     * A diagnosis file inside the app (not in Downloads): what each Edge profile's extension reports (version, what Edge allows it, what it
     * blocked, errors), the link, the protection state, and the pages opened in the last 7 days. For the user to share.
     */
    fun diagnose(ctx: Context): String {
        if (!::app.isInitialized) app = ctx.applicationContext
        val now = System.currentTimeMillis()
        val ext = JSONArray()
        profiles.values.filter { online(it) }.forEach { p ->
            ext.put(JSONObject().put("profile", p.name.ifBlank { p.id }).put("report", command(p.id, "diag", JSONObject(), 15_000)))
        }
        val report = JSONObject()
            .put("made", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(now)))
            .put("nova", runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "")
            .put("android", android.os.Build.VERSION.RELEASE).put("phone", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
            .put("bridge", JSONObject().put("running", server?.isClosed == false).put("port", PORT))
            .put("profiles", JSONArray(profiles.values.map { p ->
                JSONObject().put("name", p.name).put("email", p.email).put("online", online(p)).put("lastSeen", p.lastSeen)
                    .put("extension", p.version).put("tabs", p.tabs.length())
            }))
            .put("extensions", ext)
            .put("protection", com.myassistant.app.admin.ProtectionLock.status(app))
            .put("visits7days", visitsJson(null, 24 * 7, 2000))
        val name = "nova-edge-diagnosis-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date(now)) + ".json"
        // Inside the app only (it lists the pages opened): other apps can't read it; the user shares it from the chat.
        val f = java.io.File(com.myassistant.app.core.Attachments.privateDir(app), name)
        f.writeText(report.toString(2))
        return f.absolutePath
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
