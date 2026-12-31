package com.myassistant.app.admin

import androidx.core.content.edit
import androidx.core.net.toUri
import com.myassistant.app.update.reportTo
import android.app.PendingIntent
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.core.content.ContextCompat

/** Needed for "device owner" (مالك الجهاز). Enabled once with: adb shell dpm set-device-owner com.myassistant.app/.admin.AdminReceiver */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        DeviceOwner.onBecameOwner(context)
    }
}

/** A blocked app: a package name when we know it, and the name to spot it in the store/installer. */
data class BlockedApp(val name: String, val pkg: String?)

/**
 * Full control when the app is the phone's device owner: block installing chosen apps (removed silently if they
 * get in), protect the assistant from being uninstalled, grant its own permissions, suspend apps.
 * Blocking is permanent: there is no unblock and no way to give up control from the app. The only exception is
 * [InstagramDay] (one app, once); the block comes back by itself when it ends.
 */
object DeviceOwner {
    fun admin(ctx: Context) = ComponentName(ctx, AdminReceiver::class.java)
    private fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)
    fun isOwner(ctx: Context) = runCatching { dpm(ctx).isDeviceOwnerApp(ctx.packageName) }.getOrDefault(false)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("guard", Context.MODE_PRIVATE)

    // ---------- block list ----------

    fun blocked(ctx: Context): List<BlockedApp> = prefs(ctx).getStringSet("blocked", emptySet()).orEmpty()
        .map { val p = it.split('\u0001'); BlockedApp(p[0], p.getOrNull(1)?.ifBlank { null }) }
        .sortedBy { it.name }

    private fun save(ctx: Context, list: List<BlockedApp>) {
        // stored as "name\u0001pkg"; entries are unique per package (or per name when no package)
        prefs(ctx).edit { putStringSet("blocked", list.map { it.name + '\u0001' + (it.pkg ?: "") }.toSet()) }
    }

    // ---------- temporary allow (the block itself stays; it comes back on its own) ----------

    private fun allowKey(b: BlockedApp) = b.pkg ?: ("name:" + b.name.lowercase())

    /** Until when each blocked app is allowed (epoch ms); expired entries are dropped. */
    fun allowances(ctx: Context): Map<String, Long> {
        // No allowing any more (the owner: "مفيش حاجة اسمها سماح"): anything allowed earlier is blocked again.
        if (prefs(ctx).contains("allow")) prefs(ctx).edit { remove("allow") }
        // The one way through is the day he asked for himself.
        val until = InstagramDay.until(ctx)
        return if (until > 0) mapOf(InstagramDay.PKG to until) else emptyMap()
    }

    fun isAllowedNow(ctx: Context, b: BlockedApp) = allowances(ctx).containsKey(allowKey(b))

    /** The block list minus apps that are allowed for now: what is actually enforced. */
    fun activeBlocked(ctx: Context): List<BlockedApp> = enforced(blocked(ctx), InstagramDay.active(ctx))

    /** During [InstagramDay] the list without Instagram itself (an old entry may have its name only); nothing else is let through. */
    internal fun enforced(list: List<BlockedApp>, instagramDay: Boolean): List<BlockedApp> =
        if (!instagramDay) list else list.filterNot { (it.pkg ?: knownPkg(it.name)) == InstagramDay.PKG }

    /** Until when temporary allowing is locked (the user locked themselves out of it); 0 = not locked. */
    fun allowLockedUntil(ctx: Context): Long =
        prefs(ctx).getLong("allow_lock_until", 0).takeIf { it > System.currentTimeMillis() } ?: 0

    /** Finds an installed app by its name or package. */
    fun findInstalled(ctx: Context, query: String): Pair<String, String>? {
        val pm = ctx.packageManager
        val q = query.trim()
        if (q.isEmpty()) return null
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }.distinctBy { it.second }
        return apps.firstOrNull { it.second.equals(q, true) }
            ?: apps.firstOrNull { it.first.equals(q, true) }
            ?: apps.firstOrNull { it.first.contains(q, true) }
    }

    private val KNOWN = AppLists.KNOWN

    /** An unknown name is not proof that a supplied package is wrong. */
    internal fun packageHintConflicts(name: String, hint: String, installed: List<Pair<String, String>>): Boolean {
        val q = name.trim()
        val exact = KNOWN.filterValues { names -> names.any { norm(it) == norm(q) } }.keys +
            installed.filter { (label, pkg) -> label.equals(q, true) || pkg.equals(q, true) }.map { it.second }
        val candidates = exact + listOfNotNull(q.takeIf { it.contains('.') && ' ' !in it })
        return candidates.isNotEmpty() && candidates.none { it.equals(hint.trim(), true) }
    }

    private val LIVE_NAMES = AppLists.LIVE_NAMES

    private val REELS_PKGS = AppLists.REELS_PKGS
    private val REELS_NAMES = AppLists.REELS_NAMES

    private val SHORT_VIDEO_PKGS = AppLists.SHORT_VIDEO_PKGS

    private val SOCIAL_PKGS = AppLists.SOCIAL_PKGS

    private val DEFAULT_BLOCKED = AppLists.DEFAULT_BLOCKED

    private val MANDATORY_PKGS = (SHORT_VIDEO_PKGS + REELS_PKGS + SOCIAL_PKGS).toSet()
    private val MANDATORY_NAMES = (REELS_NAMES + LIVE_NAMES + listOf(
        "TikTok", "تيك توك", "Likee", "Bigo Live", "Facebook", "فيسبوك", "فيس بوك", "Instagram", "انستجرام", "إنستجرام",
        "Snapchat", "سناب شات", "Threads",
    )).map { it.lowercase() }.toSet()

    /** Apps the shared block list (the "blocklist" module) put on every phone: same rule as the built-in ones. */
    fun forced(ctx: Context): Set<String> = prefs(ctx).getStringSet("forced", emptySet()).orEmpty()

    /**
     * From the shared block list: blocks each app (a package or a name) if it isn't blocked yet, and marks it as one that
     * can never be allowed. Returns what was newly added. A name not found on the phone is saved as it is, and [onInstalled]
     * removes that app if it ever gets installed. Names are looked up again on every run, so an app that was there before
     * Nova is found too, even when its name was already saved by [seedDefaults].
     */
    fun forceBlock(ctx: Context, items: List<String>): List<String> {
        val installed by lazy {
            val pm = ctx.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
        }
        val added = mutableListOf<String>()
        val keep = forced(ctx).toMutableSet()
        for (raw in items.map { it.trim() }.filter { it.length >= 2 }.distinct().take(500)) {
            val key = raw.lowercase()
            val have = blocked(ctx)
            val pkgs = exactPackages(raw, installed)
            val new = pkgs.filter { p -> p !in UNBLOCKED && have.none { it.pkg.equals(p, true) } }
            if (new.isNotEmpty()) {
                new.forEach { runCatching { block(ctx, raw, it) } }
                // Its packages are saved now; the name itself keeps working through [forced] (see [blockedBy]).
                save(ctx, blocked(ctx).filterNot { it.pkg == null && it.name.equals(raw, true) })
                added += raw
            } else if (pkgs.isEmpty() && have.none { it.name.equals(raw, true) }) {
                save(ctx, have + BlockedApp(raw, null))
                added += raw
            }
            keep += key
        }
        prefs(ctx).edit { putStringSet("forced", keep) }
        return added
    }

    /**
     * The packages a shared list item means; none if it's a name we don't know and isn't installed. Only a package or an
     * app's whole name counts: this blocks without asking, and "Parallel Space" must never remove "Parallel Space Lite".
     */
    internal fun exactPackages(item: String, installed: List<Pair<String, String>>): List<String> {
        if ('.' in item && ' ' !in item) return listOf(item)
        val apps = installed.distinctBy { it.second } // an app's first launcher entry is its name; the others don't count
        val known = KNOWN.filterValues { names -> names.any { norm(it) == norm(item) } }.keys
        return apps.filter { it.first.trim().equals(item, true) || it.second in known }.map { it.second }
            .ifEmpty { listOfNotNull(known.firstOrNull()) }
    }

    /**
     * The Telegram shield's session was ended from Telegram: Telegram is paused until Nova is linked again (otherwise
     * ending the session would be a one-tap way around the shield).
     */
    private fun telegramPause(ctx: Context) {
        val p = prefs(ctx)
        val want = com.myassistant.app.telegram.TgShield.revoked(ctx) && !com.myassistant.app.telegram.TgShield.relinking(ctx)
        val did = p.getBoolean("tg_paused", false)
        if (want == did || !isOwner(ctx)) return
        val pkgs = com.myassistant.app.control.TelegramGuard.PKGS.filter { installed(ctx, it) }.toTypedArray()
        if (pkgs.isEmpty()) return
        runCatching { dpm(ctx).setPackagesSuspended(admin(ctx), pkgs, want) }
        p.edit { putBoolean("tg_paused", want) }
    }

    // ---------- a blocked app's website is blocked too (in Edge), always ----------

    private val SITE_OF = AppLists.SITE_OF

    private val NO_GUESS = AppLists.NO_GUESS
    private val TLDS = AppLists.TLDS

    /** The website(s) of an app: from the table, else from its package (com.chess → chess.com), else none. */
    fun sitesOf(pkg: String): List<String> {
        SITE_OF[pkg]?.let { return it }
        val parts = pkg.lowercase().split('.')
        if (parts.size < 2 || parts[0] !in TLDS) return emptyList()
        val owner = parts[1].replace(Regex("[^a-z0-9-]"), "")
        if (owner.length < 3 || owner in NO_GUESS) return emptyList()
        return listOf("$owner.${parts[0]}")
    }

    /** Every blocked app's website (Edge blocks these for good). */
    fun blockedSites(ctx: Context): List<String> =
        blocked(ctx).flatMap { b -> (b.pkg ?: knownPkg(b.name))?.let { sitesOf(it) }.orEmpty() }.distinct()

    /** Sends sites to the Nova extension in every Edge profile that is open now (the blocklist module repeats it later). */
    fun pushSites(ctx: Context, sites: List<String>) {
        if (sites.isEmpty()) return
        com.myassistant.app.core.Background.run(ctx, "إرسال المواقع لـ Edge") {
            val profiles = runCatching { com.myassistant.app.control.BrowserBridge.profilesJson() }.getOrNull() ?: return@run
            for (i in 0 until profiles.length()) {
                val p = profiles.getJSONObject(i)
                if (!p.optBoolean("online")) continue
                for (s in sites) runCatching {
                    com.myassistant.app.control.BrowserBridge.command(p.optString("id"), "block_site", org.json.JSONObject().put("site", s), 10_000)
                }
            }
        }
    }

    /** A reels / short-video / live / social app, or one from the shared list: can't be allowed, not even for a while. */
    fun isMandatory(ctx: Context, b: BlockedApp): Boolean {
        val f = forced(ctx)
        return (b.pkg != null && (b.pkg in MANDATORY_PKGS || b.pkg.lowercase() in f)) ||
            b.name.lowercase() in MANDATORY_NAMES || b.name.lowercase() in f ||
            (b.pkg != null && KNOWN[b.pkg]?.any { it.lowercase() in MANDATORY_NAMES } == true)
    }

    /** Adds the default lists once each (keeps anything the user removed later removed). */
    fun seedDefaults(ctx: Context) {
        val p = prefs(ctx)
        // Nova is the owner's own phone only (the first-run wizard for other phones was removed), so the defaults
        // always apply, as they did there once setup was done.
        if (!p.getBoolean("seeded_v1", false)) {
            seed(ctx, DEFAULT_BLOCKED, emptyList())
            p.edit { putBoolean("seeded_v1", true) }
        }
        // Reels, short videos, live streaming and social: always (re-added if missing).
        run {
            val have = blocked(ctx)
            val missing = MANDATORY_PKGS.any { pk -> have.none { it.pkg == pk } } ||
                (REELS_NAMES + LIVE_NAMES).any { n -> have.none { it.name.equals(n, true) } }
            if (missing) seed(ctx, SHORT_VIDEO_PKGS + REELS_PKGS + SOCIAL_PKGS, REELS_NAMES + LIVE_NAMES)
            p.edit { putBoolean("seeded_v2_reels", true) }
        }
        // v5.3 blocked app cloners — but the user keeps several WhatsApp/Telegram accounts with clones: undo that.
        if (!p.getBoolean("unseeded_v4_cloners", false)) {
            save(ctx, blocked(ctx).filterNot { it.pkg in CLONER_PKGS })
            if (isOwner(ctx)) CLONER_PKGS.forEach { pk -> runCatching { dpm(ctx).setApplicationHidden(admin(ctx), pk, false) } }
            p.edit { putBoolean("unseeded_v4_cloners", true) }
        }
        runCatching { lockProfiles(ctx) }.reportTo(ctx, "قفل البروفايلات فشل")
    }

    val SPACE_PKGS = listOf(
        "com.hihonor.parallelspace", "com.hihonor.privatespace", "com.huawei.parallelspace", "com.huawei.privatespace",
        "com.samsung.knox.securefolder",
    )

    val CLONER_PKGS = listOf(
        "com.lbe.parallel.intl", "com.lbe.parallel.intl.arm64", "com.parallel.space.lite", "com.parallel.space.pro",
        "com.excelliance.dualaid", "com.ludashi.dualspace", "com.applisto.appcloner", "com.polestar.multiaccount",
        "do.multiple.cloner", "com.jumobile.multiapp",
    )

    /** No private space and no switching into a second space (a whole other phone without the blocks). Needs device owner. */
    fun lockProfiles(ctx: Context) {
        if (!isOwner(ctx)) return
        val d = dpm(ctx)
        val a = admin(ctx)
        // Plain strings, so newer ones work on any SDK; unknown ones are ignored by Android.
        // App clones (dual apps) stay allowed — the user runs several WhatsApp/Telegram accounts that way, and a
        // blocked app can't be cloned anyway (it isn't installed). Only a whole second space / private space is off.
        // No app copies or second spaces any more (the user dropped App Twin on 2026-12-07): a copy runs as another user,
        // outside Nova's DNS filter and screen guards.
        listOf("no_add_managed_profile", "no_add_clone_profile", "no_add_user")
            .forEach { r -> runCatching { d.addUserRestriction(a, r) } }
        // no_safe_boot: safe mode would start the phone without Nova (and without all its locks).
        // The user asked to close these for good: USB debugging / developer options (adb could undo everything) and
        // factory reset from Settings (it would wipe Nova and every lock).
        // (Debugging stays open only during /bank's short window, for the one-time adb grant; then it closes again.)
        listOf("no_add_private_profile", "no_user_switch", "no_safe_boot", "no_debugging_features", "no_factory_reset")
            .filterNot { it == "no_debugging_features" && BankPause.adbOpenUntil(ctx) > 0 }
            .forEach { r -> runCatching { d.addUserRestriction(a, r) } }
        // ...and the family DNS filter for the whole phone (for good; the user asked on 2026-12-05).
        if (!ProtectionLock.isOn(ctx)) runCatching { ProtectionLock.lock(ctx) }
        // The clock can't be moved while the strict mode (moving it would end the lock early) or the Instagram day runs.
        lockClock(ctx, com.myassistant.app.focus.StrictMode.active(ctx) || InstagramDay.active(ctx))
        // A new user = a whole second space (Honor "Parallel Space", Xiaomi "Second space"). Block it once the app-clone
        // profile (Honor "Twin" / dual apps) already exists, so adding WhatsApp/Telegram copies there still works.

        // The system apps behind a whole second space (Honor Parallel Space / PrivateSpace): hidden, and hidden again if
        // someone re-enables them. App Twin (the WhatsApp/Telegram copies) is a different app and stays.
        SPACE_PKGS.forEach { pk -> runCatching { d.setApplicationHidden(a, pk, true) } }
        runCatching { ProtectionLock.apply(ctx) }.reportTo(ctx, "الحماية ما اتطبقتش")
    }

    /** The clock sets itself and can't be changed by hand, or can be again. */
    internal fun lockClock(ctx: Context, on: Boolean) {
        runCatching {
            val d = dpm(ctx)
            val a = admin(ctx)
            if (on) {
                d.setAutoTimeEnabled(a, true)
                d.addUserRestriction(a, "no_config_date_time")
            } else d.clearUserRestriction(a, "no_config_date_time")
        }
    }

    /** Shows an app that an earlier block hid. */
    internal fun show(ctx: Context, pkg: String) {
        runCatching { dpm(ctx).setApplicationHidden(admin(ctx), pkg, false) }
    }

    private fun seed(ctx: Context, pkgs: List<String>, names: List<String>) {
        val have = blocked(ctx)
        val add = pkgs.filter { pk -> have.none { it.pkg == pk } }.map { BlockedApp(KNOWN[it]?.first() ?: it, it) } +
            names.filter { n -> have.none { it.name.equals(n, true) } }.map { BlockedApp(it, null) }
        // Two TikTok packages share a name: keep the name unique per package.
        save(ctx, (have + add).distinctBy { it.pkg ?: it.name })
        enforce(ctx)
    }

    private fun norm(s: String) = s.trim().lowercase().replace("إ", "ا").replace("أ", "ا").replace(" ", "")

    internal fun knownPkg(name: String): String? = KNOWN.entries.firstOrNull { e -> e.value.any { norm(it) == norm(name) } }?.key

    /** All names to look for on store screens for this blocked app (store title first). */
    fun storeNames(b: BlockedApp): List<String> =
        (((b.pkg ?: knownPkg(b.name))?.let { KNOWN[it] }.orEmpty()) + b.name).filter { it.length >= 2 }.distinct()

    /** Adds an app to the block list and removes it now if it's installed. Returns what happened. */
    fun block(ctx: Context, nameOrPkg: String, pkgHint: String? = null): String {
        if (nameOrPkg.isBlank()) return "Error: قولّي اسم البرنامج اللي عايز تمنعه."
        if (!pkgHint.isNullOrBlank()) {
            val pm = ctx.packageManager
            val installed = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }.distinctBy { it.second }
            if (packageHintConflicts(nameOrPkg, pkgHint, installed)) {
                return "Error: الحزمة مش مطابقة لاسم البرنامج. راجع الاسم والحزمة قبل المنع."
            }
        }
        val found = findInstalled(ctx, pkgHint?.trim() ?: nameOrPkg) ?: knownPkg(nameOrPkg)?.let { findInstalled(ctx, it) }
        val pkg = pkgHint?.trim()?.takeIf { it.contains('.') } ?: found?.second ?: knownPkg(nameOrPkg) ?: nameOrPkg.takeIf { it.contains('.') && ' ' !in it }
        if (pkg == ctx.packageName) return "مينفعش أمنع نفسي "
        if (pkg == InstagramDay.PKG) InstagramDay.end(ctx)
        if (pkg != null && pkg in NEVER_BLOCK) return "Edge Canary هو المتصفح الوحيد المسموح، مينفعش يتمنع"
        val name = found?.first ?: pkg?.let { KNOWN[it]?.first() } ?: nameOrPkg.trim()
        val list = blocked(ctx).filterNot { if (pkg != null) it.pkg == pkg else it.name.equals(name, true) } + BlockedApp(name, pkg)
        save(ctx, list)
        val removed = if (pkg != null && installed(ctx, pkg)) remove(ctx, pkg) else null
        // Its website goes too, always (the user's rule: a blocked app's page is blocked in the browser, no choice).
        val sites = pkg?.let { sitesOf(it) }.orEmpty()
        pushSites(ctx, sites)
        return "$name اتمنع" + (if (removed != null) " واتشال" else "") +
            (if (sites.isNotEmpty()) "، وموقعه (${sites.joinToString("، ")}) اتقفل في Edge" else "")
    }

    private fun installed(ctx: Context, pkg: String) = runCatching {
        ctx.packageManager.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES); true
    }.getOrDefault(false)

    /** Removes an app: silently when we're device owner, otherwise opens the uninstall screen (the screen service confirms it). */
    fun remove(ctx: Context, pkg: String): Boolean {
        if (pkg == ctx.packageName || pkg in NEVER_BLOCK) return false
        if (isOwner(ctx)) {
            runCatching { dpm(ctx).setApplicationHidden(admin(ctx), pkg, true) }
            val ok = runCatching {
                val pi = PendingIntent.getBroadcast(
                    ctx, pkg.hashCode(), Intent(ACTION_REMOVED).setPackage(ctx.packageName),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                ctx.packageManager.packageInstaller.uninstall(pkg, pi.intentSender)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
        pendingUninstall = pkg
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_DELETE, "package:$pkg".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return false
    }

    /** Package we asked the system to uninstall (the screen service presses OK on the confirm dialog). */
    @Volatile var pendingUninstall: String? = null

    private const val ACTION_REMOVED = "com.myassistant.app.APP_REMOVED"

    /**
     * Every web link opens in Edge Canary, and the default browser can't be changed (device owner: a "persistent
     * preferred activity" for http/https, plus the no-default-apps restriction on Android 14+).
     */
    fun lockDefaultBrowser(ctx: Context): Boolean {
        if (!isOwner(ctx)) return false
        val canary = "com.microsoft.emmx.canary"
        val target = runCatching {
            ctx.packageManager.queryIntentActivities(
                Intent(Intent.ACTION_VIEW, "https://example.com/".toUri()).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(canary), 0,
            ).firstOrNull()?.activityInfo?.let { android.content.ComponentName(it.packageName, it.name) }
        }.getOrNull() ?: return false
        val dpm = dpm(ctx)
        val admin = admin(ctx)
        for (scheme in listOf("http", "https")) runCatching {
            val f = IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT); addCategory(Intent.CATEGORY_BROWSABLE); addDataScheme(scheme)
            }
            dpm.addPersistentPreferredActivity(admin, f, target)
        }
        if (android.os.Build.VERSION.SDK_INT >= 34) runCatching { dpm.addUserRestriction(admin, "no_config_default_apps") }
        return true
    }

    /** Never blocked, hidden or removed: Edge Canary is the only browser (a name like "Edge" used to catch it by mistake). */
    private val NEVER_BLOCK = setOf("com.microsoft.emmx.canary")

    /** Taken off the block list at the owner's request (Amazon Shopping: 11 Dec 2026). */
    private val UNBLOCKED = setOf("com.amazon.mShop.android.shopping")
    private val UNBLOCKED_LOWER = UNBLOCKED.map { it.lowercase() }.toSet()

    /** Checks every blocked package and removes any that is installed. */
    fun enforce(ctx: Context) {
        // Undo a block that caught Edge Canary by mistake, and show it again if it was hidden.
        blocked(ctx).filter { p -> p.pkg != null && (p.pkg in NEVER_BLOCK || p.pkg == ctx.packageName) }.takeIf { it.isNotEmpty() }?.let { bad -> save(ctx, blocked(ctx) - bad.toSet()) }
        if (isOwner(ctx)) NEVER_BLOCK.forEach { pk -> runCatching { dpm(ctx).setApplicationHidden(admin(ctx), pk, false) } }
        // Apps the owner took off the block list for good (the shared list's "forced" mark too), shown again if hidden.
        blocked(ctx).filter { b -> b.pkg != null && b.pkg in UNBLOCKED }.takeIf { it.isNotEmpty() }?.let { gone ->
            save(ctx, blocked(ctx) - gone.toSet())
            if (isOwner(ctx)) gone.mapNotNull { it.pkg }.forEach { pk -> runCatching { dpm(ctx).setApplicationHidden(admin(ctx), pk, false) } }
        }
        forced(ctx).filter { it in UNBLOCKED_LOWER }.takeIf { it.isNotEmpty() }?.let { f ->
            prefs(ctx).edit { putStringSet("forced", forced(ctx) - f.toSet()) }
        }
        runCatching { lockDefaultBrowser(ctx) }.reportTo(ctx, "قفل المتصفح الأساسي فشل")
        runCatching { telegramPause(ctx) }.reportTo(ctx, "إيقاف تليجرام فشل")
        activeBlocked(ctx).mapNotNull { it.pkg }.filter { installed(ctx, it) }.forEach { remove(ctx, it) }
        // A new phone without Edge Canary yet keeps its browser until Canary is in (else no browser at all). Once Canary
        // is installed it can't be uninstalled, so this can't be used to get the other browsers back.
        val canaryIn = installed(ctx, "com.microsoft.emmx.canary")
        if (canaryIn) runCatching { dpm(ctx).setUninstallBlocked(admin(ctx), "com.microsoft.emmx.canary", true) }
        if (canaryIn) (forbiddenBrowsers(ctx) + KNOWN_BROWSERS.filter { installed(ctx, it) && isForbiddenBrowser(ctx, it) }).distinct()
            .forEach { runCatching { dpm(ctx).setApplicationHidden(admin(ctx), it, true) } } // hidden, not deleted: their data stays
        runCatching { lockProfiles(ctx) }.reportTo(ctx, "قفل البروفايلات فشل")
    }

    // ---------- browsers: only Chrome, Edge (and Edge Canary, for extensions) and the phone's own ----------

    /** Browsers that stay allowed besides the phone's built-in (system) ones. */
    // Only Edge Canary (it has Nova's extension). The Google app stays (search and the assistant need it).
    private val ALLOWED_BROWSERS = setOf("com.microsoft.emmx.canary", "com.google.android.googlequicksearchbox")

    private val BROWSER_NAMES = AppLists.BROWSER_NAMES

    /** Apps that can open any web link = browsers. */
    fun browserPackages(ctx: Context): Set<String> = runCatching {
        val i = Intent(Intent.ACTION_VIEW, "https://nova-browser-check.invalid/".toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        ctx.packageManager.queryIntentActivities(i, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.toSet()
    }.getOrDefault(emptySet())

    /** Any browser but Edge Canary — the phone's own built-in browser too (it gets hidden; system apps can't be removed). */
    fun isForbiddenBrowser(ctx: Context, pkg: String): Boolean =
        pkg != ctx.packageName && pkg !in ALLOWED_BROWSERS && pkg != "android" &&
            (!pkg.startsWith("com.android.") || pkg == "com.android.browser") &&
            (pkg in browserPackages(ctx) || pkg in KNOWN_BROWSERS)

    private val KNOWN_BROWSERS = AppLists.KNOWN_BROWSERS

    fun forbiddenBrowsers(ctx: Context) = browserPackages(ctx).filter { isForbiddenBrowser(ctx, it) }

    /** Names that also match store titles that only start with them ("Firefox Fast & Private Browser"). */
    fun isPrefixName(name: String) = BROWSER_NAMES.any { it.equals(name, true) }

    /** What the store guard looks for: the block list + other browsers (never allowed). */
    fun storeBlocked(ctx: Context): List<BlockedApp> = activeBlocked(ctx) + BROWSER_NAMES.map { BlockedApp(it, null) }

    /**
     * Whether /download must refuse an app, by the same lists that remove it after an install. A browser nobody has heard of
     * can't be told from its name; [onInstalled] removes that one.
     */
    fun refuses(ctx: Context, pkg: String?, name: String): Boolean {
        if (pkg != null && pkg in NEVER_BLOCK) return false
        if (pkg != null && InstagramDay.active(ctx)) {
            if (pkg == InstagramDay.PKG) return false
            if (InstagramDay.isLookalike(pkg, name)) return true
        }
        if (pkg != null && (blockedBy(pkg, name, blocked(ctx), forced(ctx)) != null || isForbiddenBrowser(ctx, pkg))) return true
        return storeBlocked(ctx).any { b -> storeNames(b).any { com.myassistant.app.control.ScreenNodes.isTitle(name, it) || norm(it) == norm(name) } }
    }

    private val lastHandled = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * The block a newly installed app falls under, or null: its package, a saved name, or a name on the shared list
     * ([forced]). The package comes first, so an app never ends up in the list twice.
     */
    internal fun blockedBy(pkg: String, label: String?, list: List<BlockedApp>, forced: Set<String>): BlockedApp? {
        fun means(name: String) = (label != null && label.trim().equals(name, true)) || knownPkg(name) == pkg
        return list.firstOrNull { it.pkg == pkg }
            ?: list.firstOrNull { it.pkg == null && means(it.name) }
            ?: forced.firstOrNull(::means)?.let { BlockedApp(label?.trim() ?: it, null) }
    }

    /** Called when an app gets installed (from the broadcast and the installer callback, so skip repeats). */
    fun onInstalled(ctx: Context, pkg: String) {
        val now = android.os.SystemClock.uptimeMillis()
        val prev = lastHandled.put(pkg, now)
        if (prev != null && now - prev < 5_000) return
        // A browser we manage just got installed: give it the website rules right away.
        if (BrowserPolicy.BROWSERS.any { it.first == pkg }) runCatching { BrowserPolicy.apply(ctx) }
        if (isForbiddenBrowser(ctx, pkg)) {
            remove(ctx, pkg)
            ContextCompat.getMainExecutor(ctx).execute {
                Toast.makeText(ctx, "المتصفح الوحيد المسموح هو Edge Canary — اتشال", Toast.LENGTH_LONG).show()
            }
            runCatching { com.myassistant.app.reading.Reading.offerInstead(ctx) }
            return
        }
        val pm = ctx.packageManager
        val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
        val list = blocked(ctx)
        val hit = blockedBy(pkg, label, list, forced(ctx))
            ?: BlockedApp(label ?: pkg, pkg).takeIf { InstagramDay.isLookalike(pkg, label) && InstagramDay.active(ctx) }
        if (hit == null) { runCatching { StoreGate.installed(ctx, pkg) }; return }
        if (hit.pkg == null) save(ctx, list - hit + hit.copy(pkg = pkg)) // learn the package for next time
        if (isAllowedNow(ctx, hit.copy(pkg = pkg))) { // allowed for now: leave it
            show(ctx, pkg)
            runCatching { StoreGate.installed(ctx, pkg) }
            return
        }
        remove(ctx, pkg)
        ContextCompat.getMainExecutor(ctx).execute { Toast.makeText(ctx, "${hit.name} ممنوع — اتشال", Toast.LENGTH_LONG).show() }
        runCatching { com.myassistant.app.reading.Reading.offerInstead(ctx) }
    }

    @Volatile private var watching = false

    /**
     * Watches installs for the whole app process (not only while the screen service runs), so a blocked
     * app is hidden and removed the moment it finishes installing. Two sources, whichever comes first:
     * the installer's own "session finished" callback and the system's "package added" broadcast.
     */
    fun watchInstalls(ctx: Context) {
        if (watching) return
        watching = true
        val app = ctx.applicationContext
        runCatching { registerInstallWatcher(app) }
        runCatching {
            val installer = app.packageManager.packageInstaller
            val pkgOf = java.util.concurrent.ConcurrentHashMap<Int, String>()
            fun learn(id: Int) { runCatching { installer.getSessionInfo(id)?.appPackageName }.getOrNull()?.let { pkgOf[id] = it } }
            installer.registerSessionCallback(object : android.content.pm.PackageInstaller.SessionCallback() {
                override fun onCreated(sessionId: Int) = learn(sessionId)
                override fun onBadgingChanged(sessionId: Int) = learn(sessionId)
                override fun onActiveChanged(sessionId: Int, active: Boolean) = learn(sessionId)
                override fun onProgressChanged(sessionId: Int, progress: Float) { if (!pkgOf.containsKey(sessionId)) learn(sessionId) }
                override fun onFinished(sessionId: Int, success: Boolean) {
                    val pkg = pkgOf.remove(sessionId) ?: return
                    if (success) com.myassistant.app.core.Background.run(app, "قواعد التطبيق الجديد") { onInstalled(app, pkg) }
                }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        }
    }

    /** Listens for installs while the given context is alive. */
    fun registerInstallWatcher(ctx: Context): BroadcastReceiver {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val pkg = i.data?.schemeSpecificPart ?: return
                runCatching { onInstalled(c.applicationContext, pkg) }
            }
        }
        val f = IntentFilter().apply { addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REPLACED); addDataScheme("package") }
        ContextCompat.registerReceiver(ctx, r, f, ContextCompat.RECEIVER_EXPORTED)
        return r
    }

    /** Text on screen that belongs to a blocked app in the store / installer, if any. */
    val STORE_PKGS = setOf(
        "com.android.vending", "com.hihonor.appmarket", "com.huawei.appmarket", "com.google.android.packageinstaller",
        "com.android.packageinstaller", "com.hihonor.packageinstaller", "com.huawei.packageinstaller",
        "com.apkpure.aegon", "com.uptodown", "com.aurora.store", "com.sec.android.app.samsungapps",
    )

    // ---------- device owner powers ----------

    fun onBecameOwner(ctx: Context) {
        runCatching { protectSelf(ctx) }
        runCatching { lockProfiles(ctx) }
        runCatching { enforce(ctx) }
    }

    /** The assistant can't be uninstalled, and gets all the permissions it asks for. */
    fun protectSelf(ctx: Context) {
        if (!isOwner(ctx)) return
        val d = dpm(ctx)
        val a = admin(ctx)
        d.setUninstallBlocked(a, ctx.packageName, true)
        val requested = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        for (p in requested) {
            runCatching { d.setPermissionGrantState(a, ctx.packageName, p, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED) }
        }
    }

    /** Stops the app from being opened (until unsuspended). */
    fun suspend(ctx: Context, pkg: String, on: Boolean): Boolean =
        isOwner(ctx) && runCatching { dpm(ctx).setPackagesSuspended(admin(ctx), arrayOf(pkg), on).isEmpty() }.getOrDefault(false)

    // ---------- notifications of other apps ----------

    fun mutedApps(ctx: Context): Set<String> = prefs(ctx).getStringSet("muted", emptySet()).orEmpty()

}


/** Puts temporarily allowed apps back under the block when their time is up. */
class RelockWorker(ctx: Context, params: androidx.work.WorkerParameters) : androidx.work.Worker(ctx, params) {
    override fun doWork(): Result {
        runCatching { DeviceOwner.enforce(applicationContext) }
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context, minutes: Long) {
            val req = androidx.work.OneTimeWorkRequestBuilder<RelockWorker>()
                .setInitialDelay(minutes, java.util.concurrent.TimeUnit.MINUTES).build()
            androidx.work.WorkManager.getInstance(ctx).enqueueUniqueWork("relock_" + minutes / 30, androidx.work.ExistingWorkPolicy.REPLACE, req)
        }
    }
}
