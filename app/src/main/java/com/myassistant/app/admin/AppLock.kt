package com.myassistant.app.admin

import android.app.Notification
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.AudioManager
import android.view.inputmethod.InputMethodManager
import androidx.core.content.edit
import com.myassistant.app.control.NotificationReader
import com.myassistant.app.focus.StrictMode
import com.myassistant.app.tools.hasUsageAccess
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The apps the owner locks from the "applock" module's page, the way [StoreGate] locks the store: opened by hand they
 * close, opened by another app they stay. Nothing is hidden, suspended or stopped. It isn't one of the permanent blocks:
 * the owner takes an app off whenever he wants, and switching the module off frees them all.
 *
 * What can never be locked is decided here and not in the module.
 */
object AppLock {
    const val MODULE = "applock"
    private const val LOOK_BACK_MS = 10 * 60_000L
    private const val LONG_LOOK_BACK_MS = 12 * 60 * 60_000L

    /** [name] is what the owner typed; the package is fixed the moment he adds it. */
    data class App(val name: String, val pkg: String)

    // ---------- the rules, apart from Android so they can be tested ----------

    /** Payment apps [BankPause.isBank] doesn't recognise by name. */
    private val PAY_PKGS = setOf(
        "com.redotpay", // RedotPay
        "com.emeint.android.myservices", // Ana Vodafone (Vodafone Cash)
        "com.paypal.android.p2pmobile", "com.binance.dev", "com.google.android.apps.walletnfcrel",
    )

    internal fun isPayment(pkg: String) = BankPause.isBank(pkg) || pkg in PAY_PKGS

    private val SYSTEM_PARTS = listOf("systemui", "packageinstaller", "permissioncontroller", "incallui", "telecom")

    internal fun isSystemPart(pkg: String) = pkg == "android" || pkg == "com.android.settings" || SYSTEM_PARTS.any { it in pkg }

    private val RINGING = Regex("call|voip|incoming|ringing|alarm", RegexOption.IGNORE_CASE)

    /** A screen of the app itself. Its small windows (toasts, menus) and anything that may be a call or an alarm aren't. */
    internal fun isOwnScreen(className: String?): Boolean =
        className != null && '.' in className && !className.startsWith("android.") && !RINGING.containsMatchIn(className.substringAfterLast('.'))

    /** The phone's own search, as the module names it. Only a system app with "search" in its name is taken. */
    internal fun isSearchApp(pkg: String, system: Boolean) = system && "search" in pkg.lowercase(Locale.ROOT) && !isPayment(pkg)

    private fun norm(s: String) = s.trim().lowercase(Locale.ROOT)
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي').replace('ة', 'ه').replace(" ", "")

    /** The one installed app (label to package) with this name or package; null when there's none or more than one. */
    internal fun match(typed: String, installed: List<Pair<String, String>>, known: String?): String? {
        installed.firstOrNull { it.second == typed.trim() }?.let { return it.second }
        val same = installed.filter { norm(it.first) == norm(typed) }.map { it.second }.distinct()
        return if (same.isEmpty()) known?.takeIf { k -> installed.any { it.second == k } } else same.singleOrNull()
    }

    // ---------- the list ----------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("app_lock", Context.MODE_PRIVATE)

