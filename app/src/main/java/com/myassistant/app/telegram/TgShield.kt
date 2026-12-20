package com.myassistant.app.telegram

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import androidx.core.content.edit
import com.myassistant.app.BuildConfig
import com.myassistant.app.focus.AdultTrigger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume

/**
 * Nova's Telegram shield: Nova signs in to the user's own Telegram account (Telegram's official library, TDLib, like
 * Telegram Desktop does) and works on the account itself — so it holds on every device, the computer included. Live
 * (seconds after anything happens: a channel joined, a pack added, the filter switched off) and a full check every hour:
 *  - keeps Telegram's 18+ filter on (sensitive media hidden, porn-restricted chats closed);
 *  - leaves channels and groups Telegram marks as 18+ or restricted, or whose name/description is adult;
 *  - blocks and removes bots like that;
 *  - removes sticker and emoji packs with adult names.
 * It never reads anyone's messages and gives the AI no access to the account.
 * If the user ends Nova's session from Telegram, Telegram is paused on the phone until it's linked again.
 */
@SuppressLint("StaticFieldLeak") // app is only ever the application context
object TgShield {
    private const val PREFS = "tg_shield"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** none, wait_params, wait_phone, wait_code, wait_password, wait_other, ready, closed, error */
    private val _state = MutableStateFlow("none")
    val state: StateFlow<String> = _state
    @Volatile var lastError: String = ""
        private set
    @Volatile var codeHint: String = ""
        private set

    @Volatile private var client: Client? = null
    private lateinit var app: Context
    /** The database key for this run: empty = not encrypted (SEC-04, TdCrypto). */
    @Volatile private var dbKey: ByteArray = ByteArray(0)
    /** A SEC-04 migration is running with its own TDLib client; the shield's client starts after it. */
    @Volatile private var migrating = false

    fun linked(ctx: Context) = prefs(ctx).getBoolean("linked", false)
    fun revoked(ctx: Context) = prefs(ctx).getBoolean("revoked", false)
    /** A one-tap relink is running: Telegram runs (closed on screen) for a few minutes so its login code can arrive. */
    fun relinking(ctx: Context) = prefs(ctx).getLong("relink_until", 0L) > System.currentTimeMillis()
    fun savedPhone(ctx: Context): String = prefs(ctx).getString("phone", "") ?: ""

    private fun apiId(ctx: Context): Int = BuildConfig.TG_API_ID.takeIf { it > 0 } ?: prefs(ctx).getInt("api_id", 0)
    private fun apiHash(ctx: Context): String = BuildConfig.TG_API_HASH.ifBlank { prefs(ctx).getString("api_hash", "") ?: "" }
    fun hasApi(ctx: Context) = apiId(ctx) > 0 && apiHash(ctx).isNotBlank()
    fun setApi(ctx: Context, id: Int, hash: String) { prefs(ctx).edit { putInt("api_id", id).putString("api_hash", hash.trim()) } }

