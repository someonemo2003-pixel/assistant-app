package com.myassistant.app.admin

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
import android.os.Build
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
 * get in), protect the assistant from being uninstalled, grant its own permissions, suspend apps, lock, reboot.
 * Blocking is permanent: there is no unblock and no way to give up control from the app. The only exception is
 * a temporary allow (max 24 h) the user asks for; the block comes back by itself when it ends.
 */
object DeviceOwner {
    const val ADB_COMMAND = "adb shell dpm set-device-owner com.myassistant.app/.admin.AdminReceiver"

    fun admin(ctx: Context) = ComponentName(ctx, AdminReceiver::class.java)
    private fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)
    fun isOwner(ctx: Context) = runCatching { dpm(ctx).isDeviceOwnerApp(ctx.packageName) }.getOrDefault(false)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("guard", Context.MODE_PRIVATE)

    // ---------- block list ----------

    fun blocked(ctx: Context): List<BlockedApp> = prefs(ctx).getStringSet("blocked", emptySet()).orEmpty()
        .map { val p = it.split('\u0001'); BlockedApp(p[0], p.getOrNull(1)?.ifBlank { null }) }
        .filterNot { isAlwaysAllowed(it) }
        .sortedBy { it.name }

    /**
     * Allowed for good at the owner's request (Instagram: 15 Dec 2026, 7.7.19): never blocked, hidden or removed, and
     * no list (built-in, shared or the user's) can put it back.
     */
    private val ALWAYS_ALLOWED = setOf("com.instagram.android")

    private fun isAlwaysAllowed(b: BlockedApp) = (b.pkg ?: knownPkg(b.name)) in ALWAYS_ALLOWED

    private fun save(ctx: Context, list: List<BlockedApp>) {
        // stored as "name\u0001pkg"; entries are unique per package (or per name when no package)
        prefs(ctx).edit().putStringSet("blocked", list.map { it.name + '\u0001' + (it.pkg ?: "") }.toSet()).apply()
    }

    // ---------- temporary allow (the block itself stays; it comes back on its own) ----------

    const val MAX_ALLOW_HOURS = 24

    private fun allowKey(b: BlockedApp) = b.pkg ?: ("name:" + b.name.lowercase())

    /** Until when each blocked app is allowed (epoch ms); expired entries are dropped. */
    fun allowances(ctx: Context): Map<String, Long> {
        // No allowing at all any more (the owner: "مفيش حاجة اسمها سماح"): anything allowed earlier is blocked again.
        if (prefs(ctx).contains("allow")) prefs(ctx).edit().remove("allow").apply()
        val now = System.currentTimeMillis()
        return PASSES.values.flatMap { ps -> passUntil(ctx, ps).takeIf { it > now }?.let { u -> ps.pkgs.map { it to u } }.orEmpty() }.toMap()
    }

    // ---------- one-time passes the owner asked for (revert this block to remove them) ----------
    // /insta: 9 Dec 2026 (round 2 on 10 Dec; round 5 on 14 Dec, 7.7.16). /tiktok: 10 Dec 2026, one day (round 2 on 14 Dec, 7.7.16).
    // They go through even while temporary allowing is locked (the owner's choice).

    /** [round]: bump it to give one more pass on every phone. [prefix]: where it is kept in prefs. */
    private class Pass(val name: String, val prefix: String, val pkgs: List<String>, val hours: Int, val round: Int)

    private val PASSES = mapOf(
        "/tiktok" to Pass("تيك توك", "tt", listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"), 24, 2),
    )
    private val PASS_PKGS by lazy { PASSES.values.flatMap { it.pkgs }.toSet() }

    private fun passUntil(ctx: Context, ps: Pass): Long =
        prefs(ctx).getLong(ps.prefix + "_pass_until", 0).takeIf { it > System.currentTimeMillis() } ?: 0

    /** Runs a pass command ("/insta", "/tiktok"): the app is allowed for its hours, once; then blocked and removed again. */
    fun runPass(ctx: Context, command: String): String {
        if (command == "/insta") return "انستجرام مسموح على طول، مش محتاج سماح."
        val ps = PASSES[command] ?: return "مفيش أمر اسمه $command"
        val p = prefs(ctx)
        val fmt = java.text.SimpleDateFormat("EEEE h:mm a", java.util.Locale("ar"))
        passUntil(ctx, ps).takeIf { it > 0 }?.let { return "${ps.name} مسموح لحد ${fmt.format(java.util.Date(it))}" }
        if (p.getInt(ps.prefix + "_pass_round", 0) >= ps.round) return "السماح لـ${ps.name} اتستخدم قبل كده، وهو لمرة واحدة بس."
        val until = System.currentTimeMillis() + ps.hours * 3_600_000L
        p.edit().putLong(ps.prefix + "_pass_until", until).putInt(ps.prefix + "_pass_round", ps.round).apply()
        if (isOwner(ctx)) ps.pkgs.forEach { runCatching { dpm(ctx).setApplicationHidden(admin(ctx), it, false) } }
        RelockWorker.schedule(ctx, ps.hours * 60L + 1)
        return "${ps.name} مسموح لمدة ${ps.hours} ساعة (لحد ${fmt.format(java.util.Date(until))})، " +
            "وبعدها هيتمنع ويتشال تاني لوحده." + if (ps.pkgs.none { installed(ctx, it) }) " نزّله من المتجر دلوقتي." else ""
    }

    @Suppress("unused")
    private fun oldAllowances(ctx: Context): Map<String, Long> {
        val now = System.currentTimeMillis()
        return prefs(ctx).getStringSet("allow", emptySet()).orEmpty().mapNotNull {
            val p = it.split('\u0001'); val until = p.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            if (until > now) p[0] to until else null
        }.toMap()
    }

    fun isAllowedNow(ctx: Context, b: BlockedApp) = allowances(ctx).containsKey(allowKey(b))

    /** The block list minus apps that are allowed for now: what is actually enforced. */
    fun activeBlocked(ctx: Context): List<BlockedApp> =
        allowances(ctx).let { a -> blocked(ctx).filterNot { allowKey(it) in a && (it.pkg in PASS_PKGS || !isMandatory(ctx, it)) } }

    /** Until when temporary allowing is locked (the user locked themselves out of it); 0 = not locked. */
    fun allowLockedUntil(ctx: Context): Long =
        prefs(ctx).getLong("allow_lock_until", 0).takeIf { it > System.currentTimeMillis() } ?: 0

    /**
     * Locks temporary allowing for [days]: no app can be allowed until then, and any allowed now is blocked again.
     * It can only be made longer — there is deliberately no way to undo or shorten it.
     */
    fun lockAllowances(ctx: Context, days: Int): String {
        val now = System.currentTimeMillis()
        val wanted = now + days.coerceIn(1, 365) * 86_400_000L
        val until = maxOf(wanted, allowLockedUntil(ctx))
        prefs(ctx).edit().putLong("allow_lock_until", until).remove("allow").apply()
        runCatching { enforce(ctx) }
        val at = java.text.SimpleDateFormat("EEEE d MMMM، h:mm a", java.util.Locale("ar")).format(java.util.Date(until))
        val longer = if (until > wanted) " (كان مقفول لمدة أطول، فسبته زي ما هو)" else ""
        return "Locked. Tell the user: السماح المؤقت مقفول لحد $at$longer. أي برنامج كان مسموح اتقفل تاني دلوقتي، " +
            "ومحدش يقدر يلغي القفل ده أو يقصّره لحد ما المدة تخلص."
    }

    /** Allows a blocked app for some hours (max 24); after that it is removed again automatically. */
    fun allowFor(ctx: Context, nameOrPkg: String, hours: Int): String {
        if (nameOrPkg.isNotEmpty() || hours >= 0) return "REFUSED: blocked apps can't be allowed at all on this phone, not even for an hour. " +
            "Tell the user kindly in one line, and don't suggest any other way to open the app."
        allowLockedUntil(ctx).takeIf { it > 0 }?.let { until ->
            val at = java.text.SimpleDateFormat("EEEE d MMMM، h:mm a", java.util.Locale("ar")).format(java.util.Date(until))
            return "REFUSED: the user locked temporary allowing until $at (their own choice, it can't be undone). " +
                "Tell them kindly in one line, and don't suggest any other way to open the app."
        }
        val q = nameOrPkg.trim()
        val pkg = knownPkg(q) ?: findInstalled(ctx, q)?.second ?: q.takeIf { it.contains('.') }
        val list = blocked(ctx)
        val hits = list.filter { b ->
            (pkg != null && b.pkg == pkg) || b.name.equals(q, true) || norm(b.name) == norm(q) ||
                (b.pkg != null && KNOWN[b.pkg]?.any { norm(it) == norm(q) } == true)
        }
        if (hits.isEmpty()) return "$q مش ممنوع أصلًا"
        if (hits.any { isMandatory(ctx, it) }) return "REFUSED: social apps, reels, short videos and live streaming are blocked for good on this phone " +
            "and can't be allowed even for a while. Tell the user kindly in one line, and don't suggest any other way to open it."
        val h = hours.coerceIn(1, MAX_ALLOW_HOURS)
        val until = System.currentTimeMillis() + h * 3_600_000L
        val keep = allowances(ctx).filterKeys { k -> hits.none { allowKey(it) == k } }
        val all = keep + hits.associate { allowKey(it) to until }
        prefs(ctx).edit().putStringSet("allow", all.map { it.key + '\u0001' + it.value }.toSet()).apply()
        if (isOwner(ctx)) hits.mapNotNull { it.pkg }.forEach { runCatching { dpm(ctx).setApplicationHidden(admin(ctx), it, false) } }
        RelockWorker.schedule(ctx, h * 60L + 1)
        val at = java.text.SimpleDateFormat("h:mm a", java.util.Locale("ar")).format(java.util.Date(until))
        val name = hits.first().name
        val installedNow = hits.mapNotNull { it.pkg }.any { installed(ctx, it) }
        return "$name مسموح لمدة $h ساعة (لحد $at)، وبعدها هيتمنع ويتشال تاني لوحده." +
            if (!installedNow) " نزّله من المتجر دلوقتي." else ""
    }

    /** Finds an installed app by its name or package. */
    fun findInstalled(ctx: Context, query: String): Pair<String, String>? {
        val pm = ctx.packageManager
        val q = query.trim()
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }.distinctBy { it.second }
        return apps.firstOrNull { it.second.equals(q, true) }
            ?: apps.firstOrNull { it.first.equals(q, true) }
            ?: apps.firstOrNull { it.first.contains(q, true) }
    }

    /** Popular apps: package → names the stores show, plus Arabic/English spellings people use. */
    private val KNOWN = mapOf(
        // Facebook / Meta
        "com.facebook.katana" to listOf("Facebook", "فيسبوك", "فيس بوك", "فيس"),
        "com.facebook.lite" to listOf("Facebook Lite", "فيسبوك لايت", "فيس لايت"),
        "com.facebook.orca" to listOf("Messenger", "ماسنجر", "مسنجر"),
        "com.instagram.android" to listOf("Instagram", "انستجرام", "إنستجرام", "انستا"),
        // App cloners (a second copy of a blocked app would get around the block)
        "com.lbe.parallel.intl" to listOf("Parallel Space", "بارالل سبيس"),
        "com.lbe.parallel.intl.arm64" to listOf("Parallel Space 64"),
        "com.parallel.space.lite" to listOf("Parallel Space Lite"),
        "com.parallel.space.pro" to listOf("Parallel Space Pro"),
        "com.excelliance.dualaid" to listOf("Dual Space"),
        "com.ludashi.dualspace" to listOf("Dual Space Lite"),
        "com.applisto.appcloner" to listOf("App Cloner"),
        "com.polestar.multiaccount" to listOf("Multi Accounts"),
        "do.multiple.cloner" to listOf("Multiple Accounts"),
        "com.jumobile.multiapp" to listOf("Multi App"),
        "com.instagram.lite" to listOf("Instagram Lite", "انستجرام لايت", "انستا لايت"),
        "com.instagram.barcelona" to listOf("Threads", "ثريدز"),
        // TikTok
        "com.zhiliaoapp.musically" to listOf("TikTok", "تيك توك", "تيكتوك"),
        "com.ss.android.ugc.trill" to listOf("TikTok", "تيك توك"),
        "com.zhiliaoapp.musically.go" to listOf("TikTok Lite", "تيك توك لايت", "تيكتوك لايت"),
        "com.ss.android.ugc.tiktok.lite" to listOf("TikTok Lite", "تيك توك لايت"),
        // Others
        "com.snapchat.android" to listOf("Snapchat", "سناب شات", "سناب"),
        "com.anghami" to listOf("Anghami", "أنغامي", "انغامي"),
        "com.spotify.music" to listOf("Spotify", "سبوتيفاي", "سبوتفاي"),
        "com.spotify.lite" to listOf("Spotify Lite", "سبوتيفاي لايت"),
        // Live streaming (Bigo Live and the like)
        "sg.bigo.live" to listOf("BIGO LIVE", "Bigo Live", "بيجو لايف", "بيجو"),
        "sg.bigo.live.lite" to listOf("BIGO LIVE Lite", "Bigo Live Lite", "بيجو لايف لايت"),
        "video.like" to listOf("Likee", "لايكي"),
        "video.like.lite" to listOf("Likee Lite", "لايكي لايت"),
        "com.sgiggle.production" to listOf("Tango", "Tango Live", "تانجو"),
        "com.asiainno.uplive" to listOf("Uplive", "أب لايف", "اب لايف"),
        "com.cmcm.live" to listOf("LiveMe", "Live.me", "لايف مي"),
        "com.mico" to listOf("MICO", "ميكو"),
        "com.yy.hiyo" to listOf("Hago", "هاجو"),
        // Short dramas / reels
        "com.storymatrix.drama" to listOf("DramaBox", "Drama Box", "دراما بوكس", "دراما بوكس"),
        "com.deepvision.shortdrama" to listOf("Drama Pops", "دراما بوبس"),
        "com.netshort.abroad" to listOf("NetShort", "نت شورت"),
        // Not requested but common
        "com.twitter.android" to listOf("X", "Twitter", "تويتر"),
        "com.google.android.youtube" to listOf("YouTube", "يوتيوب"),
        "org.telegram.messenger" to listOf("Telegram", "تيليجرام", "تليجرام"),
        "com.tencent.ig" to listOf("PUBG MOBILE", "ببجي", "PUBG"),
    )

    /** Live-streaming apps found only by their store name (package not known for sure). */
    private val LIVE_NAMES = listOf("StreamKar", "Poppo Live", "BuzzCast", "Soulchill", "Kumu", "Ligo", "Yalla Live", "Chamet", "Tumile", "MeYo")

    /** Short-drama and reels apps the user asked to block (2nd list, added once). */
    private val REELS_PKGS = listOf("com.storymatrix.drama", "com.deepvision.shortdrama", "com.netshort.abroad")
    private val REELS_NAMES = listOf(
        "ReelShort", "ShortMax", "GoodShort", "FlexTV", "DramaWave", "MoboReels", "Playlet", "ShortTV", "StardustTV",
        "Kalos TV", "DramaShorts", "My Drama", "TopShort", "iDrama", "FreeReels", "Kwai", "Snack Video", "Moj", "Josh",
        "Triller", "Lemon8", "Chingari", "Zili", "Vigo Video",
    )

    /**
     * Short videos and live streaming (TikTok, Likee, Bigo…): blocked on every phone, no choice, and never allowed even
     * for an hour (the owner's rule: "الريلزات محظورة إجباري").
     */
    private val SHORT_VIDEO_PKGS = listOf(
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go", "com.ss.android.ugc.tiktok.lite",
        "sg.bigo.live", "sg.bigo.live.lite", "video.like", "video.like.lite", "com.sgiggle.production",
        "com.asiainno.uplive", "com.cmcm.live", "com.mico", "com.yy.hiyo",
    )

    /** Social apps (Facebook, Instagram, Snapchat, Threads): every phone, no choice, never allowed (the owner's rule). */
    private val SOCIAL_PKGS = listOf(
        // Telegram apps other than the official one (they show what Telegram hides, and skip Nova's Telegram guard)
        "org.thunderdog.challegram", "org.telegram.plus", "nekox.messenger", "tw.nekomimi.nekogram", "com.exteragram.messenger",
        "org.forkgram.messenger", "app.nicegram", "uz.unnarsx.cherrygram", "org.telegram.mdgram", "ir.ilmili.telegraph",
        "com.iMe.android", "org.telegram.bgram", "com.radolyn.ayugram", "com.xplus.messenger", "org.telegram.messenger.alpha",
        "com.facebook.katana", "com.facebook.lite",
        "com.snapchat.android", "com.instagram.android", "com.instagram.lite", "com.instagram.barcelona",
    )

    /** The rest of the owner's list (music, chess): on every phone too, so friends get an exact copy of his blocks. */
    private val DEFAULT_BLOCKED = listOf("com.anghami", "com.spotify.music", "com.spotify.lite", "com.chess", "org.lichess.mobileapp")

    private val MANDATORY_PKGS = (SHORT_VIDEO_PKGS + REELS_PKGS + SOCIAL_PKGS).toSet() - ALWAYS_ALLOWED
    private val MANDATORY_NAMES = (REELS_NAMES + LIVE_NAMES + listOf(
        "TikTok", "تيك توك", "Likee", "Bigo Live", "Facebook", "فيسبوك", "فيس بوك", "Instagram", "انستجرام", "إنستجرام",
        "Snapchat", "سناب شات", "Threads",
    )).map { it.lowercase() }.toSet()

    /** Apps the shared block list (the "blocklist" module) put on every phone: same rule as the built-in ones. */
    fun forced(ctx: Context): Set<String> = prefs(ctx).getStringSet("forced", emptySet()).orEmpty()

    /**
     * From the shared block list: blocks each app (a package or a name) if it isn't blocked yet, and marks it as one that
     * can never be allowed. Returns what was newly added.
     */
    fun forceBlock(ctx: Context, items: List<String>): List<String> {
        val added = mutableListOf<String>()
        val keep = forced(ctx).toMutableSet()
        for (raw in items.map { it.trim() }.filter { it.length >= 2 }.distinct().take(500)) {
            val key = raw.lowercase()
            val have = blocked(ctx)
            val already = have.any { (it.pkg != null && it.pkg.equals(raw, true)) || it.name.equals(raw, true) }
            if (!already) { runCatching { block(ctx, raw, raw.takeIf { '.' in it && ' ' !in it }) }; added += raw }
            keep += key
        }
        prefs(ctx).edit().putStringSet("forced", keep).apply()
        return added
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
        p.edit().putBoolean("tg_paused", want).apply()
    }

    // ---------- a blocked app's website is blocked too (in Edge), always ----------

    private val SITE_OF = mapOf(
        "com.facebook.katana" to listOf("facebook.com", "fb.com", "fb.watch"), "com.facebook.lite" to listOf("facebook.com", "fb.com"),
        "com.facebook.orca" to listOf("messenger.com"),
        "com.instagram.android" to listOf("instagram.com"), "com.instagram.lite" to listOf("instagram.com"),
        "com.instagram.barcelona" to listOf("threads.net", "threads.com"),
        "com.snapchat.android" to listOf("snapchat.com"),
        "com.zhiliaoapp.musically" to listOf("tiktok.com"), "com.ss.android.ugc.trill" to listOf("tiktok.com"),
        "com.zhiliaoapp.musically.go" to listOf("tiktok.com"), "com.ss.android.ugc.tiktok.lite" to listOf("tiktok.com"),
        "video.like" to listOf("likee.video"), "video.like.lite" to listOf("likee.video"),
        "sg.bigo.live" to listOf("bigo.tv"), "sg.bigo.live.lite" to listOf("bigo.tv"),
        "com.kwai.video" to listOf("kwai.com"), "com.storymatrix.drama" to listOf("reelshort.com"),
        "com.anghami" to listOf("anghami.com"), "com.spotify.music" to listOf("spotify.com"), "com.spotify.lite" to listOf("spotify.com"),
        "com.chess" to listOf("chess.com"), "org.lichess.mobileapp" to listOf("lichess.org"),
        "com.twitter.android" to listOf("x.com", "twitter.com"), "com.reddit.frontpage" to listOf("reddit.com"),
        "com.pinterest" to listOf("pinterest.com"), "tv.twitch.android.app" to listOf("twitch.tv"),
        "com.netflix.mediaclient" to listOf("netflix.com"), "com.discord" to listOf("discord.com"),
    )

    /** Owners whose domain is the whole internet's plumbing (google.com, microsoft.com…): never guessed from a package. */
    private val NO_GUESS = setOf(
        "google", "android", "microsoft", "samsung", "sec", "hihonor", "huawei", "honor", "xiaomi", "miui", "oppo", "coloros",
        "heytap", "vivo", "oneplus", "motorola", "sony", "lge", "mediatek", "qualcomm", "whatsapp", "myassistant", "apple",
        "transsion", "realme", "nothing", "asus", "lenovo", "zte", "tcl", "nokia", "hmd", "facebook",
    )
    private val TLDS = setOf("com", "org", "net", "io", "app", "tv", "co", "me", "video", "live", "gg", "ai", "fm")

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
        Thread {
            val profiles = runCatching { com.myassistant.app.control.BrowserBridge.profilesJson() }.getOrNull() ?: return@Thread
            for (i in 0 until profiles.length()) {
                val p = profiles.getJSONObject(i)
                if (!p.optBoolean("online")) continue
                for (s in sites) runCatching {
                    com.myassistant.app.control.BrowserBridge.command(p.optString("id"), "block_site", org.json.JSONObject().put("site", s), 10_000)
                }
            }
        }.start()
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
        // A new phone gets the blocks once its owner went through the setup wizard (and agreed to the protection).
        val ready = com.myassistant.app.setup.Setup.done(ctx)
        if (ready && !p.getBoolean("seeded_v1", false)) {
            seed(ctx, DEFAULT_BLOCKED, emptyList())
            p.edit().putBoolean("seeded_v1", true).apply()
        }
        // Reels, short videos, live streaming and social: every phone, always (re-added if missing).
        if (ready) {
            val have = blocked(ctx)
            val missing = MANDATORY_PKGS.any { pk -> have.none { it.pkg == pk } } ||
                (REELS_NAMES + LIVE_NAMES).any { n -> have.none { it.name.equals(n, true) } }
            if (missing) seed(ctx, (SHORT_VIDEO_PKGS + REELS_PKGS + SOCIAL_PKGS).filterNot { it in ALWAYS_ALLOWED }, REELS_NAMES + LIVE_NAMES)
            p.edit().putBoolean("seeded_v2_reels", true).apply()
        }
        // v5.3 blocked app cloners — but the user keeps several WhatsApp/Telegram accounts with clones: undo that.
        if (!p.getBoolean("unseeded_v4_cloners", false)) {
            save(ctx, blocked(ctx).filterNot { it.pkg in CLONER_PKGS })
            if (isOwner(ctx)) CLONER_PKGS.forEach { pk -> runCatching { dpm(ctx).setApplicationHidden(admin(ctx), pk, false) } }
            p.edit().putBoolean("unseeded_v4_cloners", true).apply()
        }
        runCatching { lockProfiles(ctx) }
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
        listOf("no_add_private_profile", "no_user_switch", "no_safe_boot", "no_debugging_features", "no_factory_reset")
            .forEach { r -> runCatching { d.addUserRestriction(a, r) } }
        // ...and the family DNS filter for the whole phone (for good; the user asked on 2026-12-05).
        if (!ProtectionLock.isOn(ctx)) runCatching { ProtectionLock.lock(ctx) }
        // The clock can't be moved while the strict mode runs (moving it would end the lock early).
        runCatching {
            if (com.myassistant.app.focus.StrictMode.active(ctx)) {
                if (android.os.Build.VERSION.SDK_INT >= 30) d.setAutoTimeEnabled(a, true)
                d.addUserRestriction(a, "no_config_date_time")
            } else d.clearUserRestriction(a, "no_config_date_time")
        }
        // A new user = a whole second space (Honor "Parallel Space", Xiaomi "Second space"). Block it once the app-clone
        // profile (Honor "Twin" / dual apps) already exists, so adding WhatsApp/Telegram copies there still works.

        // The system apps behind a whole second space (Honor Parallel Space / PrivateSpace): hidden, and hidden again if
        // someone re-enables them. App Twin (the WhatsApp/Telegram copies) is a different app and stays.
        SPACE_PKGS.forEach { pk -> runCatching { d.setApplicationHidden(a, pk, true) } }
        runCatching { ProtectionLock.apply(ctx) }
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

    private fun knownPkg(name: String): String? = KNOWN.entries.firstOrNull { e -> e.value.any { norm(it) == norm(name) } }?.key

    /** All names to look for on store screens for this blocked app (store title first). */
    fun storeNames(b: BlockedApp): List<String> =
        (((b.pkg ?: knownPkg(b.name))?.let { KNOWN[it] }.orEmpty()) + b.name).filter { it.length >= 2 }.distinct()

    /** Adds an app to the block list and removes it now if it's installed. Returns what happened. */
    fun block(ctx: Context, nameOrPkg: String, pkgHint: String? = null): String {
        val found = findInstalled(ctx, pkgHint ?: nameOrPkg) ?: knownPkg(nameOrPkg)?.let { findInstalled(ctx, it) }
        val pkg = pkgHint?.takeIf { it.contains('.') } ?: found?.second ?: knownPkg(nameOrPkg) ?: nameOrPkg.takeIf { it.contains('.') && ' ' !in it }
        if (pkg == ctx.packageName) return "مينفعش أمنع نفسي "
        if (pkg != null && pkg in NEVER_BLOCK) return "Edge Canary هو المتصفح الوحيد المسموح، مينفعش يتمنع"
        if (pkg != null && pkg in ALWAYS_ALLOWED) return "انستجرام مسموح على طول، مش هيتمنع"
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
        if (pkg == ctx.packageName || pkg in NEVER_BLOCK || pkg in ALWAYS_ALLOWED) return false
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
            ctx.startActivity(Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return false
    }

    /** Package we asked the system to uninstall (the screen service presses OK on the confirm dialog). */
    @Volatile var pendingUninstall: String? = null

    private const val ACTION_REMOVED = "com.myassistant.app.APP_REMOVED"

    /** Checks every blocked package and removes any that is installed. */
    /**
     * Every web link opens in Edge Canary, and the default browser can't be changed (device owner: a "persistent
     * preferred activity" for http/https, plus the no-default-apps restriction on Android 14+).
     */
    fun lockDefaultBrowser(ctx: Context): Boolean {
        if (!isOwner(ctx)) return false
        val canary = "com.microsoft.emmx.canary"
        val target = runCatching {
            ctx.packageManager.queryIntentActivities(
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(canary), 0,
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

    fun enforce(ctx: Context) {
        // Undo a block that caught Edge Canary by mistake, and show it again if it was hidden.
        blocked(ctx).filter { p -> p.pkg != null && (p.pkg in NEVER_BLOCK || p.pkg == ctx.packageName) }.takeIf { it.isNotEmpty() }?.let { bad -> save(ctx, blocked(ctx) - bad.toSet()) }
        if (isOwner(ctx)) NEVER_BLOCK.forEach { pk -> runCatching { dpm(ctx).setApplicationHidden(admin(ctx), pk, false) } }
        // Apps allowed for good: off the stored list and the shared list's "forced" mark, and shown again if hidden.
        val raw = prefs(ctx).getStringSet("blocked", emptySet()).orEmpty()
        val kept = raw.filterNot { e -> val p = e.split('\u0001'); isAlwaysAllowed(BlockedApp(p[0], p.getOrNull(1)?.ifBlank { null })) }.toSet()
        if (kept.size != raw.size) prefs(ctx).edit().putStringSet("blocked", kept).apply()
        val allowedNames = ALWAYS_ALLOWED.flatMap { pk -> listOf(pk) + KNOWN[pk].orEmpty() }.map { it.lowercase() }.toSet()
        forced(ctx).filter { it in allowedNames }.takeIf { it.isNotEmpty() }?.let { f ->
            prefs(ctx).edit().putStringSet("forced", forced(ctx) - f.toSet()).apply()
        }
        if (isOwner(ctx)) ALWAYS_ALLOWED.forEach { pk -> runCatching { dpm(ctx).setApplicationHidden(admin(ctx), pk, false) } }
        runCatching { lockDefaultBrowser(ctx) }
        runCatching { telegramPause(ctx) }
        activeBlocked(ctx).mapNotNull { it.pkg }.filter { installed(ctx, it) }.forEach { remove(ctx, it) }
        // A new phone without Edge Canary yet keeps its browser until Canary is in (else no browser at all). Once Canary
        // is installed it can't be uninstalled, so this can't be used to get the other browsers back.
        val canaryIn = installed(ctx, "com.microsoft.emmx.canary")
        if (canaryIn) runCatching { dpm(ctx).setUninstallBlocked(admin(ctx), "com.microsoft.emmx.canary", true) }
        if (browsersOnly(ctx) && canaryIn) (forbiddenBrowsers(ctx) + KNOWN_BROWSERS.filter { installed(ctx, it) && isForbiddenBrowser(ctx, it) }).distinct()
            .forEach { runCatching { dpm(ctx).setApplicationHidden(admin(ctx), it, true) } } // hidden, not deleted: their data stays
        runCatching { lockProfiles(ctx) }
    }

    // ---------- browsers: only Chrome, Edge (and Edge Canary, for extensions) and the phone's own ----------

    /** Browsers that stay allowed besides the phone's built-in (system) ones. */
    // Only Edge Canary (it has Nova's extension). The Google app stays (search and the assistant need it).
    private val ALLOWED_BROWSERS = setOf("com.microsoft.emmx.canary", "com.google.android.googlequicksearchbox")

    /** Store names of other browsers, so their install button gets covered in the store. */
    private val BROWSER_NAMES = listOf(
        "Firefox", "Firefox Focus", "Firefox Nightly", "Firefox Beta", "Opera", "Opera Mini", "Opera GX", "Opera Touch",
        "Brave", "DuckDuckGo", "Samsung Internet", "UC Browser", "UC Mini", "Vivaldi", "Tor Browser", "Yandex", "Yandex Browser",
        "Kiwi Browser", "Mi Browser", "Puffin", "Dolphin", "Via Browser", "Ecosia", "Aloha", "Phoenix Browser", "Mint Browser",
        "Chrome Beta", "Chrome Dev", "Chrome Canary", "Edge Beta", "Edge Dev", "Mull", "Cromite", "Bromite",
        "Hermit", "Lemur Browser", "Quetta", "Maxthon", "Avast Secure Browser", "AVG Secure Browser", "Aloha Browser",
        "Google Chrome", "Chrome",
    )

    /** Always on: other browsers are never allowed. */
    @Suppress("UNUSED_PARAMETER")
    fun browsersOnly(ctx: Context) = true

    /** Apps that can open any web link = browsers. */
    fun browserPackages(ctx: Context): Set<String> = runCatching {
        val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://nova-browser-check.invalid/")).addCategory(Intent.CATEGORY_BROWSABLE)
        ctx.packageManager.queryIntentActivities(i, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.toSet()
    }.getOrDefault(emptySet())

    private fun isSystemApp(ctx: Context, pkg: String) = runCatching {
        val f = ctx.packageManager.getApplicationInfo(pkg, 0).flags
        f and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0 || f and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
    }.getOrDefault(true)

    /** Any browser but Edge Canary — the phone's own built-in browser too (it gets hidden; system apps can't be removed). */
    fun isForbiddenBrowser(ctx: Context, pkg: String): Boolean =
        pkg != ctx.packageName && pkg !in ALLOWED_BROWSERS && pkg != "android" &&
            (!pkg.startsWith("com.android.") || pkg == "com.android.browser") &&
            (pkg in browserPackages(ctx) || pkg in KNOWN_BROWSERS)

    /** Browsers that may not show up as "can open any link" (hidden, or the phone's own). */
    private val KNOWN_BROWSERS = setOf(
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
        "com.microsoft.emmx", "com.microsoft.emmx.beta", "com.microsoft.emmx.dev",
        "com.hihonor.baidu.browser", "com.hihonor.browser", "com.huawei.browser", "com.sec.android.app.sbrowser",
        "org.mozilla.firefox", "org.mozilla.focus", "com.opera.browser", "com.opera.mini.native", "com.brave.browser",
        "com.duckduckgo.mobile.android", "com.UCMobile.intl", "com.kiwibrowser.browser", "com.vivaldi.browser",
        "com.yandex.browser", "mark.via.gp", "com.mi.globalbrowser", "com.ecosia.android",
        "com.android.browser", "com.sec.android.app.sbrowser.beta", "org.mozilla.firefox_beta", "org.mozilla.fenix",
        "com.opera.gx", "com.opera.browser.beta", "com.opera.mini.native.beta", "com.microsoft.bing", "com.cloudmosa.puffinFree",
        "com.aloha.browser", "com.brave.browser_beta", "com.brave.browser_nightly", "org.torproject.torbrowser",
        "com.ucmobile.lite", "com.qwant.liberty", "com.mycompany.app.soulbrowser", "com.stoutner.privacybrowser.standard",
        "com.microsoft.emmx.local", "com.coloros.browser", "com.heytap.browser", "com.vivo.browser", "com.oppo.browser",
        "com.transsion.phoenix", "com.android.chrome.beta",
    )

    fun forbiddenBrowsers(ctx: Context) = browserPackages(ctx).filter { isForbiddenBrowser(ctx, it) }

    /** Names that also match store titles that only start with them ("Firefox Fast & Private Browser"). */
    fun isPrefixName(name: String) = BROWSER_NAMES.any { it.equals(name, true) }

    /** What the store guard looks for: the block list + other browsers when that rule is on. */
    fun storeBlocked(ctx: Context): List<BlockedApp> =
        activeBlocked(ctx) + if (browsersOnly(ctx)) BROWSER_NAMES.map { BlockedApp(it, null) } else emptyList()

    private val lastHandled = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Called when an app gets installed (from the broadcast and the installer callback, so skip repeats). */
    fun onInstalled(ctx: Context, pkg: String) {
        val now = android.os.SystemClock.uptimeMillis()
        val prev = lastHandled.put(pkg, now)
        if (prev != null && now - prev < 5_000) return
        // A browser we manage just got installed: give it the website rules right away.
        if (BrowserPolicy.BROWSERS.any { it.first == pkg }) runCatching { BrowserPolicy.apply(ctx) }
        if (browsersOnly(ctx) && isForbiddenBrowser(ctx, pkg)) {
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
        val hit = list.firstOrNull { it.pkg == pkg || (it.pkg == null && ((label != null && label.equals(it.name, true)) || knownPkg(it.name) == pkg)) } ?: return
        if (hit.pkg == null) save(ctx, list - hit + hit.copy(pkg = pkg)) // learn the package for next time
        if (isAllowedNow(ctx, hit) || isAllowedNow(ctx, hit.copy(pkg = pkg))) return // allowed for now: leave it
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
                    if (success) Thread { runCatching { onInstalled(app, pkg) } }.start()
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
            if (p == "android.permission.ACCESS_BACKGROUND_LOCATION" && Build.VERSION.SDK_INT < 29) continue
            runCatching { d.setPermissionGrantState(a, ctx.packageName, p, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED) }
        }
    }

    /** Stops the app from being opened (until unsuspended). */
    fun suspend(ctx: Context, pkg: String, on: Boolean): Boolean =
        isOwner(ctx) && runCatching { dpm(ctx).setPackagesSuspended(admin(ctx), arrayOf(pkg), on).isEmpty() }.getOrDefault(false)

    // ---------- notifications of other apps ----------

    fun mutedApps(ctx: Context): Set<String> = prefs(ctx).getStringSet("muted", emptySet()).orEmpty()

    /**
     * Turns an app's notifications off (or back on) without opening Settings. As device owner on Android 13+ this
     * takes away the app's notification permission (silent, survives reboots); otherwise Nova's notification
     * reader removes them as they arrive.
     */
    fun muteNotifications(ctx: Context, pkg: String, mute: Boolean): String {
        val set = mutedApps(ctx).toMutableSet().apply { if (mute) add(pkg) else remove(pkg) }
        prefs(ctx).edit().putStringSet("muted", set).apply()
        var system = false
        if (isOwner(ctx) && Build.VERSION.SDK_INT >= 33) {
            system = runCatching {
                dpm(ctx).setPermissionGrantState(
                    admin(ctx), pkg, android.Manifest.permission.POST_NOTIFICATIONS,
                    if (mute) DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED else DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
                )
            }.getOrDefault(false)
            if (!mute && system) runCatching {
                dpm(ctx).setPermissionGrantState(admin(ctx), pkg, android.Manifest.permission.POST_NOTIFICATIONS, DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT)
            }
        }
        return if (system) "system" else "listener"
    }

    fun lockNow(ctx: Context) = runCatching { dpm(ctx).lockNow() }.isSuccess

    fun reboot(ctx: Context) = isOwner(ctx) && runCatching { dpm(ctx).reboot(admin(ctx)) }.isSuccess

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
