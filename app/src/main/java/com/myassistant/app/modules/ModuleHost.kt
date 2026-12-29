package com.myassistant.app.modules

import androidx.core.content.edit
import com.myassistant.app.core.Notices
import com.myassistant.app.update.reportTo
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.myassistant.app.ai.ProviderRouter
import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.data.AppSettings
import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.ToolRegistry
import com.myassistant.app.agent.TaskTrace
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Runs the installed modules ("قطع"): registers their tools in Nova, answers their `nova.*` calls (only what each
 * module's manifest allows), runs their scheduled jobs, and matches their ready-made commands. The core never
 * depends on a module: with every module off, Nova works as before.
 *
 * Files: filesDir/modules/<id>/current/{manifest.json, main.js} (+ prev/, the version it replaced).
 */
class ModuleHost(
    private val context: Context,
    private val tools: ToolRegistry,
    private val toolContext: ToolContext,
    private val router: ProviderRouter,
    private val settings: AppSettings,
) {
    val dir = File(context.filesDir, "modules").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("modules", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()

    class Loaded(val manifest: ModuleManifest, val source: String) {
        val commands by lazy { manifest.commands.map { c -> c to c.phrases.map(::normalize).filter(String::isNotBlank) } }
        @Volatile private var compiled: ModuleScript? = null
        fun script(bridge: ModuleScript.Bridge): ModuleScript =
            compiled ?: synchronized(this) { compiled ?: ModuleScript(manifest.id, source, bridge).also { compiled = it } }
    }

    data class Info(val manifest: ModuleManifest, val enabled: Boolean, val error: String?)

    private val loaded = ConcurrentHashMap<String, Loaded>()
    private val _list = MutableStateFlow<List<Info>>(emptyList())
    /** Installed modules, for the /modules screen. */
    val list: StateFlow<List<Info>> = _list.asStateFlow()

    /** Modules that can't be switched off (the shared block list and the strict mode are part of the protection). */
    private val REQUIRED = setOf("blocklist", "tgshield", "strict")

    fun enabled(id: String) = id in REQUIRED || prefs.getBoolean("on_$id", true)

    fun setEnabled(id: String, on: Boolean) {
        if (id in REQUIRED && !on) return
        prefs.edit { putBoolean("on_$id", on) }
        _list.value = _list.value.map { if (it.manifest.id == id) it.copy(enabled = on) else it }
        jobs.launch { reload() } // reads and compiles every module: not on the screen's thread
    }

    /** Reads every installed module from disk and (re)registers the enabled ones' tools. */
    @Synchronized
    fun reload() {
        val previous = loaded.mapValues { it.value.manifest.version }
        val next = HashMap<String, Loaded>()
        val infos = mutableListOf<Info>()
        dir.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { d ->
            val cur = File(d, "current")
            val m = runCatching { ModuleManifest.parse(File(cur, "manifest.json").readText()) }.getOrNull() ?: return@forEach
            val on = enabled(m.id)
            var err: String? = null
            if (on) {
                runCatching {
                    val l = Loaded(m, File(cur, "main.js").readText())
                    l.script(bridge) // compile now so a broken module is reported, not used
                    next[m.id] = l
                }.onFailure {
                    err = it.message ?: "خطأ"
                    com.myassistant.app.update.Reporter.report(context, "قطعة ${m.id} ${m.version} مش شغالة", it)
                }
            }
            infos += Info(m, on, err)
        }
        // Swapped in one step per module, so a call or event that comes meanwhile still finds its module.
        loaded.keys.retainAll(next.keys)
        loaded.putAll(next)
        _list.value = infos
        val core = tools.base.map { it.name }.toSet()
        tools.setExtra(
            loaded.values.flatMap { l -> l.manifest.tools.filter { it.name !in core }.map { ModuleTool(l, it) } }.distinctBy { it.name },
        )
        loaded.values.filter { previous[it.manifest.id] != it.manifest.version }.forEach { refresh(it.manifest.id) }
    }

    /** Extra lines for Nova's instructions from enabled modules. */
    fun promptLines(selected: Set<String>? = null): String = loaded.values.mapNotNull { l ->
        if (selected != null && l.manifest.tools.none { it.name in selected }) return@mapNotNull null
        l.manifest.prompt.takeIf { it.isNotBlank() }?.let { "- [${l.manifest.name}] $it" }
    }.joinToString("\n")

    // ---------- ready-made commands ----------

    data class CommandHit(val module: Loaded, val tool: ModuleManifest.ToolDef, val args: JSONObject)

    /** A module's ready-made command that matches what the user typed (no AI needed), or null. */
    fun matchCommand(text: String): CommandHit? {
        val t = normalize(text)
        if (t.isBlank()) return null
        for (l in loaded.values) for ((c, phrases) in l.commands) {
            if (phrases.any { n -> t == n || (t.contains(n) && t.length <= n.length + 10) }) {
                val def = l.manifest.tools.firstOrNull { it.name == c.tool } ?: continue
                if (def.confirm) continue // anything that needs an OK goes through the big brain
                return CommandHit(l, def, c.args)
            }
        }
        return null
    }

    suspend fun run(hit: CommandHit): String = runTool(hit.module, hit.tool, hit.args)

    /** A module's own page (its HTML), or null. */
    fun pageHtml(id: String): String? {
        val l = loaded[id] ?: return null
        val page = l.manifest.page ?: return null
        return runCatching { File(dir, "$id/current/$page").readText() }.getOrNull()
    }

    fun hasPage(id: String) = loaded[id]?.manifest?.page != null

    /** A YouTube picture for a module's page (which has no internet itself), as a data: address; "" if there's none. */
    suspend fun thumb(id: String, video: String): String = withContext(Dispatchers.IO) {
        if (loaded[id]?.manifest?.may("net") != true || !video.matches(VIDEO_ID)) return@withContext ""
        runCatching {
            val f = File(File(context.cacheDir, "thumbs").apply { mkdirs() }, "$video.jpg")
            if (!f.exists()) {
                val bytes = http.newCall(Request.Builder().url("https://i.ytimg.com/vi/$video/mqdefault.jpg").build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.byteStream()?.use { it.readNBytesCompat(THUMB_BYTES + 1) } else null
                } ?: return@runCatching ""
                if (bytes.isEmpty() || bytes.size > THUMB_BYTES) return@runCatching ""
                val part = File(f.path + "." + System.nanoTime())
                part.writeBytes(bytes)
                part.renameTo(f)
                f.parentFile?.listFiles()?.takeIf { it.size > 600 }?.sortedBy { it.lastModified() }?.take(200)?.forEach { it.delete() }
            }
            "data:image/jpeg;base64," + android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP)
        }.getOrDefault("")
    }

    fun pageTitle(id: String): String = loaded[id]?.manifest?.let { it.pageTitle ?: it.name } ?: id

    /** From the page: only the module's functions named page_… can be called. */
    suspend fun pageCall(id: String, fn: String, argsJson: String): String = withContext(Dispatchers.IO) {
        val l = loaded[id] ?: return@withContext "{\"error\":\"module not loaded\"}"
        if (!fn.matches(Regex("page_[A-Za-z0-9_]+"))) return@withContext "{\"error\":\"not a page function\"}"
        runCatching { l.script(bridge).invoke(fn, argsJson) }.getOrElse { JSONObject().put("error", it.message).toString() }
    }

    /** The few status lines a module shows on top of its settings page (null if it has none). */
    suspend fun status(id: String): String? = withContext(Dispatchers.IO) {
        val l = loaded[id] ?: return@withContext null
        val fn = l.manifest.statusFunction ?: return@withContext null
        runCatching { l.script(bridge).invoke(fn) }.getOrNull()?.takeIf { it.isNotBlank() && !it.startsWith("Error") }
    }

    private val trace = ThreadLocal<TaskTrace?>()
    private val takingPicks = Mutex()

    suspend fun runTool(l: Loaded, def: ModuleManifest.ToolDef, args: JSONObject): String = withContext(
        Dispatchers.IO + trace.asContextElement(kotlin.coroutines.coroutineContext[TaskTrace]),
    ) {
        fun invoke() = l.script(bridge).invoke(def.function, args.toString())
        val result = runCatching {
            if (def.name == "watch_suggestions") takingPicks.withLock { invoke() } else invoke()
        }
            .getOrElse {
                if (it is kotlinx.coroutines.CancellationException) throw it
                "Error: ${it.message ?: it.javaClass.simpleName}"
            }
        if (def.name == "watch_suggestions" && (result.isBlank() || result == "null" || result.startsWith("Error"))) {
            refresh(l.manifest.id)
            "لسه بجهّزلك اختيارات، اسألني تاني كمان شوية."
        } else result.ifBlank { "Done." }
    }

    inner class ModuleTool(private val l: Loaded, private val def: ModuleManifest.ToolDef) : Tool {
        override val name = def.name
        override val title = def.title
        override val description = def.description + " (module: ${l.manifest.name})"
        override val parameters = Schema.obj(
            *def.params.map { (k, v) -> k to Schema.string(v) }.toTypedArray(),
            required = def.required,
        )
        override val requiresConfirmation = def.confirm
        override val background = def.background
        override suspend fun execute(args: JSONObject, ctx: ToolContext) = runTool(l, def, args)
    }

    // ---------- settings ----------

    fun manifest(id: String): ModuleManifest? = _list.value.firstOrNull { it.manifest.id == id }?.manifest

    private fun modulePrefs(id: String) = context.getSharedPreferences("module_$id", Context.MODE_PRIVATE)

    /** A setting's value as JSON text (bound core settings come from the core). */
    fun settingJson(id: String, key: String): String {
        val def = manifest(id)?.settings?.firstOrNull { it.key == key } ?: return "null"
        def.bind?.let { b ->
            if (b.startsWith("auto_reply.") && manifest(id)?.may("reply") != true) return "null"
            if (b.startsWith("applock.") && !isAppLock(id)) return "null"
            return BINDINGS[b]?.first?.invoke(context) ?: "null"
        }
        return modulePrefs(id).getString("setting:$key", null)
            ?: def.default?.let { if (it is String) ModuleScript.quote(it) else it.toString() } ?: "null"
    }

    /** The app lock belongs to its own module only. */
    private fun isAppLock(id: String) = id == com.myassistant.app.admin.AppLock.MODULE && manifest(id)?.may("applock") == true

    fun setSetting(id: String, key: String, json: String) {
        val def = manifest(id)?.settings?.firstOrNull { it.key == key } ?: return
        def.bind?.let { b ->
            if (b.startsWith("auto_reply.") && manifest(id)?.may("reply") != true) return
            if (b.startsWith("applock.") && !isAppLock(id)) return
            BINDINGS[b]?.second?.invoke(context, json); return
        }
        modulePrefs(id).edit { putString("setting:$key", json) }
        refresh(id)
    }

    // ---------- events ----------

    /** Runs every enabled module's handler for [event] (e.g. "message") in the background. */
    fun dispatch(event: String, payload: JSONObject) {
        val targets = loaded.values.flatMap { l -> l.manifest.events.filter { it.on == event }.map { l to it } }
        if (targets.isEmpty()) return
        eventPool.execute {
            for ((l, e) in targets) {
                runCatching { l.script(bridge).invoke(e.function, payload.toString(), 60_000) }
                    .onFailure { Log.w("Modules", "${l.manifest.id}.${e.function}: ${it.message}") }
                    .reportTo(context, "قطعة ${l.manifest.id}: ${e.function} فشلت")
            }
        }
    }

    /** At most 4 events handled at once (a burst of WhatsApp messages waits its turn instead of starting a thread each). */
    private val eventPool = java.util.concurrent.Executors.newFixedThreadPool(4)

    /**
     * Asks one module's handler for [event] and waits for its answer. Null = no usable answer (off, missing, replaced
     * meanwhile, failed or slower than [timeoutMs]): the core then decides by itself. Not for the main thread.
     */
    fun ask(id: String, event: String, json: String, timeoutMs: Long): String? {
        val l = loaded[id]?.takeIf { enabled(id) } ?: return null
        val fn = l.manifest.events.firstOrNull { it.on == event }?.function ?: return null
        return runCatching { l.script(bridge).invoke(fn, json, timeoutMs) }
            .reportTo(context, "قطعة $id: $fn فشلت")
            .getOrNull()?.takeIf { enabled(id) && loaded[id] === l }
    }

    fun handles(event: String) = loaded.values.any { l -> l.manifest.events.any { it.on == event } }

    // ---------- scheduled jobs ----------

    // A refresh may queue one follow-up when taste changes during an in-flight search.
    // Never lock the foreground reader behind the scheduled/network writer.
    private val jobs = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobLocks = ConcurrentHashMap<String, Mutex>()
    private val queued = ConcurrentHashMap.newKeySet<String>()
    private val inJob = ThreadLocal<Boolean>()

    fun onOpen() = loaded.keys.forEach { refresh(it) }

    private fun refresh(id: String) {
        if (loaded[id]?.manifest?.refresh == null || inJob.get() == true || !queued.add(id)) return
        jobs.launch {
            jobLocks.computeIfAbsent(id) { Mutex() }.withLock {
                queued.remove(id)
                val l = loaded[id] ?: return@withLock
                runJob(l, l.manifest.refresh ?: return@withLock)
            }
        }
    }

    private fun runJob(l: Loaded, function: String) {
        if (loaded[l.manifest.id] !== l) return
        inJob.set(true)
        try {
            runCatching { l.script(bridge).invoke(function, timeoutMs = ModuleScript.JOB_TIMEOUT_MS) }
                .onFailure { Log.w("Modules", "${l.manifest.id}.$function: ${it.javaClass.simpleName}") }
                .reportTo(context, "قطعة ${l.manifest.id}: $function فشلت")
        } finally {
            inJob.remove()
        }
    }

    /** Different modules can make progress independently. A module's jobs and refreshes share a lock. */
    suspend fun tick() = coroutineScope {
        val now = System.currentTimeMillis()
        for (l in loaded.values) for (s in l.manifest.schedules) {
            val key = "last_${l.manifest.id}_${s.function}"
            val last = prefs.getLong(key, 0)
            val due = when {
                s.at != null -> {
                    val (h, m) = s.at.split(':').map { it.trim().toIntOrNull() ?: 0 } + listOf(0, 0)
                    val at = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, h.coerceIn(0, 23)); set(Calendar.MINUTE, m.coerceIn(0, 59))
                        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    now >= at && last < at
                }
                s.everyMinutes > 0 -> now - last >= s.everyMinutes * 60_000L
                else -> false
            }
            if (!due) continue
            launch(Dispatchers.IO) {
                jobLocks.computeIfAbsent(l.manifest.id) { Mutex() }.withLock {
                    if (prefs.getLong(key, 0) != last || loaded[l.manifest.id] !== l) return@withLock
                    prefs.edit { putLong(key, now) }
                    runJob(l, s.function)
                }
            }
        }
    }

    // ---------- the nova.* API ----------

    private val bridge = ModuleScript.Bridge { id, name, json -> answer(id, name, JSONObject(json)) }

    private fun deny(what: String) = "{\"error\":" + ModuleScript.quote("This module isn't allowed to use $what (add it to permissions).") + "}"

    private fun answer(id: String, name: String, a: JSONObject): String {
        val m = loaded[id]?.manifest ?: return "{\"error\":\"module not loaded\"}"
        return when (name) {
            "refresh" -> { refresh(id); "true" }
            "log" -> { Log.d("Module/$id", a.optString("text").take(500)); "{}" }
            "http" -> if (!m.may("net")) deny("the internet") else httpCall(id, a)
            "ai" -> if (!m.may("ai")) deny("the AI") else ModuleScript.quote(ask(a.optString("prompt"), a.optJSONObject("opts")))
            "tool" -> {
                val tool = a.optString("name")
                val t = tools.base.firstOrNull { it.name == tool } ?: tools[tool]
                when {
                    t == null -> "{\"error\":\"no tool $tool\"}"
                    !m.mayUseTool(tool) -> deny("the tool $tool")
                    t.requiresConfirmation || t.needsConfirmation(a.optJSONObject("args") ?: JSONObject(), toolContext) ->
                        deny("$tool here (it needs the user's OK; ask Nova to do it instead)")
                    t.permissions.any { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED } ->
                        "{\"error\":" + ModuleScript.quote("Nova doesn't have the Android permission for $tool yet.") + "}"
                    else -> ModuleScript.quote(runBlocking(trace.get() ?: kotlin.coroutines.EmptyCoroutineContext) {
                        withTimeout(ModuleScript.budget(30_000)) {
                            val args = a.optJSONObject("args") ?: JSONObject()
                            trace.get()?.tool(tool) { t.execute(args, toolContext) } ?: t.execute(args, toolContext)
                        }
                    })
                }
            }
            "storage.get" -> if (!m.may("storage")) deny("storage")
                else context.getSharedPreferences("module_$id", Context.MODE_PRIVATE).getString(a.optString("key"), null) ?: "null"
            "storage.set" -> if (!m.may("storage")) deny("storage") else {
                val v = a.opt("value")
                val p = context.getSharedPreferences("module_$id", Context.MODE_PRIVATE).edit()
                if (v == null || v == JSONObject.NULL) p.remove(a.optString("key")) else p.putString(a.optString("key"), JSONObject.wrap(v)?.toString() ?: v.toString())
                p.apply(); "true"
            }
            "memory" -> if (!m.may("memory")) deny("memory") else {
                val items = runBlocking { withTimeoutOrNull(ModuleScript.budget(15_000)) { toolContext.recall.memories(a.optString("query"), a.optInt("limit", 8).coerceIn(1, 20)) } }.orEmpty()
                JSONArray(items.map { it.text }).toString()
            }
            "notify" -> if (!m.may("notify")) deny("notifications") else { notify(m, a.optString("title"), a.optString("text"), a.optJSONObject("opts")); "true" }
            "settings.get" -> settingJson(id, a.optString("key"))
            "reply.away" -> if (!m.may("reply")) deny("replying") else
                com.myassistant.app.control.AutoReply.awayReply(context, a.optString("chat"), a.optBoolean("group"))?.let { ModuleScript.quote(it) } ?: "null"
            "reply.allowed" -> if (!m.may("reply")) deny("replying") else
                (com.myassistant.app.control.AutoReply.check(context, a.optString("chat"), a.optBoolean("group")) == null).toString()
            "reply.send" -> if (!m.may("reply")) deny("replying") else ModuleScript.quote(
                com.myassistant.app.control.AutoReply.send(
                    context, a.optString("chat"), a.optString("text"), a.optBoolean("group"), a.optString("app", "whatsapp"),
                    a.optString("key").ifBlank { null },
                    inApp = { chat, msg -> runBlocking { withTimeout(ModuleScript.budget(40_000)) { com.myassistant.app.control.WhatsAppSender.send(toolContext, chat, msg) } } },
                    delaySeconds = a.optInt("delay", 0),
                ),
            )
            "strict.status" -> if (!m.may("strict")) deny("the strict mode") else com.myassistant.app.focus.StrictMode.statusJson(context).toString()
            "strict.start" -> if (!m.may("strict")) deny("the strict mode") else {
                val minutes = a.optInt("minutes", 0)
                if (minutes !in 1..com.myassistant.app.focus.StrictMode.MAX_MINUTES) JSONObject().put("error", "minutes must be 1-480").toString()
                else {
                    val end = com.myassistant.app.focus.StrictMode.start(context, minutes)
                    com.myassistant.app.focus.StrictMode.statusJson(context).put("until", end).toString()
                }
            }
            "strict.configure" -> if (!m.may("strict")) deny("the strict mode") else {
                val names = a.optJSONArray("extra")?.let { x -> (0 until x.length()).map { x.optString(it) } }.orEmpty()
                val unknown = com.myassistant.app.focus.StrictMode.configure(context, a.optBoolean("whatsapp", true), a.optBoolean("telegram", true), names,
                    quran = a.optBoolean("quran", true), docs = a.optBoolean("docs", true))
                a.optJSONArray("sessions")?.let { com.myassistant.app.focus.StrictMode.setSessions(context, it) }
                com.myassistant.app.focus.StrictMode.statusJson(context).put("not_found", org.json.JSONArray(unknown)).toString()
            }
            "telegram.status", "telegram.filter_on", "telegram.chats", "telegram.chat", "telegram.leave", "telegram.block_bot",
            "telegram.packs", "telegram.remove_pack", "telegram.report" ->
                if (!m.may("telegram")) deny("the Telegram shield")
                else com.myassistant.app.telegram.TgShield.api(context, name.removePrefix("telegram."), a)
            "phone.nights" -> com.myassistant.app.control.SleepDetector.nights(context)
            "adult.matches" -> JSONObject().put("adult", com.myassistant.app.focus.AdultTrigger.matches(a.optString("text"))).toString()
            "adult.strict" -> if (!m.may("telegram") && !m.may("strict")) deny("strict mode") else {
                com.myassistant.app.focus.AdultTrigger.fire(context, a.optString("source", id).take(40)); "{\"ok\":true}"
            }
            "block.apps" -> if (!m.may("block")) deny("the block list") else {
                val items = a.optJSONArray("items")?.let { x -> (0 until x.length()).map { x.optString(it) } }.orEmpty()
                val added = com.myassistant.app.admin.DeviceOwner.forceBlock(context, items)
                JSONObject().put("added", JSONArray(added)).put("total", com.myassistant.app.admin.DeviceOwner.blocked(context).size).toString()
            }
            "applock.sync" -> if (!isAppLock(id)) deny("the app lock") else
                com.myassistant.app.admin.AppLock.sync(context, a.optJSONArray("search")?.let { x -> (0 until x.length()).map { x.optString(it) } }.orEmpty()).toString()
            "block.sites" -> if (!m.may("block")) deny("the block list") else
                JSONArray(com.myassistant.app.admin.DeviceOwner.blockedSites(context)).toString()
            // Modules run on background threads, but one long wait holds one of the 4 event threads: longer waits go in steps.
            "sleep" -> { Thread.sleep(ModuleScript.budget(a.optLong("ms", 0).coerceIn(0, MAX_SLEEP_MS))); "true" }
            "reply.answered" -> if (!m.may("reply")) deny("replying") else {
                // Did the user answer this chat themselves since [since]? (a message from them, or they opened the chat)
                val chat = com.myassistant.app.control.AutoReply.norm(a.optString("chat"))
                val since = a.optLong("since", System.currentTimeMillis())
                val replied = com.myassistant.app.control.NotificationStore.get(context)
                    .query(since - 1_000, onlyMessages = true, limit = 300)
                    .any { it.fromMe && it.time >= since && com.myassistant.app.control.AutoReply.norm(it.conversation.ifBlank { it.sender }) == chat }
                // The notification went away = they opened the chat (only knowable when the message came by notification).
                val opened = a.optString("key").isNotBlank() && !com.myassistant.app.control.AutoReply.isLive(a.optString("chat"))
                JSONObject().put("replied", replied).put("opened", opened).toString()
            }
            "browser.profiles" -> if (!m.may("browser")) deny("the browser") else com.myassistant.app.control.BrowserBridge.profilesJson().toString()
            "browser.tabs" -> if (!m.may("browser")) deny("the browser") else
                com.myassistant.app.control.BrowserBridge.tabsJson(a.optString("profile").ifBlank { null }).toString()
            "browser.run" -> if (!m.may("browser")) deny("the browser") else com.myassistant.app.control.BrowserBridge.command(
                a.optString("profile").ifBlank { null }, a.optString("cmd"), a.optJSONObject("args") ?: JSONObject(),
                ModuleScript.budget(a.optLong("timeout", 20_000).coerceIn(2_000, 45_000)),
            ).toString()
            "browser.visits" -> if (!m.may("browser")) deny("the browser") else com.myassistant.app.control.BrowserBridge
                .visitsJson(a.optString("query").ifBlank { null }, a.optInt("hours", 24), a.optInt("limit", 50)).toString()
            "browser.diagnose" -> if (!m.may("browser")) deny("the browser") else
                JSONObject().put("file", runCatching { com.myassistant.app.control.BrowserBridge.diagnose(context) }.getOrElse { "Error: ${it.message}" }).toString()
            "browser.code" -> if (!m.may("browser")) deny("the browser") else JSONObject()
                .put("code", if (a.optBoolean("new")) com.myassistant.app.control.BrowserBridge.newPairCode(context) else com.myassistant.app.control.BrowserBridge.pairCode(context))
                .put("port", com.myassistant.app.control.BrowserBridge.PORT).toString()
            "reply.log" -> if (!m.may("reply")) deny("replying") else
                JSONArray(com.myassistant.app.control.AutoReply.log(context).takeLast(a.optInt("limit", 30).coerceIn(1, 60))).toString()
            "replies.similar" -> if (!m.may("messages")) deny("reading messages") else com.myassistant.app.control.ReplyMemory.get(context).let { mem ->
                mem.toJson(mem.similar(a.optString("chat"), a.optString("text"), a.optInt("limit", 5).coerceIn(1, 10)))
            }
            "status" -> if (!m.may("status")) deny("reading your status") else
                JSONArray(com.myassistant.app.control.StatusFacts.now(context)).toString()
            "messages.inbox" -> if (!m.may("messages")) deny("reading messages") else {
                // Chats whose last message is from them (not answered yet), newest first.
                val since = System.currentTimeMillis() - a.optInt("hours", 24).coerceIn(1, 72) * 3_600_000L
                val app = a.optString("app", "whatsapp").lowercase()
                val items = com.myassistant.app.control.NotificationStore.get(context)
                    .query(since, onlyMessages = true, limit = 800)
                    .filter { app.isBlank() || it.pkg.contains(app) || it.app.lowercase().contains(app) }
                    .groupBy { com.myassistant.app.control.AutoReply.norm(it.conversation.ifBlank { it.sender }) }
                    .mapNotNull { (_, list) ->
                        val sorted = list.sortedBy { it.time }
                        val last = sorted.last()
                        if (last.fromMe) return@mapNotNull null
                        val waiting = sorted.takeLastWhile { !it.fromMe }
                        JSONObject().put("chat", last.conversation.ifBlank { last.sender }).put("text", last.text.take(300))
                            .put("time", last.time).put("count", waiting.size).put("since", waiting.first().time)
                            .put("unread", com.myassistant.app.control.AutoReply.isLive(last.conversation.ifBlank { last.sender }, app.ifBlank { "whatsapp" }))
                    }
                    .sortedByDescending { it.optLong("time") }.take(a.optInt("limit", 20).coerceIn(1, 50))
                JSONArray(items).toString()
            }
            "messages" -> if (!m.may("messages")) deny("reading messages") else {
                val chat = com.myassistant.app.control.AutoReply.norm(a.optString("chat"))
                val items = com.myassistant.app.control.NotificationStore.get(context)
                    .query(System.currentTimeMillis() - 3 * 86_400_000L, onlyMessages = true, limit = 400)
                    .filter { com.myassistant.app.control.AutoReply.norm(it.conversation.ifBlank { it.sender }) == chat }
                    .sortedBy { it.time }.takeLast(a.optInt("limit", 12).coerceIn(1, 40))
                JSONArray(items.map { JSONObject().put("sender", it.sender).put("text", it.text).put("time", it.time).put("fromMe", it.fromMe) }).toString()
            }
            else -> "{\"error\":\"unknown call $name\"}"
        }
    }

    private fun httpCall(id: String, a: JSONObject): String {
        val url = a.optString("url")
        if (!url.startsWith("https://")) return "{\"error\":\"only https addresses\"}"
        val b = Request.Builder().url(url)
        a.optJSONObject("headers")?.let { h -> h.keys().forEach { k -> b.header(k, h.optString(k)) } }
        if (a.optString("method") == "POST") {
            b.post(a.optString("body").toRequestBody((a.optJSONObject("headers")?.optString("Content-Type") ?: "application/json").toMediaTypeOrNull()))
        }
        val call = http.newCall(b.build())
        val cap = when {
            id == "watch" && inJob.get() == true -> 7_000L
            id == "rates" -> 7_000L
            else -> 30_000L
        }
        call.timeout().timeout(ModuleScript.budget(cap), TimeUnit.MILLISECONDS)
        call.execute().use { r ->
            val body = r.body?.byteStream()?.use { s -> s.readNBytesCompat(1_000_000) }?.toString(Charsets.UTF_8).orEmpty()
            return JSONObject().put("status", r.code).put("body", body).toString()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < max) {
            val n = read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun ask(prompt: String, opts: JSONObject?): String = runBlocking(trace.get() ?: kotlin.coroutines.EmptyCoroutineContext) {
        val fast = opts?.optBoolean("fast") == true
        // A module may name the model to use (e.g. its settings page lets the user pick one); unknown → normal choice.
        val chosen = opts?.optString("model").orEmpty().takeIf { it.isNotBlank() && it != "auto" && it in router.ids() }
        val preferred = chosen ?: (if (fast) settings.effectiveAction() else settings.effectiveChat()).ifEmpty { null }
        val then = listOfNotNull(settings.effectiveAction().ifEmpty { null }, "groq", "gemini").filter { it != preferred }
        withTimeout(ModuleScript.budget(opts?.optLong("timeoutMs", 60_000)?.coerceIn(1_000, 60_000) ?: 60_000)) {
            router.complete(
                opts?.optString("system").orEmpty().ifBlank { "You are Nova, a helpful assistant. Answer briefly." },
                listOf(ChatMessage(role = Role.USER, text = prompt.take(20_000))), emptyList(), preferred, then,
                background = chosen == null && inJob.get() == true,
            ).text.trim()
        }
    }

    /** Brains the user can pick on a settings page ("model" fields): id to name. */
    fun models(): List<Pair<String, String>> = router.ids().map { id -> id to (router.nameOf(id) ?: id) }

    /** How long to wait after the last message in a chat before modules react (some people send several lines). */
    fun settleMs(event: String): Long {
        val waits = loaded.values.flatMap { l ->
            l.manifest.events.filter { it.on == event }.map { e ->
                val chosen = if (l.manifest.settings.any { it.key == "wait_seconds" }) settingJson(l.manifest.id, "wait_seconds") else "null"
                (chosen.trim('"').toDoubleOrNull() ?: e.settleSeconds) * 1000
            }
        }
        return (waits.minOrNull() ?: 3000.0).toLong().coerceIn(0, 60_000)
    }

    /** A tap on a module notification's button: runs the module's act_… function with the button's value. */
    suspend fun actionCall(id: String, fn: String, arg: String): String = withContext(Dispatchers.IO) {
        val l = loaded[id] ?: return@withContext ""
        if (!fn.matches(Regex("act_[A-Za-z0-9_]+")) || !enabled(id)) return@withContext ""
        runCatching { l.script(bridge).invoke(fn, JSONObject().put("value", arg).toString()) }.getOrDefault("")
    }

    /**
     * opts (optional): page=true → a tap opens the module's page; actions=[{label, fn, value}] → up to 3 buttons, each
     * running the module's act_<fn> with {value}; tag → one notification per tag (a new one replaces the old).
     */
    private fun notify(m: ModuleManifest, title: String, text: String, opts: JSONObject? = null) {
        if (!Notices.ready(context, CHANNEL, "القطع")) return
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title.ifBlank { m.name }.take(80))
            .setContentText(text.take(200))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.take(1000)))
            .setAutoCancel(true)
        val nid = 6000 + ((m.id + opts?.optString("tag").orEmpty()).hashCode() and 0xfff)
        if (opts?.optBoolean("page") == true && m.page != null) {
            val open = android.content.Intent(context, com.myassistant.app.MainActivity::class.java)
                .putExtra("open_screen", "page:${m.id}")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
            n.setContentIntent(android.app.PendingIntent.getActivity(context, nid, open,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT))
        }
        val actions = opts?.optJSONArray("actions")
        if (actions != null) for (i in 0 until minOf(3, actions.length())) {
            val act = actions.optJSONObject(i) ?: continue
            val fn = "act_" + act.optString("fn").removePrefix("act_")
            val intent = android.content.Intent(context, ModuleActionReceiver::class.java)
                .putExtra("module", m.id).putExtra("fn", fn).putExtra("value", act.optString("value")).putExtra("nid", nid)
            val pi = android.app.PendingIntent.getBroadcast(context, nid * 10 + i, intent,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            n.addAction(0, act.optString("label").take(30), pi)
        }
        Notices.post(context, nid, n.build())
    }

    companion object {
        private const val CHANNEL = "modules"
        private const val MAX_SLEEP_MS = 15_000L

        val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
        private const val THUMB_BYTES = 200_000

        /** Core settings a module's settings page may show and edit (read, write as JSON text). */
        val BINDINGS: Map<String, Pair<(Context) -> String, (Context, String) -> Unit>> = mapOf(
            "auto_reply.on" to Pair(
                { c -> com.myassistant.app.control.AutoReply.enabled(c).toString() },
                { c, v -> com.myassistant.app.control.AutoReply.setEnabled(c, v.trim() == "true") },
            ),
            "auto_reply.people" to Pair(
                { c -> JSONArray(com.myassistant.app.control.AutoReply.people(c)).toString() },
                { c, v ->
                    val want = runCatching { JSONArray(v) }.getOrNull()?.let { a -> (0 until a.length()).map { a.optString(it).trim() } }
                        ?.filter { it.isNotEmpty() } ?: return@Pair
                    com.myassistant.app.control.AutoReply.people(c).forEach { com.myassistant.app.control.AutoReply.remove(c, it) }
                    want.forEach { com.myassistant.app.control.AutoReply.add(c, it) }
                },
            ),
            "auto_reply.away" to Pair(
                { c -> JSONArray(com.myassistant.app.control.AutoReply.awayRules(c)).toString() },
                { c, v ->
                    val rules = runCatching { JSONArray(v) }.getOrNull()?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: return@Pair
                    com.myassistant.app.control.AutoReply.setAwayRules(c, rules)
                },
            ),
            "applock.store" to Pair(
                { c -> com.myassistant.app.admin.StoreGate.locked(c).toString() },
                { c, v -> com.myassistant.app.admin.StoreGate.setLocked(c, v.trim() == "true") },
            ),
            "applock.apps" to Pair(
                { c -> JSONArray(com.myassistant.app.admin.AppLock.names(c)).toString() },
                { c, v ->
                    val names = runCatching { JSONArray(v) }.getOrNull()?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: return@Pair
                    com.myassistant.app.admin.AppLock.setNames(c, names)
                },
            ),
        )

        /** Loose Arabic/English matching for ready-made commands. */
        fun normalize(s: String): String = s.lowercase()
            .replace(Regex("[\\u064B-\\u0652\\u0640]"), "")
            .replace(Regex("[إأآا]"), "ا").replace('ى', 'ي').replace('ة', 'ه')
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
    }
}