    /** Starts the library (and the sign-in flow if not linked yet). Safe to call many times. */
    @Synchronized
    fun start(ctx: Context): Boolean {
        app = ctx.applicationContext
        if (client != null) return true
        if (!com.myassistant.app.core.DevIsolation.allowed(com.myassistant.app.core.DevIsolation.Feature.TELEGRAM)) {
            _state.value = "error"; lastError = "Nova Dev: Telegram is off (build with -PnovaDevOptIns=telegram)"; return false
        }
        if (!hasApi(app)) { _state.value = "error"; lastError = "no_api"; return false }
        if (migrating) return true
        runCatching { Client.execute(TdApi.SetLogVerbosityLevel(1)) }
        // SEC-04: finish or undo an interrupted migration and get the database key (empty = not encrypted).
        dbKey = runCatching { TdCrypto.beforeStart(app) }.getOrDefault(ByteArray(0))
        if (dbKey.isEmpty() && TdCrypto.whyNotMigrate(app, linked(app)) == null) {
            migrating = true
            scope.launch {
                runCatching { TdCrypto.migrate(app) { key -> tdParams(key) } }
                migrating = false
                start(app)
            }
            return true
        }
        client = Client.create({ onUpdate(it) }, null, null)
        return true
    }

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    /** chat id → when it was last checked (so the flood of updates at start doesn't re-check everything). */
    private val checkedAt = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    private fun onUpdate(o: TdApi.Object) {
        // Live: the moment something happens on the account (any device), not on the next hourly sweep.
        if (_state.value == "ready" && linked(app)) when (o) {
            is TdApi.UpdateOption -> if (o.name == "ignore_sensitive_content_restrictions" &&
                (o.value as? TdApi.OptionValueBoolean)?.value == true) {
                client?.send(TdApi.SetOption("ignore_sensitive_content_restrictions", TdApi.OptionValueBoolean(false))) { }
                AdultTrigger.fire(app, "telegram-filter-off")
            }
            // (Not in the first minute after connecting: then Telegram lists every chat the account has; the sweep covers those.)
            is TdApi.UpdateChatAddedToList -> if (settled() && !toModule(JSONObject().put("type", "chat").put("id", o.chatId)))
                live { checkChat(o.chatId, live = true) }
            is TdApi.UpdateNewChat -> if (settled() && !toModule(JSONObject().put("type", "chat").put("id", o.chat.id)))
                live { checkChat(o.chat.id, live = true) }
            is TdApi.UpdateSupergroup -> if (restricted(o.supergroup.restrictionInfo)) {
                val id = -1_000_000_000_000L - o.supergroup.id
                if (!toModule(JSONObject().put("type", "marked").put("id", id))) live { checkChat(id, live = true, force = true) }
            }
            is TdApi.UpdateInstalledStickerSets -> if (!toModule(JSONObject().put("type", "packs")))
                live { checkPacks(o.stickerType, o.stickerSetIds, live = true) }
            else -> {}
        }
        if (o !is TdApi.UpdateAuthorizationState) return
        val s = o.authorizationState
        _state.value = when (s) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> { sendParams(); "wait_params" }
            is TdApi.AuthorizationStateWaitPhoneNumber -> { onSignedOut(); "wait_phone" }
            is TdApi.AuthorizationStateWaitCode -> { codeHint = s.codeInfo?.phoneNumber.orEmpty(); "wait_code" }
            is TdApi.AuthorizationStateWaitPassword -> { codeHint = s.passwordHint.orEmpty(); "wait_password" }
            is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> "wait_other"
            is TdApi.AuthorizationStateReady -> { onReady(); "ready" }
            is TdApi.AuthorizationStateClosed -> {
                client = null
                // TDLib refused the database key: TdCrypto sets the database aside and the shield starts fresh.
                if (TdCrypto.state(app) == TdCryptoPlan.State.LOST) scope.launch { start(app) }
                "closed"
            }
            else -> _state.value
        }
    }

    private fun sendParams() {
        val c = client ?: return
        c.send(tdParams(dbKey)) { r ->
            if (r is TdApi.Error) {
                lastError = r.message; _state.value = "error"
                if (r.code == 401 && dbKey.isNotEmpty()) { TdCrypto.markLost(app); c.send(TdApi.Close()) { } }
            }
        }
    }

    /** The library's settings; [key] encrypts the database (SEC-04). Also used by TdCrypto's migration. */
    private fun tdParams(key: ByteArray): TdApi.SetTdlibParameters {
        return TdApi.SetTdlibParameters().apply {
            useTestDc = false
            databaseDirectory = File(app.filesDir, "tdlib").absolutePath
            filesDirectory = File(app.cacheDir, "tdlib-files").absolutePath
            databaseEncryptionKey = key
            useFileDatabase = false
            useChatInfoDatabase = true
            useMessageDatabase = false
            useSecretChats = false
            apiId = apiId(app)
            apiHash = apiHash(app)
            systemLanguageCode = "ar"
            deviceModel = "Nova shield · ${Build.MODEL}"
            systemVersion = "Android ${Build.VERSION.RELEASE}"
            applicationVersion = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "1"
        }
    }

    private fun onReady() {
        readyAt = System.currentTimeMillis()
        val p = prefs(app)
        val wasRevoked = p.getBoolean("revoked", false) || p.getLong("relink_until", 0L) > 0
        p.edit { putBoolean("linked", true).putBoolean("revoked", false).putLong("relink_until", 0L) }
        if (wasRevoked) runCatching { com.myassistant.app.admin.DeviceOwner.enforce(app) }
        TgShieldWorker.schedule(app)
        TgShieldWorker.runNow(app)
    }

    /** Signed out while it was linked: the user (or someone) ended Nova's session. Telegram pauses until relinked. */
    private fun onSignedOut() {
        val p = prefs(app)
        if (!p.getBoolean("linked", false)) return
        if (relinking(app)) {
            // Part of a relink: ask for the code at once with the saved number.
            val phone = savedPhone(app)
            if (phone.isNotBlank()) client?.send(TdApi.SetAuthenticationPhoneNumber(phone, null)) { }
            return
        }
        p.edit { putBoolean("revoked", true).putInt("revoked_count", p.getInt("revoked_count", 0) + 1) }
        runCatching { com.myassistant.app.admin.DeviceOwner.enforce(app) }
        runCatching {
            val open = android.content.Intent(app, com.myassistant.app.MainActivity::class.java)
                .putExtra("open_screen", "telegram").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            com.myassistant.app.update.Updater.notify(app, "🛡️ حماية تليجرام اتفصلت",
                "تليجرام واقف لحد ما ترجّعها. دوس هنا وبعدين «رجّعها» — نوفا هيكمّل لوحده.", open)
        }
        runCatching {
            com.myassistant.app.update.Reporter.report(app, "حماية تليجرام اتفصلت", "Nova's Telegram session ended; Telegram paused until relinked.")
        }
    }

    private suspend fun call(f: TdApi.Function<*>, timeoutMs: Long = 30_000): TdApi.Object? {
        val c = client ?: return null
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<TdApi.Object> { cont -> c.send(f) { r -> if (cont.isActive) cont.resume(r) } }
        }
    }

    private fun err(r: TdApi.Object?): String? = when (r) {
        null -> "Telegram didn't answer"
        is TdApi.Error -> r.message
        else -> null
    }

    // ---------- sign-in, typed by the user ----------

    suspend fun sendPhone(phone: String): String? {
        val p = phone.filter { it.isDigit() || it == '+' }
        val e = err(call(TdApi.SetAuthenticationPhoneNumber(p, null)))
        if (e == null) prefs(app).edit { putString("phone", p) }
        return e
    }

    /**
     * One tap to bring the shield back after its session was ended: for 5 minutes Telegram runs again (but its screens
     * close), the code is asked for with the saved number, and Nova types it itself when Telegram's login message comes
     * in. Only a Telegram password (two-step verification), if the account has one, is left for the user to type.
     */
    fun relink(ctx: Context) {
        val c = ctx.applicationContext
        prefs(c).edit { putLong("relink_until", System.currentTimeMillis() + 5 * 60_000L) }
        runCatching { com.myassistant.app.admin.DeviceOwner.enforce(c) }
        start(c)
        if (_state.value == "wait_phone" && savedPhone(c).isNotBlank()) {
            client?.send(TdApi.SetAuthenticationPhoneNumber(savedPhone(c), null)) { }
        }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (!linked(c) || revoked(c)) runCatching { com.myassistant.app.admin.DeviceOwner.enforce(c) }
        }, 5 * 60_000L + 2_000L)
    }

    private val CODE = Regex("(?<!\\d)(\\d{5,6})(?!\\d)")

    /** From the notification reader: Telegram's login message (or SMS) during a relink → the code goes in by itself. */
    fun onNotification(ctx: Context, pkg: String, text: String) {
        if (!relinking(ctx) || _state.value != "wait_code") return
        val fromTelegram = pkg in com.myassistant.app.control.TelegramGuard.PKGS ||
            Regex("telegram|تيليجرام|تليجرام", RegexOption.IGNORE_CASE).containsMatchIn(text)
        if (!fromTelegram) return
        if (!Regex("code|كود|رمز|login|الدخول", RegexOption.IGNORE_CASE).containsMatchIn(text)) return
        val code = CODE.find(text)?.groupValues?.get(1) ?: return
        client?.send(TdApi.CheckAuthenticationCode(code)) { r -> if (r is TdApi.Error) lastError = r.message }
    }

    suspend fun sendCode(code: String): String? = err(call(TdApi.CheckAuthenticationCode(code.filter { it.isDigit() })))

    suspend fun sendPassword(password: String): String? = err(call(TdApi.CheckAuthenticationPassword(password)))

    // ---------- the hourly sweep ----------

    private fun adult(vararg s: String?): Boolean = s.any { !it.isNullOrBlank() && AdultTrigger.matches(it) }

    private fun restricted(r: TdApi.RestrictionInfo?): Boolean =
        r != null && (r.hasSensitiveContent || r.restrictionReason.orEmpty().isNotBlank())

    @Volatile private var readyAt = 0L
    private fun settled() = readyAt > 0 && System.currentTimeMillis() - readyAt > 60_000L

    private fun live(block: suspend () -> Unit) { scope.launch { runCatching { block() } } }

    /**
     * Checks one chat; leaves it (or blocks the bot) if it's 18+. Returns its title when it acted. A live hit (just
     * joined / just marked) also starts the strict mode: that's the weak moment.
     */
    private suspend fun checkChat(id: Long, live: Boolean, force: Boolean = false): String? {
        val now = System.currentTimeMillis()
        if (!force && (checkedAt[id] ?: 0L) > now - 6 * 3_600_000L) return null
        checkedAt[id] = now
        val chat = call(TdApi.GetChat(id)) as? TdApi.Chat ?: return null
        val acted = when (val t = chat.type) {
            is TdApi.ChatTypeSupergroup -> {
                val sg = call(TdApi.GetSupergroup(t.supergroupId)) as? TdApi.Supergroup
                var bad = restricted(sg?.restrictionInfo) || adult(chat.title) ||
                    sg?.usernames?.activeUsernames?.any { adult(it) } == true
                if (!bad) {
                    val full = call(TdApi.GetSupergroupFullInfo(t.supergroupId)) as? TdApi.SupergroupFullInfo
                    bad = adult(full?.description)
                }
                bad && call(TdApi.LeaveChat(id)) !is TdApi.Error
            }
            is TdApi.ChatTypeBasicGroup -> adult(chat.title) && call(TdApi.LeaveChat(id)) !is TdApi.Error
            is TdApi.ChatTypePrivate -> {
                val u = call(TdApi.GetUser(t.userId)) as? TdApi.User
                if (u == null || u.type !is TdApi.UserTypeBot) false
                else {
                    val bad = restricted(u.restrictionInfo) || adult(chat.title, u.firstName, u.lastName) ||
                        u.usernames?.activeUsernames?.any { adult(it) } == true
                    if (bad) call(TdApi.SetMessageSenderBlockList(TdApi.MessageSenderUser(u.id), TdApi.BlockListMain()))
                    bad
                }
            }
            else -> false
        }
        if (!acted) return null
        call(TdApi.DeleteChatHistory(id, true, false))
        if (live) {
            AdultTrigger.fire(app, "telegram-joined")
            countRemoved(1)
        }
        return chat.title
    }

    /** Removes installed packs with adult names; returns their titles. */
    private suspend fun checkPacks(type: TdApi.StickerType, ids: LongArray, live: Boolean): List<String> {
        val out = ArrayList<String>()
        for (sid in ids) {
            val set = call(TdApi.GetStickerSet(sid)) as? TdApi.StickerSet ?: continue
            if (adult(set.title, set.name) && call(TdApi.ChangeStickerSet(sid, false, false)) !is TdApi.Error) out += set.title
        }
        if (live && out.isNotEmpty()) { AdultTrigger.fire(app, "telegram-stickers"); countRemoved(out.size) }
        return out
    }

    private fun countRemoved(n: Int) {
        val p = prefs(app)
        p.edit { putInt("removed_total", p.getInt("removed_total", 0) + n) }
    }

    /** Runs the sweep. Returns a short report (Arabic), or null if not linked/ready. */
    suspend fun sweep(ctx: Context): String? {
        if (!linked(ctx)) return null
        start(ctx)
        // Wait for the session to come up (it restores itself from the database).
        repeat(40) { if (_state.value == "ready") return@repeat; kotlinx.coroutines.delay(500) }
        if (_state.value != "ready") return null

        val left = ArrayList<String>()
        // 1. Telegram's own 18+ filter, on the account (all devices).
        call(TdApi.SetOption("ignore_sensitive_content_restrictions", TdApi.OptionValueBoolean(false)))

        // 2. Chats: main list and archive.
        val ids = LinkedHashSet<Long>()
        for (list in listOf<TdApi.ChatList>(TdApi.ChatListMain(), TdApi.ChatListArchive())) {
            repeat(10) { if (call(TdApi.LoadChats(list, 200)) is TdApi.Error) return@repeat }
            (call(TdApi.GetChats(list, 2000)) as? TdApi.Chats)?.chatIds?.forEach { ids += it }
        }
        for (id in ids) checkChat(id, live = false)?.let { left += it }

        // 3. Sticker and emoji packs.
        val packs = ArrayList<String>()
        for (type in listOf<TdApi.StickerType>(TdApi.StickerTypeRegular(), TdApi.StickerTypeCustomEmoji())) {
            val sets = call(TdApi.GetInstalledStickerSets(type)) as? TdApi.StickerSets ?: continue
            packs += checkPacks(type, sets.sets.map { it.id }.toLongArray(), live = false)
        }

        val now = System.currentTimeMillis()
        val log = JSONObject().put("at", now).put("chats", ids.size).put("left", JSONArray(left)).put("packs", JSONArray(packs))
        prefs(ctx).edit { putString("last", log.toString()) }
        if (left.isNotEmpty() || packs.isNotEmpty()) countRemoved(left.size + packs.size)
        return buildString {
            append("راجعت ${ids.size} شات في تليجرام. ")
            if (left.isEmpty() && packs.isEmpty()) append("مفيش حاجة +18.")
            else {
                if (left.isNotEmpty()) append("خرجت من ${left.size} (قنوات/جروبات/بوتات +18). ")
                if (packs.isNotEmpty()) append("شلت ${packs.size} حزمة ستيكرات.")
            }
        }
    }

    // ---------- for the "tgshield" module (the rules live there, so they update without a new app) ----------

    private fun modules() = runCatching { (app.applicationContext as com.myassistant.app.AssistantApp).graph.modules }.getOrNull()

    /** True when the shield module is installed and handles events (then it decides, not the built-in rules). */
    fun moduleOn(): Boolean = runCatching { modules()?.handles("telegram") == true }.getOrDefault(false)

    private fun toModule(payload: JSONObject): Boolean {
        val m = modules() ?: return false
        if (!m.handles("telegram")) return false
        m.dispatch("telegram", payload)
        return true
    }

    /** The bridge calls (blocking; modules run on their own thread). */
    fun api(ctx: Context, name: String, a: JSONObject): String = kotlinx.coroutines.runBlocking {
        app = ctx.applicationContext
        if (name != "status" && (!linked(app) || _state.value != "ready")) {
            if (linked(app)) start(app)
            repeat(20) { if (_state.value == "ready") return@repeat; kotlinx.coroutines.delay(500) }
            if (_state.value != "ready") return@runBlocking JSONObject().put("error", "not_ready").toString()
        }
        when (name) {
            "status" -> statusJson(app).toString()
            "filter_on" -> { call(TdApi.SetOption("ignore_sensitive_content_restrictions", TdApi.OptionValueBoolean(false))); "{\"ok\":true}" }
            "chats" -> {
                val out = JSONArray()
                val ids = LinkedHashSet<Long>()
                for (list in listOf<TdApi.ChatList>(TdApi.ChatListMain(), TdApi.ChatListArchive())) {
                    repeat(10) { if (call(TdApi.LoadChats(list, 200)) is TdApi.Error) return@repeat }
                    (call(TdApi.GetChats(list, 2000)) as? TdApi.Chats)?.chatIds?.forEach { ids += it }
                }
                for (id in ids) describe(id, full = false)?.let { out.put(it) }
                out.toString()
            }
            "chat" -> (describe(a.optLong("id"), full = true) ?: JSONObject().put("error", "not_found")).toString()
            "leave" -> {
                val id = a.optLong("id")
                val r = call(TdApi.LeaveChat(id))
                if (r !is TdApi.Error) { call(TdApi.DeleteChatHistory(id, true, false)); countRemoved(1) }
                JSONObject().put("ok", r !is TdApi.Error).put("error", err(r)).toString()
            }
            "block_bot" -> {
                val id = a.optLong("id")
                val chat = call(TdApi.GetChat(id)) as? TdApi.Chat
                val uid = (chat?.type as? TdApi.ChatTypePrivate)?.userId ?: return@runBlocking "{\"error\":\"not a bot chat\"}"
                call(TdApi.SetMessageSenderBlockList(TdApi.MessageSenderUser(uid), TdApi.BlockListMain()))
                call(TdApi.DeleteChatHistory(id, true, false)); countRemoved(1)
                "{\"ok\":true}"
            }
            "packs" -> {
                val out = JSONArray()
                for ((type, label) in listOf<Pair<TdApi.StickerType, String>>(TdApi.StickerTypeRegular() to "stickers", TdApi.StickerTypeCustomEmoji() to "emoji")) {
                    (call(TdApi.GetInstalledStickerSets(type)) as? TdApi.StickerSets)?.sets?.forEach {
                        out.put(JSONObject().put("id", it.id.toString()).put("title", it.title).put("name", it.name).put("type", label))
                    }
                }
                out.toString()
            }
            "remove_pack" -> {
                val r = call(TdApi.ChangeStickerSet(a.optString("id").toLongOrNull() ?: 0L, false, false))
                if (r !is TdApi.Error) countRemoved(1)
                JSONObject().put("ok", r !is TdApi.Error).toString()
            }
            "report" -> {
                prefs(app).edit { putString("last", a.toString()) }
                "{\"ok\":true}"
            }
            else -> "{\"error\":\"unknown call\"}"
        }
    }

    /** One chat as the module sees it (no messages). */
    private suspend fun describe(id: Long, full: Boolean): JSONObject? {
        val chat = call(TdApi.GetChat(id)) as? TdApi.Chat ?: return null
        val o = JSONObject().put("id", id).put("title", chat.title)
        when (val t = chat.type) {
            is TdApi.ChatTypeSupergroup -> {
                val sg = call(TdApi.GetSupergroup(t.supergroupId)) as? TdApi.Supergroup
                o.put("kind", if (t.isChannel) "channel" else "group")
                o.put("usernames", JSONArray(sg?.usernames?.activeUsernames?.toList().orEmpty()))
                o.put("sensitive", sg?.restrictionInfo?.hasSensitiveContent == true)
                o.put("restricted", sg?.restrictionInfo?.restrictionReason.orEmpty())
                o.put("members", sg?.memberCount ?: 0)
                if (full) (call(TdApi.GetSupergroupFullInfo(t.supergroupId)) as? TdApi.SupergroupFullInfo)?.let { o.put("description", it.description) }
            }
            is TdApi.ChatTypeBasicGroup -> o.put("kind", "group")
            is TdApi.ChatTypePrivate -> {
                val u = call(TdApi.GetUser(t.userId)) as? TdApi.User
                o.put("kind", if (u?.type is TdApi.UserTypeBot) "bot" else "person")
                o.put("usernames", JSONArray(u?.usernames?.activeUsernames?.toList().orEmpty()))
                o.put("sensitive", u?.restrictionInfo?.hasSensitiveContent == true)
                o.put("restricted", u?.restrictionInfo?.restrictionReason.orEmpty())
            }
            else -> o.put("kind", "other")
        }
        return o
    }

    fun statusJson(ctx: Context): JSONObject = JSONObject()
        .put("linked", linked(ctx)).put("revoked", revoked(ctx)).put("state", _state.value)
        .put("last", runCatching { JSONObject(prefs(ctx).getString("last", "{}") ?: "{}") }.getOrDefault(JSONObject()))
        .put("removed_total", prefs(ctx).getInt("removed_total", 0))
        .put("encryption", runCatching { TdCrypto.statusJson(ctx) }.getOrDefault(JSONObject()))
}
