package com.myassistant.app.admin

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import com.myassistant.app.ai.Http
import com.myassistant.app.control.ScreenService
import com.myassistant.app.data.ChatLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale

/**
 * The store lock the owner asked for: Google Play's own pages close when he opens them by hand, and Nova opens the store
 * for /download and /update. Play is never hidden, suspended or stopped, so payment apps that need it and its automatic
 * updates keep working. Off until the owner turns it on, and he can turn it off from Nova: it is not one of the permanent
 * blocks, and it changes nothing about them.
 */
object StoreGate {
    private const val FROM = "🛍️ المتجر"
    private const val INSTALL_WAIT_MS = 30 * 60_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("store_gate", Context.MODE_PRIVATE)

    fun locked(ctx: Context) = prefs(ctx).getBoolean("locked", false)

    fun setLocked(ctx: Context, on: Boolean) = prefs(ctx).edit { putBoolean("locked", on).remove("open_until") }

    /** One store job at a time (/download, /update): they share the screen. */
    val job = Mutex()

    /** Nova's own update was handed to Android, which closes Nova any second now: nothing new starts for a minute. */
    @Volatile private var updatingUntil = 0L
    private var updateSession = -1

    /** [session] is Android's number for this install. */
    @Synchronized fun novaIsUpdating(session: Int) {
        updateSession = session
        updatingUntil = SystemClock.elapsedRealtime() + 60_000
    }

    /** That install failed, so Nova isn't about to close. An older one's answer doesn't count. */
    @Synchronized fun novaUpdateFailed(session: Int) { if (session == updateSession) updatingUntil = 0 }

    val isNovaUpdating get() = SystemClock.elapsedRealtime() < updatingUntil

    /** Lets the store stay in front until [ms] from now. */
    fun openFor(ctx: Context, ms: Long) = prefs(ctx).edit { putLong("open_until", System.currentTimeMillis() + ms) }

    fun close(ctx: Context) = prefs(ctx).edit { remove("open_until") }

    /** A window of the store came to the front ([className] from the accessibility event). */
    fun mustLeave(ctx: Context, className: String?): Boolean {
        if (!locked(ctx) || !StoreRules.isStorePage(className)) return false
        val now = System.currentTimeMillis()
        // An "open until" far in the future means the clock was moved: ignore it.
        val until = prefs(ctx).getLong("open_until", 0).takeIf { it - now <= INSTALL_WAIT_MS } ?: 0
        return StoreRules.mustLeave(true, className, AppLock.openedByHand(ctx, StoreRules.PLAY), until, now)
    }

    /** Why Nova can't use the store's screen now, or null when it can. Checked again before every press. */
    fun notNow(ctx: Context): String? = when {
        isNovaUpdating -> "نوفا بتتحدّث دلوقتي. جرّب بعد دقيقة."
        BankPause.pausedSince(ctx) > 0 -> "تطبيق بنك مفتوح دلوقتي، ونوفا مابتلمسش الشاشة وقتها. جرّب بعد ما تخرج منه."
        ctx.getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE ->
            "شاشة القفل شغالة دلوقتي. جرّب بعد ما تخلص."
        ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked -> "الموبايل مقفول. افتحه وجرّب تاني."
        ScreenService.current == null -> "خدمة الشاشة بتاعة نوفا مقفولة، ومن غيرها مقدرش أدوس في المتجر."
        else -> null
    }

    /** Apps on Play's public search page. Only the words the user typed are sent. */
    suspend fun search(query: String): List<StoreApp> = withContext(Dispatchers.IO) {
        val url = "https://play.google.com/store/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query).addQueryParameter("c", "apps")
            // The phone's language: Nova checks the app's name on the store's page against this one.
            .addQueryParameter("hl", Locale.getDefault().language).build()
        Http.client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) error("Play ${r.code}")
            StoreRules.parseSearch(r.body?.string().orEmpty())
        }
    }

    // ---------- an app on its way ----------

    fun has(ctx: Context, pkg: String) = runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.isSuccess

    /** The apps asked for and not here yet: package → {name, until}. Saved, so the answer comes even if Nova restarts. */
    private fun wanted(ctx: Context): JSONObject =
        runCatching { JSONObject(prefs(ctx).getString("wanted", null) ?: "{}") }.getOrElse { JSONObject() }

    private fun save(ctx: Context, w: JSONObject) = prefs(ctx).edit { putString("wanted", w.toString()) }

    /** True when this app wasn't already on its way from an earlier request. */
    @Synchronized
    fun expect(ctx: Context, app: StoreApp): Boolean {
        val w = wanted(ctx)
        val new = !w.has(app.pkg)
        save(ctx, w.put(app.pkg, JSONObject().put("name", app.name).put("until", System.currentTimeMillis() + INSTALL_WAIT_MS)))
        return new
    }

    @Synchronized
    fun forget(ctx: Context, pkg: String) = save(ctx, wanted(ctx).apply { remove(pkg) })

    /** An allowed app was installed (called by [DeviceOwner.onInstalled] after the block list had its say). */
    @Synchronized
    fun installed(ctx: Context, pkg: String) {
        val name = wanted(ctx).optJSONObject(pkg)?.optString("name") ?: return
        forget(ctx, pkg)
        ChatLog.post(ctx, "«$name» نزل واتسطب ✅", FROM)
    }

    /**
     * Every 15 minutes: an app that arrived while Nova was down is said now, and one that never arrived is said once. A
     * late one may still come, so that isn't called a failure.
     */
    @Synchronized
    fun checkLate(ctx: Context) {
        val w = wanted(ctx)
        for (pkg in w.keys().asSequence().toList()) {
            val app = w.optJSONObject(pkg) ?: continue
            val late = System.currentTimeMillis() >= app.optLong("until")
            if (has(ctx, pkg)) {
                DeviceOwner.onInstalled(ctx, pkg)
                if (late) forget(ctx, pkg)
                continue
            }
            if (!late) continue
            forget(ctx, pkg)
            ChatLog.post(ctx, "عدّى نص ساعة ومقدرتش أتأكد إن «${app.optString("name")}» نزل. ممكن يكون لسه بينزل، أو النت وقف.", FROM)
        }
    }
}