    fun apps(ctx: Context): List<App> = runCatching {
        val a = JSONArray(prefs(ctx).getString("apps", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { App(it.getString("name"), it.getString("pkg")) }
    }.getOrDefault(emptyList())

    private val worker = Executors.newSingleThreadExecutor()

    /** A list that is still being saved. */
    @Volatile private var saving: List<String>? = null

    /** The list for the module's page, the last change included. */
    fun names(ctx: Context): List<String> = saving ?: apps(ctx).map { it.name }

    /** The whole list as the owner left it on the module's page. Reads every app's name, so not on the caller's thread. */
    fun setNames(ctx: Context, names: List<String>) {
        saving = names
        worker.execute {
            try { save(ctx, names) } finally { if (saving === names) saving = null }
        }
    }

    private fun save(ctx: Context, names: List<String>) {
        val before = apps(ctx).associateBy { it.name }
        val pm = ctx.packageManager
        val installed by lazy {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }.distinct()
        }
        val problems = mutableListOf<String>()
        val apps = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct().mapNotNull { name ->
            before[name]?.let { return@mapNotNull it }
            val pkg = match(name, installed, DeviceOwner.knownPkg(name))
            val why = if (pkg == null) "مش لاقي تطبيق متسطب اسمه بالظبط كده، أو فيه أكتر من واحد بنفس الاسم" else refusal(ctx, pkg)
            if (pkg == null || why != null) { problems += "«$name»: $why"; null } else App(name, pkg)
        }.distinctBy { it.pkg }
        prefs(ctx).edit {
            putString("apps", JSONArray(apps.map { JSONObject().put("name", it.name).put("pkg", it.pkg) }).toString())
            putStringSet("pkgs", apps.map { it.pkg }.toSet())
            putString("problems", JSONArray(problems).toString())
        }
    }

    /** Why an app can't be locked, or null when it can. */
    private fun refusal(ctx: Context, pkg: String): String? = when {
        isPayment(pkg) -> "تطبيق دفع أو بنك، ونوفا مش بتقفلهم"
        pkg == StoreRules.PLAY -> "المتجر ليه مفتاح لوحده فوق"
        pkg == ctx.packageName || pkg == homePackage(ctx) || pkg == StrictMode.dialer(ctx) || isSystemPart(pkg) || isKeyboard(ctx, pkg) ->
            "الموبايل محتاجه مفتوح"
        else -> null
    }

    private fun isKeyboard(ctx: Context, pkg: String) = runCatching {
        ctx.getSystemService(InputMethodManager::class.java).inputMethodList.any { it.packageName == pkg }
    }.getOrDefault(false)

    /** From the module: the phone's search apps, whose results count as opened by hand. Returns what its page shows. */
    fun sync(ctx: Context, searchApps: List<String>): JSONObject {
        val search = searchApps.take(10).filter { pkg ->
            val flags = runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).flags }.getOrDefault(0)
            isSearchApp(pkg, flags and ApplicationInfo.FLAG_SYSTEM != 0)
        }.toSet()
        prefs(ctx).edit { putStringSet("search", search) }
        return JSONObject().put("store", StoreGate.locked(ctx)).put("apps", JSONArray(apps(ctx).map { it.name }))
            .put("problems", runCatching { JSONArray(prefs(ctx).getString("problems", "[]")) }.getOrElse { JSONArray() })
            .put("search", JSONArray(search.toList())).put("usage_access", hasUsageAccess(ctx))
    }

    // ---------- the lock ----------

    private fun homePackage(ctx: Context): String? = runCatching {
        ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
    }.getOrNull()

    /** A window of [pkg] came to the front ([className] from the accessibility event). */
    fun mustLeave(ctx: Context, pkg: String, className: String?): Boolean =
        pkg in prefs(ctx).getStringSet("pkgs", null).orEmpty() &&
            ctx.getSharedPreferences("modules", Context.MODE_PRIVATE).getBoolean("on_$MODULE", true) &&
            isOwnScreen(className) && refusal(ctx, pkg) == null && !inCall(ctx, pkg) && openedByHand(ctx, pkg)

    /** A call is on or ringing, in this app or any other: a call's screen is never closed. */
    private fun inCall(ctx: Context, pkg: String): Boolean =
        ctx.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL ||
            NotificationReader.current?.live().orEmpty().any { it.packageName == pkg && it.notification.category == Notification.CATEGORY_CALL }

    /** True only when usage events show the home screen or the phone's search was in front right before [pkg]. */
    fun openedByHand(ctx: Context, pkg: String): Boolean {
        // The phone may have sat on its home screen for longer than the short look: then nothing at all is in it.
        val last = lastBefore(ctx, pkg, LOOK_BACK_MS) ?: lastBefore(ctx, pkg, LONG_LOOK_BACK_MS) ?: return false
        return isByHand(ctx, last)
    }

    private fun isByHand(ctx: Context, from: String) = from == homePackage(ctx) || from in prefs(ctx).getStringSet("search", null).orEmpty()

    /**
     * Whether going home now can only close [pkg]: the window in front ([front]) is still its own, or the one it was
     * opened from while the screen changes. Any other app that came up meanwhile isn't touched.
     */
    fun safeToLeave(ctx: Context, pkg: String, front: String?) = front == null || front == pkg || isByHand(ctx, front)

    private fun lastBefore(ctx: Context, pkg: String, lookBack: Long): String? = runCatching {
        val now = System.currentTimeMillis()
        val events = ctx.getSystemService(UsageStatsManager::class.java).queryEvents(now - lookBack, now)
        val e = UsageEvents.Event()
        var last: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED && e.packageName != pkg && e.packageName != "com.android.systemui") {
                last = e.packageName
            }
        }
        last
    }.getOrNull()
}
