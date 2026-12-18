package com.myassistant.app.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference

/**
 * The assistant's eyes and hands: reads what's on screen and taps/types/scrolls in any app.
 * Enabled by the user in Settings → Accessibility.
 */
class ScreenService : AccessibilityService() {

    /** Elements from the last screen read, so the AI can refer to them by number. */
    private var lastElements: List<AccessibilityNodeInfo> = emptyList()

    private var installWatcher: android.content.BroadcastReceiver? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = WeakReference(this)
        detailed(false)
        runCatching { com.myassistant.app.admin.DeviceOwner.watchInstalls(applicationContext) } // app-wide, once
        runCatching { com.myassistant.app.admin.DeviceOwner.enforce(applicationContext) }
    }

    override fun onDestroy() {
        if (instance?.get() === this) instance = null
        installWatcher?.let { runCatching { unregisterReceiver(it) } }
        super.onDestroy()
    }

    private var lastGuardAt = 0L

    /** Blocked apps: leave their store/installer page; confirm uninstalls we asked for; protect ourselves. */
    private var lastFocusAt = 0L

    /** Focus mode: leave apps that are blocked right now (backup for when we're not device owner). */
    private fun focusGuard(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui") return
        val now = SystemClock.uptimeMillis()
        if (now - lastFocusAt < 1500) return
        val blocked = com.myassistant.app.focus.Focus.blockedCached(this)
        val why = blocked[pkg] ?: return
        lastFocusAt = now
        // A limit may have just been reached: make it stick (suspend) when we can.
        if (com.myassistant.app.admin.DeviceOwner.isOwner(this)) com.myassistant.app.core.Background.run(applicationContext, "التركيز ما اتطبقش") { com.myassistant.app.focus.Focus.apply(applicationContext) }
        performGlobalAction(GLOBAL_ACTION_HOME)
        toast("$why")
        com.myassistant.app.core.Background.run(applicationContext, "اقتراح القراءة") { com.myassistant.app.reading.Reading.offerInstead(applicationContext) }
    }

    private var lastBlockAt = 0L
    private var blockedPkgsAt = 0L
    private var blockedPkgs: Set<String> = emptySet()

    /** A whole second space where the blocks don't reach (app clones/dual apps are fine: the user needs them). */
    private val cloneTerms = listOf(
        "المساحة الثانية", "المساحه الثانيه", "second space", "private space", "المساحة الخاصة", "secure folder", "المجلد الآمن",
        // Honor / Huawei: a whole second phone inside the phone
        "parallel space", "المساحة الموازية", "المساحه الموازيه", "privatespace", "المساحة الخاصة",
        // App copies too now (the user dropped App Twin on 2026-12-07: a copy would sit outside Nova's protection)
        "app twin", "توأم التطبيق", "توأم التطبيقات", "dual apps", "dual app", "clone apps", "app clone", "نسخ التطبيقات", "التطبيقات المزدوجة", "استنساخ التطبيقات",
        "dual messenger", "الماسنجر المزدوج", "ماسنجر مزدوج",
    )

    /**
     * A blocked app on screen from anywhere (e.g. a clone in a second profile, which hiding doesn't reach) → home;
     * a settings page of a clone feature → back.
     */
    private fun cloneGuard(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui") return
        val now = SystemClock.uptimeMillis()
        if (now - lastBlockAt < 1200) return
        if (now - blockedPkgsAt > 5_000) {
            blockedPkgs = com.myassistant.app.admin.DeviceOwner.activeBlocked(this).mapNotNull { it.pkg }.toSet()
            blockedPkgsAt = now
        }
        if (pkg in blockedPkgs) {
            lastBlockAt = now
            performGlobalAction(GLOBAL_ACTION_HOME)
            toast("البرنامج ده ممنوع")
            return
        }
        val settingsLike = "settings" in pkg || "security" in pkg || pkg.startsWith("com.miui") || "knox" in pkg ||
            "parallel" in pkg || "privatespace" in pkg || pkg.startsWith("com.hihonor.security") ||
            "securefolder" in pkg || "dualapp" in pkg || "clone" in pkg || "twin" in pkg
        if (!settingsLike) return
        val root = rootInActiveWindow ?: return
        // Only the top of the page (its title), so a settings list that merely mentions the feature isn't blocked.
        val top = ArrayList<String>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 25 || top.size >= 5) return
            (n.text ?: n.contentDescription)?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { top += it.lowercase() }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        if (top.any { t -> cloneTerms.any { t.contains(it) } }) {
            lastBlockAt = now
            performGlobalAction(GLOBAL_ACTION_BACK)
            toast("المساحة التانية ممنوعة")
        }
    }

    private var edgeSince = 0L
    private var lastEdgeGuardAt = 0L

    /**
     * When the user's permanent protection is on: inside Edge, the Nova extension can't be removed or turned off, the
     * browser's own DNS can't be changed, and Edge doesn't work while the extension is missing (except the screens
     * needed to install it again).
     */
    private fun edgeGuard(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (!pkg.startsWith("com.microsoft.emmx")) { if (pkg != "com.android.systemui") edgeSince = 0; return }
        if (!com.myassistant.app.admin.ProtectionLock.isOn(this)) return
        val now = SystemClock.uptimeMillis()
        if (edgeSince == 0L) edgeSince = now
        if (now - lastEdgeGuardAt < 900) return
        lastEdgeGuardAt = now
        val root = rootInActiveWindow ?: return
        val labels = ArrayList<String>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 30 || labels.size >= 120) return
            (n.text ?: n.contentDescription)?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { labels += it.lowercase() }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        fun has(vararg words: String) = labels.any { l -> words.any { l.contains(it) } }
        // 1) The Nova extension's page with a remove / turn-off control.
        if (has("nova for edge") && has("remove", "إزالة", "uninstall", "إلغاء التثبيت", "turn off", "disable", "تعطيل", "إيقاف")) {
            lastBlockAt = now
            performGlobalAction(GLOBAL_ACTION_BACK)
            toast("إضافة نوفا محمية")
            return
        }
        // 2) The browser's own DNS setting (it would get around the family filter).
        if (has("secure dns", "dns آمن", "dns الآمن", "نظام أسماء النطاقات الآمن")) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            toast("الإعداد ده مقفول")
            return
        }
        // 3) Edge without the extension: only the screens to install it again.
        val installing = has("extension install", "developer options", "خيارات المطور", "خيارات المطوّر", "extensions", "الإضافات", ".crx")
        val missing = com.myassistant.app.control.BrowserBridge.hasProfiles() && !com.myassistant.app.control.BrowserBridge.anyOnline()
        if (missing && !installing && now - edgeSince > 90_000) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            toast("Edge مقفول لحد ما إضافة نوفا ترجع وتتربط")
            edgeSince = 0
        }
    }

    private var lastPrivateGuardAt = 0L

    /**
     * Edge Canary: no InPrivate tabs and no new profiles / guest (backs the browser policy up, in case Edge ignores it).
     * Taps on those menu items are undone right away; an InPrivate page that still opens gets closed.
     */
    private fun privateGuard(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (!pkg.startsWith("com.microsoft.emmx")) return
        val now = SystemClock.uptimeMillis()
        fun block(msg: String) {
            if (now - lastPrivateGuardAt < 700) return
            lastPrivateGuardAt = now
            performGlobalAction(GLOBAL_ACTION_BACK)
            toast(msg)
        }
        val ADD_PROFILE = Regex("(add (a )?profile|new profile|create (a )?(new )?profile|add (an )?account|guest|إضافة ملف|ملف تعريف جديد|إنشاء ملف|اضافة ملف|إضافة حساب|اضافة حساب|ضيف|زائر)", RegexOption.IGNORE_CASE)
        val NEW_PRIVATE = Regex("(new inprivate|inprivate tab|علامة تبويب inprivate|تبويب inprivate|inprivate جديد)", RegexOption.IGNORE_CASE)
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val label = (event.text.joinToString(" ") + " " + (event.contentDescription ?: "")).trim()
            if (label.isEmpty()) return
            when {
                NEW_PRIVATE.containsMatchIn(label) -> block("التصفح الخفي (InPrivate) مقفول")
                ADD_PROFILE.containsMatchIn(label) -> block("إضافة بروفايل أو ضيف مقفولة")
            }
            return
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        if (now - lastPrivateGuardAt < 1200) return
        val root = rootInActiveWindow ?: return
        val texts = ArrayList<String>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 25 || texts.size >= 80) return
            (n.text ?: n.contentDescription)?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { texts += it }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        // The InPrivate start page says so in a sentence ("You're browsing InPrivate" …); a short "InPrivate" toggle isn't it.
        val privatePage = texts.any { t -> t.contains("InPrivate", true) &&
            Regex("(you'?re|you are) (now )?browsing inprivate|تتصفح|تستعرض", RegexOption.IGNORE_CASE).containsMatchIn(t) }
        if (privatePage) block("التصفح الخفي (InPrivate) مقفول")
    }

    private var lastInAppAt = 0L
    private val IN_APP_BROWSERS = listOf(
        "org.telegram", "org.thunderdog.challegram", "com.google.android.googlequicksearchbox", "com.google.android.apps.bard",
        "com.openai.chatgpt", "com.anthropic.claude", "com.microsoft.copilot", "ai.perplexity", "com.deepseek", "ai.x.grok",
        "com.twitter.android", "com.reddit.frontpage", "com.linkedin.android", "com.snapchat", "com.discord", "com.facebook",
        "com.instagram", "com.zhiliaoapp", "com.ss.android", "com.google.android.gm", "com.whatsapp", "com.whatsapp.w4b",
    )

    /**
     * Web pages opened inside other apps (Telegram's in-app browser and mini apps, the Google app's pages, any app's
     * built-in browser) skip Edge Canary and its protection: close them and open the same link in Edge Canary.
     */
    private fun inAppBrowserGuard(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        if (pkg == packageName || pkg.startsWith("com.microsoft.emmx") || pkg == "com.android.systemui" || pkg.startsWith("com.android.settings") ||
            pkg.contains("launcher") || pkg.contains("inputmethod")) return
        // Only apps known to open web pages inside themselves (reading every app's screen cost frames everywhere).
        if (!IN_APP_BROWSERS.any { pkg.startsWith(it) } && !pkg.contains("browser")) return
        val now = SystemClock.uptimeMillis()
        if (now - lastInAppAt < 1500) return
        val root = rootInActiveWindow ?: return
        var web: AccessibilityNodeInfo? = null
        val texts = ArrayList<String>()
        // The address must be in the app's own bar, not inside the page (an email or a document full of links isn't a browser).
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 30) return
            if (n.className?.toString() == "android.webkit.WebView") { if (web == null) web = n; return }
            if (texts.size < 60) (n.text ?: n.contentDescription)?.toString()?.trim()?.takeIf { it.isNotEmpty() && it.length < 300 }?.let { texts += it }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        val w = web ?: return
        // A real page, not a small web bit inside an app's own screen: it fills most of the screen.
        val r = android.graphics.Rect().also { w.getBoundsInScreen(it) }
        val screen = resources.displayMetrics
        if (r.width() < screen.widthPixels * 0.8 || r.height() < screen.heightPixels * 0.45) return
        val url = texts.firstNotNullOfOrNull { Regex("https?://[^\\s]+").find(it)?.value }
            ?: texts.firstNotNullOfOrNull { t -> Regex("^(?:www\\.)?(?:[a-z0-9-]+\\.)+[a-z]{2,}(?:/\\S*)?$", RegexOption.IGNORE_CASE).find(t.trim())?.value?.let { "https://$it" } }
        val isTelegram = pkg.startsWith("org.telegram") || pkg.contains("challegram")
        // Elsewhere (AI apps included: ChatGPT, Claude, Gemini, Copilot, Perplexity, DeepSeek, Grok …), only when it looks
        // like a browser (it shows the page's address); Telegram: any page or mini app.
        if (!isTelegram && url == null) return
        lastInAppAt = now
        performGlobalAction(GLOBAL_ACTION_BACK)
        if (url != null) {
            val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).setPackage("com.microsoft.emmx.canary").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { startActivity(i) }.isSuccess) { toast("اللينك اتفتح في Edge Canary"); return }
        }
        toast("صفحات الويب بتتفتح في Edge Canary بس")
    }

    private var lastCustomTabAt = 0L
    /** The Edge Canary screen in front now (its activity class), so a custom tab isn't confused with the browser itself. */
    private var edgeActivity: String? = null
    /** When Nova itself last sent a link to Edge Canary: the page that opens then is never closed again. */
    private var edgeLaunchedAt = 0L

    private fun isCustomTabScreen(descs: List<String>): Boolean {
        val cls = edgeActivity?.lowercase()
        if (cls != null && "customtab" in cls) return true
        if (cls != null && ("chrometabbedactivity" in cls || ".ruby." in cls || cls.endsWith(".main"))) return false
        // Unknown screen: a "close tab" button and no tab switcher (Chromium ids: a custom tab's bar has "close_button").
        val closeBtn = descs.any { it.endsWith(":id/close_button") || it == "close tab" || it.contains("إغلاق علامة التبويب") }
        val fullBrowser = descs.any { it.contains("tab_switcher") || it.contains("switch or close tabs") || it.contains("علامات التبويب المفتوحة") }
        return closeBtn && !fullBrowser
    }

    private fun isOpenInBrowser(label: String): Boolean {
        val l = label.lowercase().trim()
        return (l.startsWith("open in") && ("edge" in l || "browser" in l)) || ((l.contains("فتح في") || l.contains("افتح في") || l.contains("الفتح في")) && (l.contains("edge") || l.contains("المتصفح")))
    }

    private fun findOpenInBrowser(): AccessibilityNodeInfo? {
        val roots = runCatching { windows.mapNotNull { it.root } }.getOrDefault(emptyList()).ifEmpty { listOfNotNull(rootInActiveWindow) }
        var hit: AccessibilityNodeInfo? = null
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || hit != null || depth > 25) return
            if (n.className?.toString() == "android.webkit.WebView") return
            val label = (n.text ?: n.contentDescription)?.toString().orEmpty()
            if (n.packageName?.toString() == "com.microsoft.emmx.canary" && isOpenInBrowser(label)) {
                var c: AccessibilityNodeInfo? = n
                while (c != null && !c.isClickable) c = c.parent
                hit = c ?: n
                return
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        roots.forEach { walk(it, 0) }
        return hit
    }

    /**
     * Links from apps (ChatGPT, Claude, Gemini and the rest) often open as a "custom tab": a small Edge page inside
     * that app, without Nova's extension. Move it to Edge Canary itself with Edge's own "Open in Edge" (the exact page,
     * and the custom tab closes by itself). Only if that's not there: close it and open the address in Edge Canary.
     * (7.7.15: before, the back press could land on the Edge page just opened, and that page could then be taken for a
     * custom tab and closed too, so the link "opened in Edge" but nothing showed.)
     */
    private fun customTabGuard(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg != "com.microsoft.emmx.canary") return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.className?.toString()?.takeIf { !it.startsWith("android.") && !it.startsWith("androidx.") }?.let { edgeActivity = it }
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        val now = SystemClock.uptimeMillis()
        if (now - lastCustomTabAt < 2500) return
        if (now - edgeLaunchedAt < 8000) return
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != "com.microsoft.emmx.canary") return
        val texts = ArrayList<String>()
        val descs = ArrayList<String>()
        var menu: AccessibilityNodeInfo? = null
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 25) return
            if (n.className?.toString() == "android.webkit.WebView") return
            n.text?.toString()?.trim()?.takeIf { it.isNotEmpty() && it.length < 300 }?.let { texts += it }
            val d = n.contentDescription?.toString()?.trim()?.lowercase()
            d?.takeIf { it.isNotEmpty() }?.let { descs += it }
            val id = n.viewIdResourceName?.lowercase()
            id?.let { descs += it }
            if (menu == null && n.isClickable && (id?.endsWith(":id/menu_button") == true || d == "more options" || d == "خيارات إضافية" || d == "المزيد من الخيارات")) menu = n
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        if (!isCustomTabScreen(descs)) return
        val url = texts.firstNotNullOfOrNull { Regex("https?://[^\\s]+").find(it)?.value }
            ?: texts.firstNotNullOfOrNull { t -> Regex("^(?:www\\.)?(?:[a-z0-9-]+\\.)+[a-z]{2,}(?:/\\S*)?$", RegexOption.IGNORE_CASE).find(t.trim())?.value?.let { "https://$it" } }
        lastCustomTabAt = now

        fun stillCustomTab(): Boolean {
            val r = rootInActiveWindow ?: return false
            if (r.packageName?.toString() != "com.microsoft.emmx.canary") return false
            val cls = edgeActivity?.lowercase()
            return cls == null || "customtab" in cls
        }
        // Last way: close the custom tab, then (once it's gone) open the address in Edge Canary.
        fun closeAndOpen() {
            performGlobalAction(GLOBAL_ACTION_BACK)
            if (url == null) { toast("صفحات الويب بتتفتح في Edge Canary بس"); return }
            handler.postDelayed({
                edgeLaunchedAt = SystemClock.uptimeMillis()
                val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).setPackage("com.microsoft.emmx.canary")
                    .addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { startActivity(i) }.isSuccess) toast("اللينك اتفتح في Edge Canary")
                else toast("صفحات الويب بتتفتح في Edge Canary بس")
            }, 700)
        }
        fun checkLater() = handler.postDelayed({
            runCatching { if (stillCustomTab()) closeAndOpen() else toast("اللينك اتفتح في Edge Canary") }
        }, 1500)

        // 1) An "Open in Edge" button right on the bar.
        findOpenInBrowser()?.let { b ->
            edgeLaunchedAt = now
            if (b.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { checkLater(); return }
        }
        // 2) The ⋮ menu, then its "Open in Edge".
        val m = menu
        if (m != null && m.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            edgeLaunchedAt = now
            handler.postDelayed({
                runCatching {
                    val item = findOpenInBrowser()
                    if (item != null && item.performAction(AccessibilityNodeInfo.ACTION_CLICK)) checkLater()
                    else { performGlobalAction(GLOBAL_ACTION_BACK); handler.postDelayed({ runCatching { closeAndOpen() } }, 300) }
                }
            }, 500)
            return
        }
        // 3) Neither found.
        closeAndOpen()
    }

    /** Typing a porn search (an address bar, a search box, a browser or search app) → strict mode for half an hour. */
    private fun searchWatch(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        val typed = event.text.joinToString(" ").take(200)
        if (typed.length < 2 || !com.myassistant.app.focus.AdultTrigger.matches(typed)) return
        val src = event.source
        val id = src?.viewIdResourceName.orEmpty().lowercase()
        val hint = (if (android.os.Build.VERSION.SDK_INT >= 26) src?.hintText?.toString() else null).orEmpty().lowercase()
        val searchApp = pkg.startsWith("com.microsoft.emmx") || pkg == "com.google.android.googlequicksearchbox" || pkg.contains("youtube") ||
            pkg.contains("browser") || pkg.contains("chrome")
        val searchBox = Regex("search|url|query|omnibox|location_bar|بحث|ابحث|دور|عنوان").containsMatchIn("$id $hint")
        if (searchApp || searchBox) com.myassistant.app.focus.AdultTrigger.fire(applicationContext, "typed:$pkg")
    }

    private var lastSelfGuardAt = 0L

    /**
     * Nova's own switches in the phone's Settings: its accessibility service (turning it off stops every guard), and
     * "force stop" on its app page. Those pages close right away.
     */
    private fun selfGuard(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (!pkg.contains("settings") && !pkg.contains("accessibility") && !pkg.contains("permissioncontroller")) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        val now = SystemClock.uptimeMillis()
        if (now - lastSelfGuardAt < 900) return
        val root = rootInActiveWindow ?: return
        val labels = ArrayList<String>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 25 || labels.size >= 150) return
            (n.text ?: n.contentDescription)?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { labels += it.lowercase() }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        val mentionsNova = labels.any { it == "nova" || it.startsWith("nova ") || it.contains("\"nova\"") || it.contains("استخدام nova") || it.contains("use nova") }
        if (!mentionsNova) return
        fun has(vararg w: String) = labels.any { l -> w.any { l.contains(it) } }
        val accessibility = has("accessibility", "إمكانية الوصول", "سهولة الوصول", "سهولة الاستخدام", "use nova", "استخدام nova", "اختصار", "shortcut")
        val appPage = has("force stop", "إيقاف إجباري", "فرض الإيقاف", "فرض التوقف", "إيقاف قسري")
        if (accessibility || appPage) {
            lastSelfGuardAt = now
            performGlobalAction(GLOBAL_ACTION_BACK)
            toast("إعدادات نوفا دي مقفولة")
        }
    }

    private fun guard(event: AccessibilityEvent) {
        // Learning the Edge path from the user's own taps.
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && EdgeUpdater.learning &&
            event.packageName?.toString() == "com.microsoft.emmx.canary") runCatching {
            val src = event.source
            val label = (src?.let { label(it) }?.ifBlank { null } ?: event.text.joinToString(" ").ifBlank { event.contentDescription?.toString().orEmpty() }).trim()
            EdgeUpdater.onEdgeTap(applicationContext, src?.viewIdResourceName, label)
        }
        runCatching { selfGuard(event) }
        runCatching { privateGuard(event) }
        runCatching { customTabGuard(event) }
        runCatching { inAppBrowserGuard(event) }
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.packageName?.toString()?.let { p -> runCatching { com.myassistant.app.focus.StrictMode.guard(applicationContext, p) } }
            event.packageName?.toString()?.let { p -> runCatching { EdgeUpdater.maybeAuto(applicationContext, p) } }
        }
        if (event.packageName?.toString() in TelegramGuard.PKGS) runCatching { TelegramGuard.check(this, rootInActiveWindow) }
        if (event.packageName?.toString() in WhatsAppChannelGuard.PKGS) runCatching { WhatsAppChannelGuard.check(this, rootInActiveWindow) }
        runCatching { focusGuard(event) }
        runCatching { cloneGuard(event) }
        runCatching { edgeGuard(event) }
        val pkg = event.packageName?.toString() ?: return
        val isStore = pkg in com.myassistant.app.admin.DeviceOwner.STORE_PKGS || "packageinstaller" in pkg || "permissioncontroller" in pkg
        if (!isStore) {
            if (pkg != "com.android.systemui" && pkg != packageName) clearCovers()
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastGuardAt < 300) {
            // Run once more after things settle, so covers follow scrolling.
            if (!recheckPosted) {
                recheckPosted = true
                handler.postDelayed({
                    recheckPosted = false
                    runCatching {
                        val r = rootInActiveWindow
                        val p = r?.packageName?.toString()
                        if (r != null && p != null && p in com.myassistant.app.admin.DeviceOwner.STORE_PKGS) {
                            lastGuardAt = SystemClock.uptimeMillis()
                            storeGuard(r, com.myassistant.app.admin.DeviceOwner.storeBlocked(this))
                        }
                    }
                }, 350)
            }
            return
        }
        lastGuardAt = now
        val root = rootInActiveWindow ?: return
        val texts = ArrayList<String>()
        // One label per node (text, else description) so a button isn't counted twice.
        val labels = ArrayList<String>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 30 || texts.size > 600) return
            val t = n.text?.toString()
            val d = n.contentDescription?.toString()
            t?.let { texts += it }
            d?.let { texts += it }
            (t ?: d)?.trim()?.takeIf { it.isNotEmpty() }?.let { labels += it }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        val all = texts.joinToString("\n")

        // 1) An uninstall we started (blocked app): press the confirm button.
        val pending = com.myassistant.app.admin.DeviceOwner.pendingUninstall
        if (pending != null && ("packageinstaller" in pkg || "permissioncontroller" in pkg)) {
            val ok = listOf("OK", "موافق", "حسنًا", "حسناً", "إلغاء التثبيت", "Uninstall", "حذف", "إزالة")
            for (w in ok) {
                val btn = root.findAccessibilityNodeInfosByText(w).firstOrNull { it.isClickable && it.className?.contains("Button") == true }
                if (btn != null) {
                    btn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    com.myassistant.app.admin.DeviceOwner.pendingUninstall = null
                    return
                }
            }
            return
        }

        // 2) Someone trying to uninstall the assistant.
        if (("packageinstaller" in pkg || "permissioncontroller" in pkg) &&
            (all.contains("Nova") || all.contains("مساعدي")) && Regex("إلغاء التثبيت|uninstall|حذف التطبيق|إزالة التطبيق|إلغاء تثبيت", RegexOption.IGNORE_CASE).containsMatchIn(all)
        ) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            toast("Nova محمي")
            return
        }

        val blockedApps = com.myassistant.app.admin.DeviceOwner.storeBlocked(this)
        if (blockedApps.isEmpty()) { clearCovers(); return }

        // 3) The system installer (APK files): just leave it.
        if ("packageinstaller" in pkg) {
            val trimmed = texts.map { it.trim() }
            val hit = blockedApps.firstOrNull { b -> b.name.length >= 3 && trimmed.any { it.equals(b.name, true) } } ?: return
            performGlobalAction(GLOBAL_ACTION_BACK)
            toast("${hit.name} ممنوع على الموبايل ده")
            com.myassistant.app.core.Background.run(applicationContext, "اقتراح القراءة") { com.myassistant.app.reading.Reading.offerInstead(applicationContext) }
            return
        }

        // 4) Stores: cover only the install button that belongs to a blocked app, and cancel a download if one started.
        storeGuard(root, blockedApps)
    }

    private val handler by lazy { android.os.Handler(mainLooper) }
    @Volatile private var recheckPosted = false
    private val covers = ArrayList<android.view.View>()

    private val installWords = listOf("تثبيت", "Install", "تنزيل", "Get", "تحديث", "Update")
    private val cancelWords = listOf("إلغاء", "Cancel")

    private fun nodeLabel(n: AccessibilityNodeInfo) = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()

    /** Nodes on screen whose own label is exactly one of [words]. */
    private fun exact(root: AccessibilityNodeInfo, words: List<String>): List<AccessibilityNodeInfo> =
        words.flatMap { w -> root.findAccessibilityNodeInfosByText(w).filter { nodeLabel(it).equals(w, true) } }
            .distinctBy { val r = Rect(); it.getBoundsInScreen(r); r.toShortString() }

    private fun isTitle(label: String, name: String) =
        label.equals(name, true) || listOf(":", " -", " –", " |", " (").any { label.startsWith(name + it, true) } ||
            (com.myassistant.app.admin.DeviceOwner.isPrefixName(name) && label.startsWith("$name ", true) &&
                (label.contains("brows", true) || label.contains("متصفح") || label.contains("web", true)))

    /**
     * The card/page a button belongs to: climb up from the button until a parent also shows the blocked app's name.
     * If on the way the parent already holds more than 2 install buttons, the button belongs to some other app.
     */
    private fun ownerCard(btn: AccessibilityNodeInfo, names: List<String>): AccessibilityNodeInfo? {
        var n: AccessibilityNodeInfo? = btn.parent
        while (n != null) {
            val node: AccessibilityNodeInfo = n
            if (exact(node, installWords).size > 2) return null
            val hasName = names.any { name -> node.findAccessibilityNodeInfosByText(name).any { isTitle(nodeLabel(it), name) } }
            if (hasName) return n
            n = n.parent
        }
        return null
    }

    private fun storeGuard(root: AccessibilityNodeInfo, blocked: List<com.myassistant.app.admin.BlockedApp>) {
        val buttons = exact(root, installWords)
        val cancels = exact(root, cancelWords)
        val toCover = ArrayList<Rect>()
        var hitName: String? = null
        for (b in blocked) {
            val names = com.myassistant.app.admin.DeviceOwner.storeNames(b)
            val onScreen = names.filter { name -> root.findAccessibilityNodeInfosByText(name).any { isTitle(nodeLabel(it), name) } }
            if (onScreen.isEmpty()) continue
            for (btn in buttons) {
                ownerCard(btn, onScreen) ?: continue
                val r = Rect(); btn.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0) { toCover += r; hitName = b.name }
            }
            // A download already started: press its Cancel.
            for (c in cancels) {
                if (ownerCard(c, onScreen) != null) {
                    val target = generateSequence(c) { it.parent }.take(3).firstOrNull { it.isClickable }
                    if (target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) toast("${b.name} ممنوع — لغيت التحميل")
                }
            }
        }
        handler.post { showCovers(toCover, hitName) }
        if (toCover.isNotEmpty()) com.myassistant.app.core.Background.run(applicationContext, "اقتراح القراءة") { com.myassistant.app.reading.Reading.offerInstead(applicationContext) }
    }

    private fun clearCovers() = handler.post {
        val wm = getSystemService(android.view.WindowManager::class.java)
        covers.forEach { runCatching { wm.removeView(it) } }
        covers.clear()
    }

    /** Draws a "blocked" label over each button; it swallows taps so the button can't be pressed. */
    private fun showCovers(rects: List<Rect>, name: String?) {
        val wm = getSystemService(android.view.WindowManager::class.java)
        covers.forEach { runCatching { wm.removeView(it) } }
        covers.clear()
        for (r in rects) {
            val v = android.widget.TextView(this).apply {
                text = "ممنوع"
                gravity = android.view.Gravity.CENTER
                setTextColor(android.graphics.Color.WHITE)
                textSize = 14f
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.parseColor("#E5DC2626")); cornerRadius = r.height() / 2f
                }
                setOnClickListener { toast("${name ?: "البرنامج ده"} ممنوع على الموبايل ده") }
            }
            val lp = android.view.WindowManager.LayoutParams(
                r.width(), r.height(), r.left, r.top,
                android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT,
            ).apply { gravity = android.view.Gravity.TOP or android.view.Gravity.LEFT }
            if (runCatching { wm.addView(v, lp) }.isSuccess) covers += v
        }
    }

    private fun toast(t: String) = android.os.Handler(mainLooper).post {
        android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_LONG).show()
    }

    /** Time of the last UI change anywhere on screen (used to know when the screen has settled). */
    @Volatile private var lastEventAt = 0L

    /** When the user last typed anywhere (auto-reply waits for a pause before taking the screen). */
    @Volatile var lastTypedAt = 0L
        private set

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        lastEventAt = SystemClock.uptimeMillis()
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            if (event.packageName?.toString() != packageName) lastTypedAt = SystemClock.uptimeMillis()
            runCatching { searchWatch(event) }
            return
        }
        // "Content changed" comes dozens of times a second while anything scrolls or plays. Reading the screen on each one
        // made the phone stutter (every read asks the app on screen for its views). Now: at most once per 600 ms,
        // after the screen settles; window changes and taps are still handled at once.
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            pendingContent = runCatching { copyOf(event) }.getOrNull()
            if (!contentScheduled) {
                contentScheduled = true
                main.postDelayed(contentRunner, 600)
            }
            return
        }
        if (runCatching { bankGuard(event) }.getOrDefault(false)) return
        runCatching { guard(event) }
        if (event.packageName?.toString()?.startsWith("com.whatsapp") == true && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            runCatching { WhatsAppWatcher.onScreen(applicationContext, rootInActiveWindow) }
        }
    }

    /** Labels of the bank apps on the phone (for a tap on their icon), refreshed now and then. */
    private var bankLabels: Set<String> = emptySet()
    private var bankLabelsAt = 0L

    /**
     * Bank apps refuse to open while this (sideloaded) service is on: on a tap on a bank app's icon, or a bank app's
     * screen, Nova turns the service off until the bank app leaves (see BankPause). True when it did.
     */
    private fun bankGuard(event: AccessibilityEvent): Boolean {
        if (!com.myassistant.app.admin.BankPause.canToggle(this)) return false
        val pkg = event.packageName?.toString() ?: return false
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && com.myassistant.app.admin.BankPause.isBank(pkg)) {
            // Seen only once the bank app is already up: it may have caught the service in time (Mashreq checks as it
            // starts). The pause stays on a bit longer on the home screen, so closing it and opening it again works.
            if (com.myassistant.app.admin.BankPause.pausedSince(this) == 0L) {
                com.myassistant.app.admin.BankPause.pause(applicationContext, pkg)
                toast("لو البنك طلّع رسالة خطأ: اقفله وافتحه تاني على طول")
            }
            return true
        }
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) return false
        val now = SystemClock.uptimeMillis()
        if (now - bankLabelsAt > 10 * 60_000L || bankLabelsAt == 0L) {
            bankLabelsAt = now
            bankLabels = runCatching {
                val pm = packageManager
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .filter { com.myassistant.app.admin.BankPause.isBank(it.activityInfo.packageName) }
                    .map { it.loadLabel(pm).toString().trim().lowercase() }.filter { it.length >= 2 }.toSet()
            }.getOrDefault(emptySet())
        }
        if (bankLabels.isEmpty()) return false
        val label = (event.text.joinToString(" ") + " " + (event.contentDescription ?: "")).trim().lowercase()
        if (label.length < 3 || bankLabels.none { label.contains(it) || (label.length >= 4 && it.contains(label)) }) return false
        com.myassistant.app.admin.BankPause.pause(applicationContext, pkg)
        return true
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var pendingContent: AccessibilityEvent? = null
    @Volatile private var contentScheduled = false
    private val contentRunner = Runnable {
        contentScheduled = false
        val e = pendingContent ?: return@Runnable
        pendingContent = null
        // Still changing (scrolling, a video)? Wait for it to settle a bit more.
        if (SystemClock.uptimeMillis() - lastEventAt < 250) { pendingContent = e; contentScheduled = true; reschedule(); return@Runnable }
        runCatching { guard(e) }
        if (e.packageName?.toString()?.startsWith("com.whatsapp") == true) runCatching { WhatsAppWatcher.onScreen(applicationContext, rootInActiveWindow) }
    }
    private fun reschedule() { main.postDelayed(contentRunner, 400) }

    @Suppress("DEPRECATION")
    private fun copyOf(e: AccessibilityEvent): AccessibilityEvent =
        if (android.os.Build.VERSION.SDK_INT >= 30) AccessibilityEvent(e) else AccessibilityEvent.obtain(e)

    /** Waits until the screen stops changing (much faster than a fixed delay). */
    suspend fun waitIdle(minMs: Long = 120, quietMs: Long = 220, maxMs: Long = 1500) {
        val start = SystemClock.uptimeMillis()
        delay(minMs)
        while (SystemClock.uptimeMillis() - start < maxMs) {
            if (SystemClock.uptimeMillis() - lastEventAt >= quietMs) return
            delay(60)
        }
    }

    /** A stable way to find this element again later: its view id, or its text. */
    fun selectorOf(node: AccessibilityNodeInfo): String? {
        val id = node.viewIdResourceName
        if (!id.isNullOrEmpty()) {
            val same = rootInActiveWindow?.findAccessibilityNodeInfosByViewId(id).orEmpty()
            if (same.size == 1) return "id:$id"
        }
        val label = label(node)
        return if (label.isNotEmpty()) "text:$label" else id?.let { "id:$it" }
    }

    /** Finds an element by "id:..." or "text:..." (fast, native lookup). */
    fun find(selector: String): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        return when {
            selector.startsWith("id:") ->
                root.findAccessibilityNodeInfosByViewId(selector.removePrefix("id:")).firstOrNull { it.isVisibleToUser }
            selector.startsWith("text:") -> {
                val t = selector.removePrefix("text:").trim()
                val hits = root.findAccessibilityNodeInfosByText(t).filter { it.isVisibleToUser }
                hits.firstOrNull { label(it).equals(t, ignoreCase = true) } ?: hits.firstOrNull()
            }
            else -> null
        }
    }

    /** Polls for an element to appear (e.g. right after opening an app). */
    suspend fun waitFor(selector: String, timeoutMs: Long = 3500): AccessibilityNodeInfo? {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            find(selector)?.let { return it }
            delay(120)
        }
        return null
    }
    override fun onInterrupt() = Unit

    // ---------- reading ----------

    // ---- lighter by default: the full view tree (every layout, even the ones that don't matter) only while Nova is
    // actually working on the screen. Asking every app for its whole tree was making phones drop frames. ----
    private var detailedOn = true
    private val backToLight = Runnable { detailed(false) }

    fun detailed(on: Boolean) {
        if (on) { main.removeCallbacks(backToLight); main.postDelayed(backToLight, 45_000) }
        if (detailedOn == on) return
        detailedOn = on
        runCatching {
            val info = serviceInfo ?: return
            val f = android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            info.flags = if (on) info.flags or f else info.flags and f.inv()
            serviceInfo = info
        }
    }

    fun readScreen(maxElements: Int = 90): String {
        detailed(true)
        val roots = buildList {
            rootInActiveWindow?.let { add(it) }
            if (isEmpty()) windows.mapNotNullTo(this) { it.root }
        }
        if (roots.isEmpty()) return "Screen not available (the phone may be locked)."
        val elements = mutableListOf<AccessibilityNodeInfo>()
        val lines = mutableListOf<String>()
        val pkg = roots.first().packageName?.toString().orEmpty()
        for (root in roots) collect(root, elements, lines, 0, maxElements)
        lastElements = elements
        val app = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        return buildString {
            appendLine("Screen: $app ($pkg). Elements [n]:")
            lines.forEach { appendLine(it) }
            if (elements.size >= maxElements) appendLine("…(more elements not shown; scroll to see more)")
        }
    }

    private fun collect(
        node: AccessibilityNodeInfo,
        out: MutableList<AccessibilityNodeInfo>,
        lines: MutableList<String>,
        depth: Int,
        max: Int,
    ) {
        if (out.size >= max || depth > 40) return
        if (!node.isVisibleToUser) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= 26) node.hintText?.toString()?.trim().orEmpty() else ""
        var label = listOf(text, desc, hint).firstOrNull { it.isNotEmpty() }.orEmpty()
        // Switches/checkboxes often have no text of their own: name them after the row they sit in.
        if (label.isEmpty() && node.isCheckable) label = rowLabel(node)?.let { "$it [switch]" } ?: "[switch]"
        val interesting = label.isNotEmpty() || node.isClickable || node.isEditable || node.isScrollable || node.isCheckable
        if (interesting && (label.isNotEmpty() || node.isEditable || node.isScrollable)) {
            out += node
            val flags = buildList {
                if (node.isClickable || node.isLongClickable || parentClickable(node)) add("tap")
                if (node.isEditable) add("type")
                if (node.isScrollable) add("scroll")
                if (node.isCheckable) add(if (node.isChecked) "on" else "off")
                if (!node.isEnabled) add("disabled")
            }.joinToString(",")
            val id = node.viewIdResourceName?.substringAfter(":id/")?.let { " #$it" }.orEmpty()
            lines += "[${out.size}] \"${label.take(60).replace('\n', ' ')}\"" + (if (flags.isNotEmpty()) " ($flags)" else "") + id
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collect(it, out, lines, depth + 1, max) }
        }
    }

    /** The first text in the row around a node (up to 3 levels up), e.g. the title next to a switch. */
    private fun rowLabel(n: AccessibilityNodeInfo): String? {
        var p = n.parent
        var hops = 0
        while (p != null && hops < 3) {
            firstText(p, n, 0)?.let { return it }
            p = p.parent
            hops++
        }
        return null
    }

    private fun firstText(node: AccessibilityNodeInfo, skip: AccessibilityNodeInfo, depth: Int): String? {
        if (depth > 4 || node == skip) return null
        val t = (node.text ?: node.contentDescription)?.toString()?.trim()
        if (!t.isNullOrEmpty()) return t.take(50)
        for (i in 0 until node.childCount) node.getChild(i)?.let { c -> firstText(c, skip, depth + 1)?.let { return it } }
        return null
    }

    private fun parentClickable(n: AccessibilityNodeInfo): Boolean {
        var p = n.parent
        var hops = 0
        while (p != null && hops < 3) {
            if (p.isClickable) return true
            p = p.parent
            hops++
        }
        return false
    }

    // ---------- acting ----------

    fun element(index: Int): AccessibilityNodeInfo? = lastElements.getOrNull(index - 1)

    /** Finds an element on the current screen whose text/description contains [text]. */
    fun findByText(text: String): AccessibilityNodeInfo? {
        val want = text.trim().lowercase()
        if (want.isEmpty()) return null
        readScreen()
        return lastElements.firstOrNull { label(it).lowercase() == want }
            ?: lastElements.firstOrNull { label(it).lowercase().contains(want) }
    }

    fun label(n: AccessibilityNodeInfo) =
        (n.text?.toString() ?: n.contentDescription?.toString() ?: "").trim()

    suspend fun tap(node: AccessibilityNodeInfo, long: Boolean = false): Boolean {
        val action = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        var n: AccessibilityNodeInfo? = node
        while (n != null) {
            if ((if (long) n.isLongClickable else n.isClickable) && n.performAction(action)) return true
            n = n.parent
        }
        val r = Rect().also { node.getBoundsInScreen(it) }
        return gestureTap(r.exactCenterX(), r.exactCenterY(), if (long) 700 else 60)
    }

    fun type(node: AccessibilityNodeInfo?, text: String, append: Boolean): Boolean {
        val target = node?.takeIf { it.isEditable }
            ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: run { readScreen(); lastElements.firstOrNull { it.isEditable } }
            ?: return false
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val current = if (append) target.text?.toString().orEmpty() else ""
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, current + text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun scroll(forward: Boolean): Boolean {
        readScreen()
        val scrollable = lastElements.firstOrNull { it.isScrollable }
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        if (scrollable != null && scrollable.performAction(action)) return true
        val dm = resources.displayMetrics
        val x = dm.widthPixels / 2f
        val (y1, y2) = if (forward) dm.heightPixels * 0.75f to dm.heightPixels * 0.3f else dm.heightPixels * 0.3f to dm.heightPixels * 0.75f
        return gesture(Path().apply { moveTo(x, y1); lineTo(x, y2) }, 350)
    }

    fun global(action: String): Boolean = when (action) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        "lock_screen" -> Build.VERSION.SDK_INT >= 28 && performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        "screenshot" -> Build.VERSION.SDK_INT >= 28 && performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        else -> false
    }

    private suspend fun gestureTap(x: Float, y: Float, durationMs: Long) =
        gesture(Path().apply { moveTo(x, y) }, durationMs)

    private suspend fun gesture(path: Path, durationMs: Long): Boolean {
        val done = CompletableDeferred<Boolean>()
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, durationMs)).build()
        val ok = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { done.complete(true) }
            override fun onCancelled(gestureDescription: GestureDescription?) { done.complete(false) }
        }, null)
        if (!ok) return false
        return withTimeoutOrNull(3000) { done.await() } ?: false
    }

    companion object {
        @Volatile private var instance: WeakReference<ScreenService>? = null
        val current: ScreenService? get() = instance?.get()
    }
}
