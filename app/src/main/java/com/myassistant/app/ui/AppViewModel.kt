package com.myassistant.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myassistant.app.AssistantApp
import com.myassistant.app.ai.ProviderConfig
import com.myassistant.app.ai.ProviderFactory
import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import com.myassistant.app.fast.BrainLog
import com.myassistant.app.fast.Experience
import com.myassistant.app.library.LibraryGate
import com.myassistant.app.teacher.Teacher
import com.myassistant.app.update.reportTo
import com.myassistant.app.memory.MemoryItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** How many of the latest chat messages Nova is given each turn (older ones are found by searching the chat). */
private const val HISTORY = 300

enum class Screen { Chat, Settings, Memory, Learned, Permissions, BlockApps, Browser, Web, Modules, ModuleSettings, TelegramShield, ModulePage, Daily, Streaks, Library }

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
    /** A link shared to that page from another app; the page shows it and the user saves it there. */
    var pageLink by mutableStateOf<String?>(null)
    fun openPage(id: String, link: String? = null) {
        // «مكتبتي» is part of the app; the module's own page only tells an older Nova to update.
        if (id == LibraryGate.MODULE) { screen = if (LibraryGate.open(modules.list.value)) Screen.Library else Screen.Modules; return }
        pageModuleId = id; pageLink = link; screen = Screen.ModulePage
    }

    /** Files another app sent to «مكتبتي», until its page takes them. They never go near the chat. */
    var libraryShare by mutableStateOf<com.myassistant.app.ui.library.LibraryShare?>(null)
    fun shareToLibrary(share: com.myassistant.app.ui.library.LibraryShare) {
        viewModelScope.launch {
            // Nova may have been started by this very share: its modules are read a moment later.
            val list = kotlinx.coroutines.withTimeoutOrNull(5_000) { modules.list.first { it.isNotEmpty() } }.orEmpty()
            if (LibraryGate.open(list)) { libraryShare = share; screen = Screen.Library }
            else android.widget.Toast.makeText(getApplication(), "«مكتبتي» مقفولة. شغّلها من الوحدات وشارك الملف تاني.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    val settings = graph.settings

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
    private var shown by mutableStateOf(Screen.Chat)
    var screen: Screen
        get() = shown
        set(value) {
            if (value == Screen.Permissions && shown != Screen.Permissions) permissionsFrom = shown
            shown = value
        }

    /** The page that opened the permissions, so going back returns to it with what was typed there. */
    var permissionsFrom = Screen.Chat
        private set

    /** Which setup panel the Settings screen shows: providers | gmail | backup. */
    var setupSection by mutableStateOf("providers")

    /** Address for Nova's browser page to open next. */
    var webUrl by mutableStateOf<String?>(null)

    /** The streak a notification asked to see; the Streaks page takes it from here. */
    var openCycle by mutableStateOf<Long?>(null)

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
                    "daily" -> screen = Screen.Daily
                    "streaks" -> screen = Screen.Streaks
                    else -> if (s.startsWith("page:")) openPage(s.removePrefix("page:"))
                        else if (s.startsWith("streaks:")) { openCycle = s.removePrefix("streaks:").toLongOrNull(); screen = Screen.Streaks }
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
    var listenRequest by mutableIntStateOf(0)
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
        // "/insta" with a file too: its code must never go to a provider.
        if (t.startsWith("/") && (files.isEmpty() || t.startsWith("/insta", true))) { runCommand(t); return }
        if (!spoken) stopVoice()
        val startIndex = messages.size
        error = null
        notice = null
        attachments.clear()
        val quote = replyTo?.let { quoteOf(it) }
        replyTo = null
        // Busy right away (before the work starts), so a second tap can't start a second answer on the same chat.
        busy = true
        job = viewModelScope.launch {
            try {
                val R = com.myassistant.app.core.ReplyQuote
                val userMsg = if (files.isEmpty() && quote == null) ChatMessage(role = Role.USER, text = t)
                else if (files.isEmpty() && quote != null) ChatMessage(
                    role = Role.USER, text = R.forModel(t, quote),
                    raw = mapOf(com.myassistant.app.core.SHOWN_KEY to t, com.myassistant.app.core.REPLY_KEY to R.json(quote)),
                ) else {
                    val A = com.myassistant.app.core.Attachments
                    val pics = withContext(Dispatchers.IO) { A.images(getApplication(), files) }
                    val forModel = withContext(Dispatchers.IO) { A.forModel(t, files) }.let { if (quote != null) R.forModel(it, quote) else it }
                    ChatMessage(
                        role = Role.USER, text = forModel,
                        raw = buildMap {
                            put(com.myassistant.app.core.SHOWN_KEY, t)
                            if (quote != null) put(com.myassistant.app.core.REPLY_KEY, R.json(quote))
                            put(com.myassistant.app.core.FILES_KEY, A.filesJson(files))
                            if (pics.isNotEmpty()) put(com.myassistant.app.core.IMAGES_KEY, org.json.JSONArray(pics.map { it.absolutePath }).toString())
                        },
                    )
                }
                messages += userMsg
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
    /** What the brain has written so far; [streaming] catches up with it word by word (see [Typewriter]). Main thread only. */
    private var streamTarget = ""
    private var typer: Job? = null

    /** New text from the brain ("" = a new call starts). Main thread. */
    private fun typeTo(text: String) {
        streamTarget = Typewriter.visible(text)
        val keep = Typewriter.keep(streaming, streamTarget)
        if (keep < streaming.length) streaming = streamTarget.substring(0, keep)
        if (streaming.length < streamTarget.length && typer?.isActive != true) {
            typer = viewModelScope.launch {
                while (streaming.length < streamTarget.length) {
                    streaming = streamTarget.substring(0, Typewriter.next(streamTarget, streaming.length))
                    kotlinx.coroutines.delay(Typewriter.TICK_MS)
                }
            }
        }
    }

    /** A finished answer: type the rest of it out before it becomes a chat message. */
    private suspend fun typeOut(text: String) = withContext(Dispatchers.Main.immediate) {
        typeTo(text)
        typer?.join()
    }

    private fun stopTyping() {
        typer?.cancel()
        typer = null
        streamTarget = ""
        streaming = ""
    }

    /** Runs Nova on the chat as it is now (after a new message, an edit, or "answer again"). */
    private suspend fun runAgent(convId: Long) {
        busy = true
        stopTyping()
        com.myassistant.app.agent.AgentStatus.start()
        try {
            val sink = com.myassistant.app.ai.StreamSink { t ->
                // A lone "NONE" is not an answer (the router tries the next brain), so it never flashes on screen.
                val shown = if (com.myassistant.app.ai.EmptyAnswer.matches(t)) "" else t
                main.post { if (busy) typeTo(shown) }
            }
            withContext(sink) {
                graph.agent.run(
                    // Only the recent part goes to the model (it keeps its own window); the chat itself never shrinks.
                    history = messages.takeLast(HISTORY).filterNot { com.myassistant.app.data.ChatLog.isLocalOnly(it) }.toMutableList(),
                    emit = {
                        // Every answer appears word by word, also one that came in one piece (a quick action, a brain that doesn't stream).
                        if (it.role == Role.ASSISTANT && it.text.isNotBlank()) typeOut(it.text)
                        withContext(Dispatchers.Main.immediate) { stopTyping() }
                        messages += it
                        persist(convId, it)
                    },
                    confirm = { askConfirm(it) },
                    mode = settings.chatMode.value,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Never let a bug in one answer close the app. Throwable on purpose: a huge picture can run out of memory
            // (OutOfMemoryError) for this one answer only, and the chat must stay usable after it.
            error = (e.message ?: e.javaClass.simpleName).ifBlank { "حصل خطأ" }
            if (e !is com.myassistant.app.ai.NoProvidersException) com.myassistant.app.update.Reporter.report(getApplication(), "الرد فشل", e)
        } finally {
            busy = false
            stopTyping()
            main.post { stopTyping() }
            com.myassistant.app.agent.AgentStatus.done()
            confirmRequest = null
            graph.indexSoon()
            extractMemorySoon(convId)
        }
    }

    private val memoryCatchUp by lazy {
        com.myassistant.app.agent.MemoryCatchUp(graph.chats::since, graph.chats::extractedUpTo, graph.memoryExtractor::extract)
    }

    /**
     * Lasting facts go to memory a bit at a time: only messages newer than the last read, once there are enough of
     * them, in the background.
     */
    private fun extractMemorySoon(convId: Long) {
        if (!settings.autoMemory.value) return
        graph.appScope.launch(Dispatchers.IO) {
            val saved = runCatching { memoryCatchUp.run(convId) }.getOrDefault(0)
            if (saved > 0) withContext(Dispatchers.Main) { notice = "اتحفظ $saved معلومة جديدة في الذاكرة" }
        }
    }

    /** ⚡ quick actions: a tool straight away (no AI in between), a message to Nova, or a /command. */
    fun quick(q: QuickAction) {
        // The watch page, once the module has one; before that, three picks in the chat.
        if (q.id == "watch" && modules.hasPage("watch")) { openPage("watch"); return }
        q.command?.let { runCommand(it); return }
        q.ask?.let { send(it); return }
        val name = q.tool ?: return
        if (busy) { notice = "نوفا لسه شغال على اللي قبلها"; return }
        val tool = graph.tools[name] ?: run { notice = "«${q.label}» مش متاح (الموديول بتاعه مقفول؟)"; return }
        busy = true
        job = viewModelScope.launch {
            streaming = ""
            com.myassistant.app.agent.AgentStatus.start()
            com.myassistant.app.agent.AgentStatus.set(q.label + "…")
            try {
                val convId = mainId()
                val u = ChatMessage(role = Role.USER, text = q.emoji + " " + q.label)
                messages += u
                persist(convId, u)
                val r = runCatching { withContext(Dispatchers.IO) { tool.execute(org.json.JSONObject(), graph.toolContext) } }
                    .getOrElse { "Error: " + (it.message?.takeIf(String::isNotBlank) ?: "جرّب تاني كمان شوية.") }
                val text = if (r.startsWith("Error")) "مقدرتش: ${r.removePrefix("Error:").trim()}"
                    else r.removePrefix("Tell the user:").removePrefix("Tell the user (Arabic):").trim()
                val m = ChatMessage(role = Role.ASSISTANT, text = text, providerName = "⚡ ${q.label}")
                messages += m
                persist(convId, m)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "حصل خطأ"
                com.myassistant.app.update.Reporter.report(getApplication(), "الأمر السريع فشل", e)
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
        busy = true
        job = viewModelScope.launch {
            val convId = try { mainId() } catch (e: Throwable) { busy = false; throw e }
            val again = last.copy(id = java.util.UUID.randomUUID().toString(), createdAt = System.currentTimeMillis())
            messages += again
            persist(convId, again)
            runAgent(convId)
        }
    }

    /** «رد» on a message: the next message you send answers it (cleared after sending, or with ✕). */
    var replyTo by mutableStateOf<ChatMessage?>(null)

    fun reply(m: ChatMessage) {
        replyTo = m
    }

    /** The words of a message as the chat shows them (without a quote it already carried, or the videos list). */
    fun quoteOf(m: ChatMessage): com.myassistant.app.core.ReplyQuote.Quote {
        val words = if (m.role == Role.USER) m.raw[com.myassistant.app.core.SHOWN_KEY] ?: m.text else splitVideos(m.text).first
        return com.myassistant.app.core.ReplyQuote.Quote(fromNova = m.role != Role.USER, text = words, at = m.createdAt)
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
        val cmd = text.trim().takeWhile { !it.isWhitespace() }.lowercase()
        val known = SlashCommands.all.firstOrNull { it.command == cmd }
        notice = null
        // The code after /insta isn't kept in the chat.
        log(ChatMessage(role = Role.USER, text = if (cmd.startsWith("/insta")) "/insta" else text.trim()))
        fun opened() = say("فتحت «${known?.title ?: cmd}»")

        when (known?.command) {
            "/models" -> { modelPickerRequest = true; opened() }
            "/modules" -> { screen = Screen.Modules; opened() }
            "/tasks" -> { screen = Screen.Daily; opened() }
            "/backup" -> { setupSection = "backup"; screen = Screen.Settings; opened() }
            "/memory" -> { screen = Screen.Memory; opened() }
            "/learned" -> { screen = Screen.Learned; opened() }
            "/permissions" -> { screen = Screen.Permissions; opened() }
            "/telegram" -> { screen = Screen.TelegramShield; opened() }
            "/health" -> { openPage("health"); opened() }
            "/adb" -> say(com.myassistant.app.admin.BankPause.openAdb(getApplication()))
            "/bank" -> say(com.myassistant.app.admin.BankPause.setup(getApplication()), "🏦 البنوك")
            "/keys", "/providers" -> { setupSection = ""; screen = Screen.Settings; opened() }
            "/update" -> updateEverything()
            "/insta" -> {
                val a = com.myassistant.app.admin.InstagramDay.start(getApplication(), text.trim().drop(cmd.length))
                say(a.text, "🛍️ المتجر")
                if (a.download) download(com.myassistant.app.admin.InstagramDay.PKG)
            }
            "/download" -> download(text.trim().substringAfter(' ', ""))
            "/auto" -> { settings.setChatMode(com.myassistant.app.agent.ChatMode.AUTO); say("الوضع: تلقائي") }
            "/talk" -> { settings.setChatMode(com.myassistant.app.agent.ChatMode.TALK); say("الوضع: كلام بس") }
            "/phone" -> { settings.setChatMode(com.myassistant.app.agent.ChatMode.PHONE); say("الوضع: التحكم في الموبايل") }
            "/code" -> { settings.setChatMode(com.myassistant.app.agent.ChatMode.CODE); say("الوضع: OpenCode") }
            "/fresh" -> viewModelScope.launch {
                val ok = askConfirm(
                    "هتمسح الشات كله والذاكرة واللي نوفا اتعلمه وسجل المهام والتقارير، ومالهمش رجوع. " +
                        "المفاتيح والإعدادات والتذكيرات والحماية هيفضلوا. متأكد؟",
                )
                if (!ok) { say("تمام، مامسحتش حاجة."); return@launch }
                val app = getApplication<Application>()
                com.myassistant.app.data.FreshStart.request(app)
                kotlinx.coroutines.delay(300)
                com.myassistant.app.data.FreshStart.restart(app)
            }
            else -> say("مفيش أمر اسمه ${if (cmd.startsWith("/insta")) "/insta" else cmd}. اكتب / علشان تشوف الأوامر.")
        }
    }

    /** A line from a /command (or the app itself) that stays in the chat like any answer. */
    internal fun say(text: String, from: String = "⚙️ أمر") {
        if (text.isNotBlank()) log(ChatMessage(role = Role.ASSISTANT, text = text.trim(), providerName = from))
    }

    /** Lets messages logged one after another be saved in the same order. */
    private val logLock = kotlinx.coroutines.sync.Mutex()

    /** Shows [m] in the chat now and saves it (in the background, in order). */
    private fun log(m: ChatMessage) {
        messages += m
        viewModelScope.launch { logLock.withLock { persist(mainId(), m) } }
    }

    /**
     * Does [work] as Nova's one job, so it never shares the screen with an answer that is using the phone: no answer can
     * start meanwhile, and ⏹ stops it. False when Nova was already busy.
     */
    internal suspend fun alone(status: String, work: suspend () -> Unit): Boolean {
        if (busy) return false
        busy = true
        job = kotlin.coroutines.coroutineContext[Job]
        com.myassistant.app.agent.AgentStatus.start()
        com.myassistant.app.agent.AgentStatus.set(status)
        try { work() } finally { busy = false; com.myassistant.app.agent.AgentStatus.done() }
        return true
    }

    /** Returns once every line logged so far is saved. */
    internal suspend fun awaitSaved() = logLock.withLock { }

    /** What the last /download asked about (see AppViewModelStore.kt). */
    internal var storeChoices: StoreChoices? = null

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
        internal set
    var appsLoading by mutableStateOf(false)
        internal set

    // loadApps, blockApp, moveApp: AppViewModelApps.kt

    fun stop() {
        stopVoice()
        job?.cancel()
    }

    private suspend fun persist(convId: Long, m: ChatMessage) {
        withContext(Dispatchers.IO) { runCatching { graph.chats.addMessage(convId, m) }.reportTo(getApplication(), "رسالة ما اتحفظتش في الشات") }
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

    // ---- Gmail hub ----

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

    // ---- Data hub: reminders, places, backup ----

    val reminders = mutableStateListOf<com.myassistant.app.reminders.Reminder>()
    val places = mutableStateListOf<com.myassistant.app.reminders.SavedPlace>()

    // loadReminders, deleteReminder, deletePlace, exportBackup, importBackup: AppViewModelData.kt

    // ---- What the fast brain learned ----

    var fastWeek by mutableStateOf(BrainLog.Week(0, 0))
        private set
    var teacherReport by mutableStateOf("")
        private set
    var teachingNow by mutableStateOf(false)
        private set
    var blockedPhrases by mutableStateOf(emptyList<String>())
        private set

    fun loadExperiences() {
        viewModelScope.launch { refreshExperiences() }
    }

    private suspend fun refreshExperiences() {
        val app = getApplication<Application>()
        val (list, week, blocked) = withContext(Dispatchers.IO) {
            Triple(graph.experience.all(), BrainLog.week(app), BrainLog.blockedList(app))
        }
        teacherReport = withContext(Dispatchers.IO) { Teacher.lastReport(app) }
        fastWeek = week
        blockedPhrases = blocked
        experiences.clear()
        experiences.addAll(list)
    }

    fun teachNow() {
        if (teachingNow) return
        teachingNow = true
        viewModelScope.launch {
            try {
                Teacher.run(getApplication<Application>())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Local cleanup still has a report when the model is offline.
                notice = "المدرّب مقدرش يكمّل دلوقتي."
            } finally {
                teachingNow = false
            }
            refreshExperiences()
        }
    }

    fun unblockPhrase(phrase: String) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            blockedPhrases = withContext(Dispatchers.IO) {
                BrainLog.unblock(app, phrase)
                BrainLog.blockedList(app)
            }
        }
    }

    fun deleteExperience(id: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { graph.experience.delete(id) }
            experiences.removeAll { it.id == id }
        }
    }

    internal suspend fun askConfirm(text: String): Boolean = suspendCancellableCoroutine { cont ->
        // A question this one takes the place of counts as "no", so whoever asked it isn't left waiting.
        confirmRequest?.answer?.invoke(false)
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

    private fun savedKey(config: ProviderConfig): String? {
        if (providerStore.configs.value.none { it.id == config.id && it.baseUrl == config.baseUrl }) return null
        return providerStore.apiKey(config.id)
    }

    /** Sends a tiny message to check the provider works; a short line for the user. */
    suspend fun testProvider(config: ProviderConfig, typedKey: String?, question: String = ""): String {
        val key = typedKey?.takeIf { it.isNotBlank() } ?: savedKey(config) ?: return "اكتب مفتاح الـ API الأول"
        if (config.model.isBlank()) return "اختار موديل الأول"
        val start = System.currentTimeMillis()
        return try {
            val r = withContext(Dispatchers.IO) {
                // Draft endpoints, models and keys must not change the live provider's score or lock it out.
                val saved = providerStore.configs.value.any {
                    it.id == config.id && it.baseUrl == config.baseUrl && it.model == config.model && it.type == config.type
                } && key.trim() == savedKey(config)
                val health = if (saved) providerStore.health else com.myassistant.app.ai.ProviderHealth()
                val provider = ProviderFactory.create(config, key.trim())
                com.myassistant.app.ai.ProviderRouter(health = health) { listOf(config.id to provider) }
                    .probe(question.ifBlank { "قولّي بالمصري إزاي أبدأ يومي بنشاط؟" })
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
        val key = typedKey?.takeIf { it.isNotBlank() } ?: savedKey(config)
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
