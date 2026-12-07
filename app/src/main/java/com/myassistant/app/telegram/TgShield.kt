package com.myassistant.app.telegram

import android.content.Context
import android.os.Build
import com.myassistant.app.BuildConfig
import com.myassistant.app.focus.AdultTrigger
import kotlinx.coroutines.flow.MutableStateFlow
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
 * Telegram Desktop does) and, every hour, on the account itself — so it holds on every device, the computer included:
 *  - keeps Telegram's 18+ filter on (sensitive media hidden, porn-restricted chats closed);
 *  - leaves channels and groups Telegram marks as 18+ or restricted, or whose name/description is adult;
 *  - blocks and removes bots like that;
 *  - removes sticker and emoji packs with adult names.
 * It never reads anyone's messages and gives the AI no access to the account.
 * If the user ends Nova's session from Telegram, Telegram is paused on the phone until it's linked again.
 */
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

    fun linked(ctx: Context) = prefs(ctx).getBoolean("linked", false)
    fun revoked(ctx: Context) = prefs(ctx).getBoolean("revoked", false)
    /** A one-tap relink is running: Telegram runs (closed on screen) for a few minutes so its login code can arrive. */
    fun relinking(ctx: Context) = prefs(ctx).getLong("relink_until", 0L) > System.currentTimeMillis()
    fun savedPhone(ctx: Context): String = prefs(ctx).getString("phone", "") ?: ""

    private fun apiId(ctx: Context): Int = BuildConfig.TG_API_ID.takeIf { it > 0 } ?: prefs(ctx).getInt("api_id", 0)
    private fun apiHash(ctx: Context): String = BuildConfig.TG_API_HASH.ifBlank { prefs(ctx).getString("api_hash", "") ?: "" }
    fun hasApi(ctx: Context) = apiId(ctx) > 0 && apiHash(ctx).isNotBlank()
    fun setApi(ctx: Context, id: Int, hash: String) { prefs(ctx).edit().putInt("api_id", id).putString("api_hash", hash.trim()).apply() }

    /** Starts the library (and the sign-in flow if not linked yet). Safe to call many times. */
    @Synchronized
    fun start(ctx: Context): Boolean {
        app = ctx.applicationContext
        if (client != null) return true
        if (!hasApi(app)) { _state.value = "error"; lastError = "no_api"; return false }
        runCatching { Client.execute(TdApi.SetLogVerbosityLevel(1)) }
        client = Client.create({ onUpdate(it) }, null, null)
        return true
    }

    private fun onUpdate(o: TdApi.Object) {
        if (o !is TdApi.UpdateAuthorizationState) return
        val s = o.authorizationState
        _state.value = when (s) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> { sendParams(); "wait_params" }
            is TdApi.AuthorizationStateWaitPhoneNumber -> { onSignedOut(); "wait_phone" }
            is TdApi.AuthorizationStateWaitCode -> { codeHint = s.codeInfo?.phoneNumber.orEmpty(); "wait_code" }
            is TdApi.AuthorizationStateWaitPassword -> { codeHint = s.passwordHint.orEmpty(); "wait_password" }
            is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> "wait_other"
            is TdApi.AuthorizationStateReady -> { onReady(); "ready" }
            is TdApi.AuthorizationStateClosed -> { client = null; "closed" }
            else -> _state.value
        }
    }

    private fun sendParams() {
        val c = client ?: return
        val p = TdApi.SetTdlibParameters().apply {
            useTestDc = false
            databaseDirectory = File(app.filesDir, "tdlib").absolutePath
            filesDirectory = File(app.cacheDir, "tdlib-files").absolutePath
            databaseEncryptionKey = ByteArray(0)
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
        c.send(p) { r -> if (r is TdApi.Error) { lastError = r.message; _state.value = "error" } }
    }

    private fun onReady() {
        val p = prefs(app)
        val wasRevoked = p.getBoolean("revoked", false) || p.getLong("relink_until", 0L) > 0
        p.edit().putBoolean("linked", true).putBoolean("revoked", false).putLong("relink_until", 0L).apply()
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
        p.edit().putBoolean("revoked", true).apply()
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
        if (e == null) prefs(app).edit().putString("phone", p).apply()
        return e
    }

    /**
     * One tap to bring the shield back after its session was ended: for 5 minutes Telegram runs again (but its screens
     * close), the code is asked for with the saved number, and Nova types it itself when Telegram's login message comes
     * in. Only a Telegram password (two-step verification), if the account has one, is left for the user to type.
     */
    fun relink(ctx: Context) {
        val c = ctx.applicationContext
        prefs(c).edit().putLong("relink_until", System.currentTimeMillis() + 5 * 60_000L).apply()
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
        for (id in ids) {
            val chat = call(TdApi.GetChat(id)) as? TdApi.Chat ?: continue
            when (val t = chat.type) {
                is TdApi.ChatTypeSupergroup -> {
                    val sg = call(TdApi.GetSupergroup(t.supergroupId)) as? TdApi.Supergroup
                    var bad = restricted(sg?.restrictionInfo) || adult(chat.title) ||
                        sg?.usernames?.activeUsernames?.any { adult(it) } == true
                    if (!bad) {
                        val full = call(TdApi.GetSupergroupFullInfo(t.supergroupId)) as? TdApi.SupergroupFullInfo
                        bad = adult(full?.description)
                    }
                    if (bad && call(TdApi.LeaveChat(id)) !is TdApi.Error) {
                        call(TdApi.DeleteChatHistory(id, true, false))
                        left += chat.title
                    }
                }
                is TdApi.ChatTypeBasicGroup -> if (adult(chat.title) && call(TdApi.LeaveChat(id)) !is TdApi.Error) {
                    call(TdApi.DeleteChatHistory(id, true, false))
                    left += chat.title
                }
                is TdApi.ChatTypePrivate -> {
                    val u = call(TdApi.GetUser(t.userId)) as? TdApi.User ?: continue
                    if (u.type !is TdApi.UserTypeBot) continue
                    val bad = restricted(u.restrictionInfo) || adult(chat.title, u.firstName, u.lastName) ||
                        u.usernames?.activeUsernames?.any { adult(it) } == true
                    if (bad) {
                        call(TdApi.SetMessageSenderBlockList(TdApi.MessageSenderUser(u.id), TdApi.BlockListMain()))
                        call(TdApi.DeleteChatHistory(id, true, false))
                        left += chat.title
                    }
                }
                else -> {}
            }
        }

        // 3. Sticker and emoji packs.
        val packs = ArrayList<String>()
        for (type in listOf<TdApi.StickerType>(TdApi.StickerTypeRegular(), TdApi.StickerTypeCustomEmoji())) {
            val sets = call(TdApi.GetInstalledStickerSets(type)) as? TdApi.StickerSets ?: continue
            for (s in sets.sets) if (adult(s.title, s.name)) {
                if (call(TdApi.ChangeStickerSet(s.id, false, false)) !is TdApi.Error) packs += s.title
            }
        }

        val now = System.currentTimeMillis()
        val log = JSONObject().put("at", now).put("chats", ids.size).put("left", JSONArray(left)).put("packs", JSONArray(packs))
        prefs(ctx).edit().putString("last", log.toString()).apply()
        if (left.isNotEmpty() || packs.isNotEmpty()) {
            val total = prefs(ctx).getInt("removed_total", 0) + left.size + packs.size
            prefs(ctx).edit().putInt("removed_total", total).apply()
        }
        return buildString {
            append("راجعت ${ids.size} شات في تليجرام. ")
            if (left.isEmpty() && packs.isEmpty()) append("مفيش حاجة +18.")
            else {
                if (left.isNotEmpty()) append("خرجت من ${left.size} (قنوات/جروبات/بوتات +18). ")
                if (packs.isNotEmpty()) append("شلت ${packs.size} حزمة ستيكرات.")
            }
        }
    }

    fun statusJson(ctx: Context): JSONObject = JSONObject()
        .put("linked", linked(ctx)).put("revoked", revoked(ctx)).put("state", _state.value)
        .put("last", runCatching { JSONObject(prefs(ctx).getString("last", "{}") ?: "{}") }.getOrDefault(JSONObject()))
        .put("removed_total", prefs(ctx).getInt("removed_total", 0))
}
