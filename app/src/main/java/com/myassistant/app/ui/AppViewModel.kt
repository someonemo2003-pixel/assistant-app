package com.myassistant.app.ui

import android.app.Application
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myassistant.app.AssistantApp
import com.myassistant.app.ai.ProviderConfig
import com.myassistant.app.ai.ProviderFactory
import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.fast.Experience
import com.myassistant.app.memory.MemoryItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** How many of the latest chat messages Nova is given each turn (older ones are found by searching the chat). */
private const val HISTORY = 300

enum class Screen { Chat, Settings, Memory, Learned, Permissions, BlockApps, Browser, Web, Modules, ModuleSettings, TelegramShield, ModulePage }

class ConfirmRequest(val text: String, val answer: (Boolean) -> Unit)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = (app as AssistantApp).graph
    val providerStore = graph.providers
    val tools = graph.tools
    val modules = graph.modules
    val moduleUpdater = graph.moduleUpdater
    /** Which module's settings page is open. */
    var moduleSettingsId by mutableStateOf<String?>(null)
    /** Which module's own page is open (Screen.ModulePage). */
    var pageModuleId by mutableStateOf<String?>(null)
    fun openPage(id: String) { pageModuleId = id; screen = Screen.ModulePage }
    val settings = graph.settings
    val meaningState = graph.meaning.state

    val messages = mutableStateListOf<ChatMessage>()
    /** Files picked for the next message. */
    val attachments = mutableStateListOf<com.myassistant.app.core.Attachment>()

    /** «استبعاد» on a suggested video: never again, and the reason is kept so the picks learn (and for later review). */
    fun excludeVideo(v: VideoPick, reason: String, wholeChannel: Boolean) {
        viewModelScope.launch {
            val tool = graph.tools["watch_exclude"] ?: run { notice = "موديول «اتفرج على إيه» مش شغال"; return@launch }
            val args = org.json.JSONObject().put("id", v.id.ifBlank { v.url }).put("title", v.title).put("channel", v.channel)
                .put("reason", reason).put("block_channel", if (wholeChannel) "yes" else "no")
            val r = runCatching { withContext(Dispatchers.IO) { tool.execute(args, graph.toolContext) } }.getOrElse { "Error: ${it.message}" }
            if (r.startsWith("Error")) notice = "مقدرتش أستبعده: $r"
        }
    }

    fun attach(uris: List<android.net.Uri>) {
        viewModelScope.launch {
            for (u in uris.take(10)) {
                runCatching { withContext(Dispatchers.IO) { com.myassistant.app.core.Attachments.import(getApplication(), u) } }
                    .onSuccess { attachments += it }
                    .onFailure { notice = "مقدرتش أضيف الملف: ${it.message}" }
            }
        }
    }
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var confirmRequest by mutableStateOf<ConfirmRequest?>(null)
        private set
    var screen by mutableStateOf(Screen.Chat)

    /** A new phone sees the setup wizard until it's finished (an install already in use never does). */
    var setupDone by mutableStateOf(com.myassistant.app.setup.Setup.done(app))

    /** Which setup panel the Settings screen shows: providers | gmail | backup. */
    var setupSection by mutableStateOf("providers")

    /** Address for Nova's browser page to open next. */
    var webUrl by mutableStateOf<String?>(null)

    init {
        viewModelScope.launch {
            UiRequests.open.collect { s ->
                if (s == null) return@collect
                when (s) {
                    "permissions" -> screen = Screen.Permissions
                    "learned" -> screen = Screen.Learned
                    "data" -> screen = Screen.Memory
                    "web" -> screen = Screen.Web
                    "modules" -> screen = Screen.Modules
                    "telegram" -> screen = Screen.TelegramShield
                    "health" -> openPage("health")
                    else -> if (s.startsWith("page:")) openPage(s.removePrefix("page:"))
                        else if (s.startsWith("web:")) { webUrl = s.removePrefix("web:"); screen = Screen.Web }
                        else { setupSection = s; screen = Screen.Settings }
                }
                UiRequests.consume()
            }
        }
    }

    /** Nova's one chat (created the first time). */
    private suspend fun mainId(): Long {
        currentConversation?.let { return it }
        val id = withContext(Dispatchers.IO) { graph.chats.mainConversation() }
        currentConversation = id
        graph.toolContext.currentConversation = id
        return id
    }

    private var olderCursor: com.myassistant.app.data.ChatStore.Cursor? = null
    /** True while there are older messages not loaded yet. */
    var hasOlder by mutableStateOf(false)
        private set
    private var loadingOlder = false

    /** Scrolled up near the top of what's loaded: the next 100 older messages. */
    fun loadOlder() {
        val cursor = olderCursor ?: return
        if (loadingOlder) return
        loadingOlder = true
        viewModelScope.launch {
            try {
                val id = mainId()
                val p = withContext(Dispatchers.IO) { runCatching { graph.chats.page(id, cursor) }.getOrNull() } ?: return@launch
                val have = messages.mapTo(HashSet()) { it.id }
                messages.addAll(0, p.messages.filter { it.id !in have })
                olderCursor = p.older
                hasOlder = p.older != null
            } finally {
                loadingOlder = false
            }
        }
    }

    val memories = mutableStateListOf<MemoryItem>()
    val experiences = mutableStateListOf<Experience>()

    /** Nova's one chat (null until it is first opened). */
    var currentConversation by mutableStateOf<Long?>(null)
        private set

    /** Short info line, e.g. "اتحفظ ٣ معلومات جديدة في الذاكرة". */
    var notice by mutableStateOf<String?>(null)

    init {
        // The one chat: its newest page now, older pages when scrolled up.
        viewModelScope.launch {
            val id = runCatching { mainId() }.getOrNull() ?: return@launch
            val first = withContext(Dispatchers.IO) { runCatching { graph.chats.page(id) }.getOrNull() } ?: return@launch
            val have = messages.mapTo(HashSet()) { it.id }
            messages.addAll(0, first.messages.filter { it.id !in have })
            olderCursor = first.older
            hasOlder = first.older != null
        }
        // Notifications, reports and notes written into the chat from elsewhere show up live.
        viewModelScope.launch {
            com.myassistant.app.data.ChatLog.added.collect { m -> if (messages.none { it.id == m.id }) messages += m }
        }
    }

    private var job: Job? = null

    // ---- Voice ----

    val listener = com.myassistant.app.voice.Listener(app)
    val speaker = com.myassistant.app.voice.Speaker(app)
    /** True while a spoken back-and-forth is going on. */
    var voiceMode by mutableStateOf(false)
        private set
    /** Set by the activity when the app was opened from the mic shortcut/tile/assist button. */
    var listenRequest by mutableStateOf(0)
    var foreground = true

    fun startListening() {
        if (busy) return
        speaker.stop()
        listener.clearError()
        voiceMode = true
        screen = Screen.Chat
        listener.start { text ->
            if (text == null) {
                voiceMode = false
            } else if (isGoodbye(text)) {
                voiceMode = false
                speaker.speak("تمام، أنا هنا لو احتجتني.")
            } else {
                send(text, spoken = true)
            }
        }
    }

    fun stopVoice() {
        voiceMode = false
        listener.stop()
        speaker.stop()
    }

    private fun isGoodbye(t: String): Boolean {
        val w = t.trim().trimEnd('.', '!', '؟').lowercase()
        return w in setOf("خلاص", "شكرا", "شكراً", "شكرا ليك", "متشكر", "باي", "سلام", "مع السلامة", "اسكت", "بس", "stop", "bye")
    }

    /** After a spoken request: read the answer aloud, then (hands-free) listen again. */
    private fun afterVoiceTurn(startIndex: Int) {
        val reply = messages.drop(startIndex).lastOrNull { it.role == Role.ASSISTANT && it.text.isNotBlank() }?.text
            ?: error?.let { "حصلت مشكلة: $it" }
        val again: () -> Unit = {
            if (voiceMode && settings.handsFree.value && foreground) {
                startListening()
            } else {
                voiceMode = false
            }
        }
        if (reply != null && settings.speakReplies.value) speaker.speak(reply) { again() } else again()
    }

    override fun onCleared() {
        listener.stop()
        speaker.shutdown()
    }

    fun send(text: String, spoken: Boolean = false) {
        val t = text.trim()
        val files = attachments.toList()
        if (t.isEmpty() && files.isEmpty()) return
        if (busy) { notice = "نوفا لسه شغال على اللي قبلها — استنى يخلص أو دوس ⏹ وابعت تاني"; return }
        if (t.startsWith("/") && files.isEmpty()) { runCommand(t); return }
        if (!spoken) stopVoice()
        val startIndex = messages.size
        error = null
        notice = null
        attachments.clear()
        job = viewModelScope.launch {
            busy = true
            val userMsg = if (files.isEmpty()) ChatMessage(role = Role.USER, text = t) else {
                val A = com.myassistant.app.core.Attachments
                val pics = withContext(Dispatchers.IO) { A.images(getApplication(), files) }
                val forModel = withContext(Dispatchers.IO) { A.forModel(t, files) }
                ChatMessage(
                    role = Role.USER, text = forModel,
                    raw = buildMap {
                        put(com.myassistant.app.core.SHOWN_KEY, t)
                        put(com.myassistant.app.core.FILES_KEY, A.filesJson(files))
                        if (pics.isNotEmpty()) put(com.myassistant.app.core.IMAGES_KEY, org.json.JSONArray(pics.map { it.absolutePath }).toString())
                    },
                )
            }
            messages += userMsg
            try {
                val convId = mainId()
                persist(convId, userMsg)
                runAgent(convId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "حصل خطأ"
            } finally {
                busy = false
                if (spoken && voiceMode) afterVoiceTurn(startIndex)
            }
        }
    }

    /** The answer as it's being written (shown in the chat until the finished message arrives). */
    var streaming by mutableStateOf("")
        private set
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Runs Nova on the chat as it is now (after a new message, an edit, or "answer again"). */
    private suspend fun runAgent(convId: Long) {
        busy = true
        streaming = ""
        com.myassistant.app.agent.AgentStatus.start()
        try {
            graph.toolContext.currentConversation = convId
            val sink = com.myassistant.app.ai.StreamSink { t -> main.post { if (busy) streaming = t } }
            withContext(sink) {
                graph.agent.run(
                    // Only the recent part goes to the model (it keeps its own window); the chat itself never shrinks.
                    history = messages.takeLast(HISTORY).toMutableList(),
                    emit = { main.post { streaming = "" }; streaming = ""; messages += it; persist(convId, it) },
                    confirm = { askConfirm(it) },
                    mode = settings.chatMode.value,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Never let a bug in one answer close the app.
            error = (e.message ?: e.javaClass.simpleName).ifBlank { "حصل خطأ" }
            if (e !is com.myassistant.app.ai.NoProvidersException) com.myassistant.app.update.Reporter.report(getApplication(), "الرد فشل", e)
        } finally {
            busy = false
            streaming = ""
            main.post { streaming = "" }
            com.myassistant.app.agent.AgentStatus.done()
            confirmRequest = null
            graph.indexSoon()
            extractMemorySoon(convId)
        }
    }

    /**
     * Lasting facts go to memory a bit at a time: only messages newer than the last read, once there are enough of
     * them, in the background.
     */
    private fun extractMemorySoon(convId: Long) {
        if (!settings.autoMemory.value) return
        graph.appScope.launch(Dispatchers.IO) {
            val store = graph.chats
            val fresh = runCatching { store.since(convId, store.extractedUpTo) }.getOrNull() ?: return@launch
            if (fresh.count { it.role == Role.USER } < 6) return@launch
            val saved = runCatching { graph.memoryExtractor.extract(fresh) }.getOrNull() ?: return@launch
            store.extractedUpTo = fresh.last().createdAt
            if (saved > 0) withContext(Dispatchers.Main) { notice = "اتحفظ $saved معلومة جديدة في الذاكرة" }
        }
    }

    /** ⚡ quick actions: a tool straight away (no AI in between), a message to Nova, or a /command. */
    fun quick(q: QuickAction) {
        q.command?.let { runCommand(it); return }
        q.ask?.let { send(it); return }
        val name = q.tool ?: return
        if (busy) { notice = "نوفا لسه شغال على اللي قبلها"; return }
        val tool = graph.tools[name] ?: run { notice = "«${q.label}» مش متاح (الموديول بتاعه مقفول؟)"; return }
        job = viewModelScope.launch {
            busy = true
            streaming = ""
            com.myassistant.app.agent.AgentStatus.start()
            com.myassistant.app.agent.AgentStatus.set(q.label + "…")
            try {
                val convId = mainId()
                val u = ChatMessage(role = Role.USER, text = q.emoji + " " + q.label)
                messages += u
                persist(convId, u)
                val r = runCatching { withContext(Dispatchers.IO) { tool.execute(org.json.JSONObject(), graph.toolContext) } }
                    .getOrElse { "Error: ${it.message}" }
                val text = if (r.startsWith("Error")) "مقدرتش: ${r.removePrefix("Error:").trim()}"
                    else r.removePrefix("Tell the user:").removePrefix("Tell the user (Arabic):").trim()
                val m = ChatMessage(role = Role.ASSISTANT, text = text, providerName = "⚡ ${q.label}")
                messages += m
                persist(convId, m)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = e.message ?: "حصل خطأ"
            } finally {
                busy = false
                com.myassistant.app.agent.AgentStatus.done()
            }
        }
    }

    /** ↻ under the last answer: the last message is asked again and the new answer comes below (nothing is deleted). */
    fun regenerate() {
        if (busy) return
        val last = messages.lastOrNull { it.role == Role.USER } ?: return
        error = null
        job = viewModelScope.launch {
            val convId = mainId()
            val again = last.copy(id = java.util.UUID.randomUUID().toString(), createdAt = System.currentTimeMillis())
            messages += again
            persist(convId, again)
            runAgent(convId)
        }
    }

    /** Text to put back in the input box (editing a message). */
    var draft by mutableStateOf<String?>(null)

    /** Long-press «عدّل» on one of your messages: its text (and files) go back to the input to send again as a new message; the old one stays. */
    fun editMessage(m: ChatMessage) {
        if (busy) return
        attachments.clear()
        attachments += com.myassistant.app.core.Attachments.filesOf(m).filter { java.io.File(it.path).exists() }
        draft = m.raw[com.myassistant.app.core.SHOWN_KEY] ?: m.text
    }

    /** Chat commands that open a page ("/blockapps" …). The command and what it did stay in the chat. */
    fun runCommand(text: String) {
        val cmd = text.trim().substringBefore(' ').lowercase()
        val known = SlashCommands.all.firstOrNull { it.command == cmd }
        notice = null
        log(ChatMessage(role = Role.USER, text = text.trim()))
        fun opened() = say("فتحت «${known?.title ?: cmd}»")

        when (known?.command) {
            "/models" -> { modelPickerRequest = true; opened() }
            "/modules" -> { screen = Screen.Modules; opened() }
            "/tasks" -> { setupSection = "tasks"; screen = Screen.Settings; opened() }
            "/backup" -> { setupSection = "backup"; screen = Screen.Settings; opened() }
            "/memory" -> { screen = Screen.Memory; opened() }
            "/learned" -> { screen = Screen.Learned; opened() }
            "/permissions" -> { screen = Screen.Permissions; opened() }
            "/telegram" -> { screen = Screen.TelegramShield; opened() }
            "/health" -> { openPage("health"); opened() }
            "/adb" -> say(com.myassistant.app.admin.BankPause.openAdb(getApplication()))
            "/bank" -> say(com.myassistant.app.admin.BankPause.setup(getApplication()), "🏦 البنوك")
            "/setup" -> { getApplication<android.app.Application>().getSharedPreferences("setup", android.content.Context.MODE_PRIVATE).edit().putInt("step", 0).apply(); setupDone = false; screen = Screen.Chat; say("بدأت الإعداد من الأول") }
            "/keys", "/providers" -> { setupSection = ""; screen = Screen.Settings; opened() }
            "/update" -> {
                say("بدوّر على تحديث…", "⬆️ التحديث")
                viewModelScope.launch {
                    say(runCatching { com.myassistant.app.update.Updater.checkAndInstall(getApplication()) }
                        .getOrElse { "مقدرتش أشوف التحديثات دلوقتي" }, "⬆️ التحديث")
                }
            }
            "/auto" -> { settings.setChatMode(com.myassistant.app.agent.ChatMode.AUTO); say("الوضع: تلقائي") }
            "/talk" -> { settings.setChatMode(com.myassistant.app.agent.ChatMode.TALK); say("الوضع: كلام بس") }
            "/phone" -> { settings.setChatMode(com.myassistant.app.agent.ChatMode.PHONE); say("الوضع: التحكم في الموبايل") }
            "/code" -> { settings.setChatMode(com.myassistant.app.agent.ChatMode.CODE); say("الوضع: OpenCode") }
            else -> say("مفيش أمر اسمه $cmd. اكتب / علشان تشوف الأوامر.")
        }
    }

    /** A line from a /command (or the app itself) that stays in the chat like any answer. */
    private fun say(text: String, from: String = "⚙️ أمر") {
        if (text.isNotBlank()) log(ChatMessage(role = Role.ASSISTANT, text = text.trim(), providerName = from))
    }

    /** Lets messages logged one after another be saved in the same order. */
    private val logLock = kotlinx.coroutines.sync.Mutex()

    /** Shows [m] in the chat now and saves it (in the background, in order). */
    private fun log(m: ChatMessage) {
        messages += m
        viewModelScope.launch { logLock.withLock { persist(mainId(), m) } }
    }

    /** "/models" asks the chat screen to open the model menu. */
    var modelPickerRequest by mutableStateOf(false)

    // ---- /blockapps ----

    data class AppRow(
        val name: String,
        val pkg: String?,
        val cat: com.myassistant.app.admin.AppCat,
        val blocked: Boolean,
        val installed: Boolean,
        val icon: androidx.compose.ui.graphics.ImageBitmap?,
    )

    var appRows by mutableStateOf<List<AppRow>>(emptyList())
        private set
    var appsLoading by mutableStateOf(false)
        private set

    fun loadApps() {
        val ctx = getApplication<Application>()
        appsLoading = true
        viewModelScope.launch {
            appRows = withContext(Dispatchers.IO) {
                val DO = com.myassistant.app.admin.DeviceOwner
                val cats = com.myassistant.app.admin.AppCategories
                val pm = ctx.packageManager
                val browsers = DO.browserPackages(ctx)
                fun icon(pkg: String) = runCatching {
                    pm.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
                }.getOrNull()
                val blocked = DO.blocked(ctx)
                val launcher = pm.queryIntentActivities(
                    android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0,
                ).map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }
                    .filter { (p, _) ->
                        p != ctx.packageName && runCatching {
                            pm.getApplicationInfo(p, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0
                        }.getOrDefault(false)
                    }
                val blockedRows = blocked.map { b ->
                    val inst = b.pkg != null && launcher.any { it.first == b.pkg }
                    AppRow(b.name, b.pkg, cats.of(ctx, b.pkg, b.name, browsers), true, inst, b.pkg?.takeIf { inst }?.let(::icon))
                }
                val free = launcher.filter { (p, label) -> blocked.none { it.pkg == p || (it.pkg == null && it.name.equals(label, true)) } }
                    .map { (p, label) -> AppRow(label, p, cats.of(ctx, p, label, browsers), false, true, icon(p)) }
                (blockedRows + free).sortedBy { it.name.lowercase() }
            }
            appsLoading = false
        }
    }

    /** Blocks for good (there is no unblock), then refreshes the page. */
    fun blockApp(name: String, pkg: String?) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            notice = withContext(Dispatchers.IO) { com.myassistant.app.admin.DeviceOwner.block(ctx, name, pkg) }
            loadApps()
        }
    }

    fun moveApp(row: AppRow, cat: com.myassistant.app.admin.AppCat) {
        com.myassistant.app.admin.AppCategories.move(getApplication(), row.pkg ?: row.name, cat)
        appRows = appRows.map { if (it === row) it.copy(cat = cat) else it }
    }

    /** One quick answer about a web page (Ask Nova in the browser): fast brains first. */
    suspend fun askAboutPage(system: String, user: String): String {
        val reply = graph.router.complete(
            system, listOf(com.myassistant.app.core.ChatMessage(role = com.myassistant.app.core.Role.USER, text = user)), emptyList(),
            preferred = "gemini", then = listOfNotNull(settings.effectiveAction().ifEmpty { null }),
        )
        return reply.text.trim()
    }

    fun stop() {
        stopVoice()
        job?.cancel()
    }

    private suspend fun persist(convId: Long, m: ChatMessage) {
        withContext(Dispatchers.IO) { runCatching { graph.chats.addMessage(convId, m) } }
    }

    /** True while the OpenCode model list is being read from Termux. */
    var opencodeLoading by mutableStateOf(false)
        private set
    var opencodeError by mutableStateOf<String?>(null)
        private set

    fun refreshOpencodeModels() {
        if (opencodeLoading) return
        opencodeLoading = true
        opencodeError = null
        viewModelScope.launch {
            val app = getApplication<Application>()
            val list = runCatching { com.myassistant.app.terminal.OpenCode.models(app) }.getOrDefault(emptyList())
            if (list.isEmpty()) opencodeError = "مقدرتش أجيب الموديلات. اتأكد إن OpenCode متجهّز في Termux."
            else settings.setOpencodeModels(list)
            opencodeLoading = false
        }
    }

    // ---- Gmail hub + daily report ----

    val mailEmail = graph.mail.email
    fun mailHasPassword() = graph.mail.hasPassword()

    /** Saves the settings and tests the login; returns a message for the user. */
    suspend fun saveAndTestMail(email: String, password: String?): String {
        graph.mail.save(email, password)
        val c = graph.mail.client() ?: return "اكتب الإيميل والـ App Password"
        return withContext(Dispatchers.IO) {
            try {
                "✓ اتصل بنجاح — في صندوق الوارد ${c.test()} رسالة"
            } catch (e: javax.mail.AuthenticationFailedException) {
                "✗ الدخول فشل: راجع الإيميل والـ App Password (لازم التحقق بخطوتين يكون مفعّل)"
            } catch (e: Exception) {
                "✗ مشكلة في الاتصال: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun disconnectMail() = graph.mail.clear()

    var reportOn by mutableStateOf(com.myassistant.app.mail.DailyReport.enabled(app))
        private set
    var reportHour by mutableStateOf(com.myassistant.app.mail.DailyReport.hour(app))
        private set
    var reportMinute by mutableStateOf(com.myassistant.app.mail.DailyReport.minute(app))
        private set

    fun setReport(on: Boolean, hour: Int = reportHour, minute: Int = reportMinute) {
        reportOn = on; reportHour = hour; reportMinute = minute
        com.myassistant.app.mail.DailyReport.configure(getApplication(), on, hour, minute)
    }

    var reportSources by mutableStateOf(com.myassistant.app.mail.DailyReport.sources(app))
        private set

    fun toggleReportSource(k: String) {
        val s = reportSources.toMutableSet().apply { if (!add(k)) remove(k) }
        reportSources = s
        com.myassistant.app.mail.DailyReport.setSources(getApplication(), s)
    }

    data class ChatAccount(val pkg: String, val app: String, val raw: String, val label: String, val custom: String?, val count: Int)

    val chatAccounts = mutableStateListOf<ChatAccount>()

    fun loadAccounts() {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val list = withContext(Dispatchers.IO) {
                val all = com.myassistant.app.control.NotificationStore.get(ctx).accounts()
                all.filter { (pa, _, _) -> pa.first in com.myassistant.app.control.Accounts.WHATSAPP || all.count { it.first.first == pa.first } > 1 }
                    .map { (pa, acc, n) ->
                        ChatAccount(pa.first, pa.second, acc, com.myassistant.app.control.Accounts.label(ctx, pa.first, pa.second, acc),
                            com.myassistant.app.control.Accounts.customName(ctx, pa.first, acc), n)
                    }
            }
            chatAccounts.clear(); chatAccounts.addAll(list)
        }
    }

    fun renameAccount(a: ChatAccount, name: String) {
        com.myassistant.app.control.Accounts.rename(getApplication(), a.pkg, a.raw, name)
        loadAccounts()
    }

    /** Builds and shows the report right now (to try it). */
    fun reportNow() {
        notice = "بيجهّز التقرير…"
        graph.appScope.launch {
            val ctx = getApplication<Application>()
            val msg = try {
                com.myassistant.app.mail.DailyReport.deliver(ctx, com.myassistant.app.mail.DailyReport.build(ctx))
                "التقرير جاهز — هتلاقيه في الإشعارات وفي الشات"
            } catch (e: Exception) {
                "معرفتش أعمل التقرير: ${e.message}"
            }
            withContext(Dispatchers.Main) { notice = msg }
        }
    }

    // ---- Meaning model ----

    fun downloadMeaningModel() {
        graph.appScope.launch {
            graph.meaning.download()
            runCatching { graph.recall.backfill() }
        }
    }

    fun deleteMeaningModel() {
        graph.appScope.launch { graph.meaning.delete() }
    }

    // ---- Data hub: expenses, reminders, places, backup ----

    val expenses = mutableStateListOf<com.myassistant.app.finance.Expense>()
    var expenseMonthOffset by mutableStateOf(0)
        private set

    fun loadExpenses(monthOffset: Int = expenseMonthOffset) {
        expenseMonthOffset = monthOffset
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val list = withContext(Dispatchers.IO) {
                runCatching { com.myassistant.app.finance.ExpenseSync.scanSms(ctx) }
                val (from, to) = com.myassistant.app.finance.monthRange(monthOffset)
                com.myassistant.app.finance.ExpenseStore.get(ctx).list(from, to)
            }
            expenses.clear(); expenses.addAll(list)
        }
    }

    fun setExpenseCategory(id: Long, category: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { com.myassistant.app.finance.ExpenseStore.get(getApplication()).setCategory(id, category) }
            val i = expenses.indexOfFirst { it.id == id }
            if (i >= 0) expenses[i] = expenses[i].copy(category = category)
        }
    }

    fun deleteExpense(id: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { com.myassistant.app.finance.ExpenseStore.get(getApplication()).delete(id) }
            expenses.removeAll { it.id == id }
        }
    }

    val reminders = mutableStateListOf<com.myassistant.app.reminders.Reminder>()
    val places = mutableStateListOf<com.myassistant.app.reminders.SavedPlace>()

    fun loadReminders() {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val (r, p) = withContext(Dispatchers.IO) {
                val st = com.myassistant.app.reminders.ReminderStore.get(ctx)
                st.all() to st.places()
            }
            reminders.clear(); reminders.addAll(r)
            places.clear(); places.addAll(p)
        }
    }

    fun deleteReminder(r: com.myassistant.app.reminders.Reminder) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            withContext(Dispatchers.IO) {
                com.myassistant.app.reminders.ReminderScheduler.cancel(ctx, r)
                com.myassistant.app.reminders.ReminderStore.get(ctx).delete(r.id)
            }
            reminders.removeAll { it.id == r.id }
        }
    }

    fun deletePlace(name: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { com.myassistant.app.reminders.ReminderStore.get(getApplication()).deletePlace(name) }
            places.removeAll { it.name == name }
        }
    }

    fun exportBackup(uri: android.net.Uri) {
        viewModelScope.launch {
            notice = try {
                val n = withContext(Dispatchers.IO) { com.myassistant.app.data.Backup.export(getApplication(), uri) }
                "اتحفظت النسخة الاحتياطية ($n ملف)"
            } catch (e: Exception) {
                "معرفتش أحفظ النسخة: ${e.message}"
            }
        }
    }

    /** Returns true if the app must restart. */
    suspend fun importBackup(uri: android.net.Uri): String = try {
        val n = withContext(Dispatchers.IO) { com.myassistant.app.data.Backup.restore(getApplication(), uri) }
        "OK:$n"
    } catch (e: Exception) {
        "ERR:${e.message}"
    }

    // ---- What the fast brain learned ----

    fun loadExperiences() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { graph.experience.all() }
            experiences.clear()
            experiences.addAll(list)
        }
    }

    fun deleteExperience(id: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { graph.experience.delete(id) }
            experiences.removeAll { it.id == id }
        }
    }

    private suspend fun askConfirm(text: String): Boolean = suspendCancellableCoroutine { cont ->
        // If the assistant is working inside another app, bring ours back so the user sees the question.
        runCatching {
            val app = getApplication<Application>()
            app.startActivity(
                android.content.Intent(app, com.myassistant.app.MainActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }
        screen = Screen.Chat
        confirmRequest = ConfirmRequest(text) { ok ->
            confirmRequest = null
            if (cont.isActive) cont.resume(ok)
        }
    }

    // ---- Providers ----

    fun saveProvider(config: ProviderConfig, newKey: String?) {
        providerStore.upsert(config)
        if (!newKey.isNullOrBlank()) providerStore.setApiKey(config.id, newKey)
    }

    fun deleteProvider(id: String) = providerStore.remove(id)
    fun moveProvider(id: String, delta: Int) = providerStore.move(id, delta)
    fun toggleProvider(config: ProviderConfig, enabled: Boolean) = providerStore.upsert(config.copy(enabled = enabled))

    /** Sends a tiny message to check the provider works; a short line for the user. */
    suspend fun testProvider(config: ProviderConfig, typedKey: String?): String {
        val key = typedKey?.takeIf { it.isNotBlank() } ?: providerStore.apiKey(config.id) ?: return "اكتب مفتاح الـ API الأول"
        if (config.model.isBlank()) return "اختار موديل الأول"
        val start = System.currentTimeMillis()
        return try {
            val r = withContext(Dispatchers.IO) {
                com.myassistant.app.ai.ProviderFactory.create(config, key.trim()).complete(
                    "Answer in one short Arabic sentence.",
                    listOf(com.myassistant.app.core.ChatMessage(role = com.myassistant.app.core.Role.USER, text = "قول أهلًا")),
                    emptyList(),
                )
            }
            val secs = (System.currentTimeMillis() - start) / 100 / 10.0
            "شغال ✓ في $secs ثانية: " + r.text.trim().take(80)
        } catch (e: Exception) {
            "مش شغال: " + (e.message ?: "خطأ").take(180)
        }
    }

    /** Same service (and key), another model: a copy to edit. */
    fun duplicateProvider(c: ProviderConfig): ProviderConfig {
        val copy = c.copy(id = "custom-" + com.myassistant.app.core.newId(), name = c.name + " (2)", builtIn = false)
        providerStore.upsert(copy)
        return copy
    }

    suspend fun fetchModels(config: ProviderConfig, typedKey: String?): List<String> {
        val key = typedKey?.takeIf { it.isNotBlank() } ?: providerStore.apiKey(config.id)
            ?: throw IllegalStateException("اكتب مفتاح الـ API الأول")
        return ProviderFactory.create(config, key.trim()).listModels()
    }

    // ---- Memory ----

    fun loadMemories() {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) { graph.memory.recent(2000) }
            memories.clear()
            memories.addAll(items)
        }
    }

    fun setMemoryCategory(id: Long, category: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { graph.memory.setCategory(id, category) }
            val i = memories.indexOfFirst { it.id == id }
            if (i >= 0) memories[i] = memories[i].copy(category = category)
        }
    }

    fun addMemory(text: String, category: String = com.myassistant.app.memory.MemoryCategories.GENERAL) {
        if (text.isBlank()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { graph.memory.add(text, category) }
            loadMemories()
            graph.indexSoon()
        }
    }

    fun deleteMemory(id: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { graph.memory.delete(id) }
            memories.removeAll { it.id == id }
        }
    }
}
