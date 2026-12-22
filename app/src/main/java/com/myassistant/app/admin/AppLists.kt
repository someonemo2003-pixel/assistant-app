package com.myassistant.app.admin

/**
 * The fixed lists behind the app blocker (package and store names, their websites, the browsers), kept apart from
 * [DeviceOwner]'s logic so each is easier to read and update.
 */
internal object AppLists {
    /** Popular apps: package → names the stores show, plus Arabic/English spellings people use. */
    val KNOWN = mapOf(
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
        // Taken off the block list (see UNBLOCKED)
        "com.chess" to listOf("Chess", "Chess.com"),
        "org.lichess.mobileapp" to listOf("Lichess"),
        // Not requested but common
        "com.twitter.android" to listOf("X", "Twitter", "تويتر"),
        "com.google.android.youtube" to listOf("YouTube", "يوتيوب"),
        "org.telegram.messenger" to listOf("Telegram", "تيليجرام", "تليجرام"),
        "com.tencent.ig" to listOf("PUBG MOBILE", "ببجي", "PUBG"),
    )

    /** Live-streaming apps found only by their store name (package not known for sure). */
    val LIVE_NAMES = listOf("StreamKar", "Poppo Live", "BuzzCast", "Soulchill", "Kumu", "Ligo", "Yalla Live", "Chamet", "Tumile", "MeYo")

    /** Short-drama and reels apps the user asked to block (2nd list, added once). */
    val REELS_PKGS = listOf("com.storymatrix.drama", "com.deepvision.shortdrama", "com.netshort.abroad")

    val REELS_NAMES = listOf(
        "ReelShort", "ShortMax", "GoodShort", "FlexTV", "DramaWave", "MoboReels", "Playlet", "ShortTV", "StardustTV",
        "Kalos TV", "DramaShorts", "My Drama", "TopShort", "iDrama", "FreeReels", "Kwai", "Snack Video", "Moj", "Josh",
        "Triller", "Lemon8", "Chingari", "Zili", "Vigo Video",
    )

    /**
     * Short videos and live streaming (TikTok, Likee, Bigo…): blocked on every phone, no choice, and never allowed even
     * for an hour (the owner's rule: "الريلزات محظورة إجباري").
     */
    val SHORT_VIDEO_PKGS = listOf(
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go", "com.ss.android.ugc.tiktok.lite",
        "sg.bigo.live", "sg.bigo.live.lite", "video.like", "video.like.lite", "com.sgiggle.production",
        "com.asiainno.uplive", "com.cmcm.live", "com.mico", "com.yy.hiyo",
    )

    /** Social apps (Facebook, Instagram, Snapchat, Threads): every phone, no choice, never allowed (the owner's rule). */
    val SOCIAL_PKGS = listOf(
        // Telegram apps other than the official one (they show what Telegram hides, and skip Nova's Telegram guard)
        "org.thunderdog.challegram", "org.telegram.plus", "nekox.messenger", "tw.nekomimi.nekogram", "com.exteragram.messenger",
        "org.forkgram.messenger", "app.nicegram", "uz.unnarsx.cherrygram", "org.telegram.mdgram", "ir.ilmili.telegraph",
        "com.iMe.android", "org.telegram.bgram", "com.radolyn.ayugram", "com.xplus.messenger", "org.telegram.messenger.alpha",
        "com.facebook.katana", "com.facebook.lite",
        "com.snapchat.android", "com.instagram.android", "com.instagram.lite", "com.instagram.barcelona",
    )

    /** The rest of the owner's list (music): on every phone too, so friends get an exact copy of his blocks. */
    val DEFAULT_BLOCKED = listOf("com.anghami", "com.spotify.music", "com.spotify.lite")

    /** Taken off the block list at the owner's request (Amazon Shopping: 11 Dec 2026; Chess.com and Lichess: 22 Dec 2026). */
    val UNBLOCKED = setOf("com.amazon.mShop.android.shopping", "com.chess", "org.lichess.mobileapp")

    /** Is this block (a package, or only a name when the package isn't known) for an app in [UNBLOCKED]? */
    fun isUnblocked(pkg: String?, name: String): Boolean =
        if (pkg != null) UNBLOCKED.any { it.equals(pkg, true) }
        else UNBLOCKED.any { u -> u.equals(name, true) || KNOWN[u].orEmpty().any { it.equals(name.trim(), true) } }

    val SITE_OF = mapOf(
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
    val NO_GUESS = setOf(
        "google", "android", "microsoft", "samsung", "sec", "hihonor", "huawei", "honor", "xiaomi", "miui", "oppo", "coloros",
        "heytap", "vivo", "oneplus", "motorola", "sony", "lge", "mediatek", "qualcomm", "whatsapp", "myassistant", "apple",
        "transsion", "realme", "nothing", "asus", "lenovo", "zte", "tcl", "nokia", "hmd", "facebook",
    )

    val TLDS = setOf("com", "org", "net", "io", "app", "tv", "co", "me", "video", "live", "gg", "ai", "fm")

    /** Store names of other browsers, so their install button gets covered in the store. */
    val BROWSER_NAMES = listOf(
        "Firefox", "Firefox Focus", "Firefox Nightly", "Firefox Beta", "Opera", "Opera Mini", "Opera GX", "Opera Touch",
        "Brave", "DuckDuckGo", "Samsung Internet", "UC Browser", "UC Mini", "Vivaldi", "Tor Browser", "Yandex", "Yandex Browser",
        "Kiwi Browser", "Mi Browser", "Puffin", "Dolphin", "Via Browser", "Ecosia", "Aloha", "Phoenix Browser", "Mint Browser",
        "Chrome Beta", "Chrome Dev", "Chrome Canary", "Edge Beta", "Edge Dev", "Mull", "Cromite", "Bromite",
        "Hermit", "Lemur Browser", "Quetta", "Maxthon", "Avast Secure Browser", "AVG Secure Browser", "Aloha Browser",
        "Google Chrome", "Chrome",
    )

    /** Browsers that may not show up as "can open any link" (hidden, or the phone's own). */
    val KNOWN_BROWSERS = setOf(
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
}
