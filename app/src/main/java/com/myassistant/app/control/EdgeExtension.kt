package com.myassistant.app.control

import android.content.ContentValues
import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.launch
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import com.myassistant.app.terminal.Termux
import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The "Nova for Edge" extension ships inside Nova (assets/edge). Nova builds the installable .crx itself in Termux
 * (same key every time, kept in Downloads/edge.pem, so a new version installs over the old one) and then installs it
 * in Edge Canary through the screen — the steps the user used to do by hand.
 */
object EdgeExtension {
    private val FILES = listOf("manifest.json", "background.js", "popup.html", "popup.js", "rules.json", "youtube.js",
        "youtube.css", "blocked.html", "blocked.js", "icon48.png", "icon128.png")

    fun bundledVersion(ctx: Context): String = runCatching {
        JSONObject(ctx.assets.open("edge/manifest.json").bufferedReader().readText()).optString("version")
    }.getOrDefault("")

    /** A newer extension source downloaded with the modules (signed), used instead of the one inside Nova. */
    fun downloadedDir(ctx: Context) = java.io.File(ctx.filesDir, "edge_ext/current")

    private fun downloadedVersion(ctx: Context): String = runCatching {
        JSONObject(java.io.File(downloadedDir(ctx), "manifest.json").readText()).optString("version")
    }.getOrDefault("")

    private fun useDownloaded(ctx: Context): Boolean {
        val d = downloadedVersion(ctx)
        return d.isNotBlank() && com.myassistant.app.modules.ModuleManifest.newer(d, bundledVersion(ctx))
    }

    /** The newest extension Nova has (inside the app, or downloaded later). */
    fun latestVersion(ctx: Context): String = if (useDownloaded(ctx)) downloadedVersion(ctx) else bundledVersion(ctx)

    /** The extension's source as Download/Nova/nova-edge-src-<version>.zip (for Termux). */
    private fun exportSource(ctx: Context, version: String): String {
        val name = "nova-edge-src-$version.zip"
        val bytes = ByteArrayOutputStream().also { bo ->
            ZipOutputStream(bo).use { z ->
                if (useDownloaded(ctx)) downloadedDir(ctx).listFiles().orEmpty().filter { it.isFile }.forEach { f ->
                    z.putNextEntry(ZipEntry("edge/${f.name}"))
                    f.inputStream().use { it.copyTo(z) }
                    z.closeEntry()
                } else FILES.forEach { f ->
                    z.putNextEntry(ZipEntry("edge/$f"))
                    ctx.assets.open("edge/$f").use { it.copyTo(z) }
                    z.closeEntry()
                }
            }
        }.toByteArray()
        if (Build.VERSION.SDK_INT < 29) throw IllegalArgumentException("needs Android 10+")
        val r = ctx.contentResolver
        // Replace an earlier copy of ours with the same name (otherwise Android makes "name (1).zip").
        runCatching {
            r.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?", arrayOf(name, NovaFiles.FOLDER))
        }
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, NovaFiles.FOLDER)
        }) ?: error("couldn't write to Downloads")
        r.openOutputStream(uri)?.use { it.write(bytes) }
        return name
    }

    /** Builds Download/nova-edge.crx in Termux. Null = done, else what went wrong. */
    suspend fun build(ctx: Context): String? {
        val version = latestVersion(ctx).ifBlank { return "the extension isn't inside this Nova build" }
        Termux.problem(ctx)?.let { return it }
        val src = runCatching { exportSource(ctx, version) }.getOrElse { return "couldn't save the source: ${it.message}" }
        val script = """
            set -e
            if [ ! -d ~/storage/downloads ]; then echo "NEEDS_STORAGE"; exit 3; fi
            command -v node >/dev/null 2>&1 || pkg install -y nodejs >/dev/null
            command -v unzip >/dev/null 2>&1 || pkg install -y unzip >/dev/null
            command -v crx3 >/dev/null 2>&1 || npm i -g crx3 >/dev/null 2>&1
            rm -rf ~/nova-edge && mkdir -p ~/nova-edge && cd ~/nova-edge
            unzip -oq "${'$'}HOME/storage/downloads/Nova/$1"
            cp ~/storage/downloads/edge.pem . 2>/dev/null || true
            # Old copies confuse the file picker: only the new one stays.
            rm -f ~/storage/downloads/nova-edge*.crx ~/storage/downloads/Nova/nova-edge*.crx
            find ~/storage/downloads/Nova -maxdepth 1 -name 'nova-edge-src-*.zip' ! -name "$1" -delete 2>/dev/null || true
            crx3 -p edge.pem -o "${'$'}HOME/storage/downloads/$2" edge
            cp edge.pem ~/storage/downloads/edge.pem
            echo "BUILT"
        """.trimIndent()
        val r = Termux.run(ctx, script, listOf(src, crxName(version)), timeoutSec = 420)
        val out = r.out + "\n" + r.err
        return when {
            out.contains("BUILT") -> null
            out.contains("NEEDS_STORAGE") -> "Termux can't see Downloads yet: the user runs `termux-setup-storage` in Termux once and allows it."
            r.error != null -> r.error
            else -> "the build failed: " + r.text(800)
        }
    }

    /** The built file, named by version so it can't be mixed up with an old one. */
    fun crxName(version: String) = "nova-edge-$version.crx"

    /** Newest extension version any Edge profile reported. */
    fun installedVersions(): List<String> = runCatching {
        val a = BrowserBridge.profilesJson()
        (0 until a.length()).map { a.getJSONObject(it) }.mapNotNull { BrowserBridge.pick(it.optString("id"))?.version?.ifBlank { null } }
    }.getOrDefault(emptyList())
}

class EdgeUpdateExtensionTool : Tool {
    override val name = "edge_update_extension"
    override val title = "حدّث إضافة Edge"
    override val description =
        "Updates (or installs) the 'Nova for Edge' extension from start to end BY ITSELF: builds it in Termux, opens Edge Canary's " +
            "'Extension install by crx', picks the file and presses Add. Just call it and tell the user its result in Arabic — " +
            "do NOT open Edge, files or settings yourself. Use when the user asks to update/install the Edge extension."
    override val parameters = Schema.obj()
    override val background = false
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = EdgeUpdater.run(ctx.app)
}

/** The user shows Nova the way to Edge's crx installer once (by hand); Nova saves the taps and uses them every time. */
class EdgeTeachUpdateTool : Tool {
    override val name = "edge_teach_update"
    override val title = "علّم نوفا طريق تحديث Edge"
    override val description = "When the extension update can't find its way in Edge: builds the file, opens Edge and records the user's own taps " +
        "to 'Extension install by crx', then installs. Use when the user wants to show/teach Nova the way."
    override val parameters = Schema.obj()
    override val background = false
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = EdgeUpdater.teach(ctx.app)
}

/** Finishes an install once Edge asked for the .crx: the "open with" chooser, the file picker, and Edge's confirm button. */
class EdgeInstallCrxTool : Tool {
    override val name = "edge_install_crx"
    override val title = "تركيب إضافة Edge"
    override val description =
        "Right after tapping 'Extension install by crx' in Edge Canary: picks the newest built extension file in the file picker " +
            "(handling any 'open with' chooser) and presses Add in Edge. Doesn't open anything itself."
    override val parameters = Schema.obj()
    override val background = false

    private val CHOOSER_APPS = listOf("Files", "الملفات", "Files by Google", "ملفات", "File Manager", "مدير الملفات", "Documents", "المستندات")
    private val JUST_ONCE = listOf("Just once", "مرة واحدة", "مرّة واحدة", "Only once", "Once")
    private val ROOTS = listOf("Show roots", "عرض الجذور", "إظهار الجذور", "Open navigation drawer", "فتح لائحة التنقل", "القائمة")
    private val DOWNLOADS = listOf("Downloads", "Download", "التنزيلات", "تنزيلات", "التنزيل")
    private val CONFIRM = listOf("Add extension", "إضافة الامتداد", "إضافة الملحق", "إضافة الإضافة", "Install", "تثبيت", "Update", "تحديث", "Add", "إضافة", "OK", "حسنًا")

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = pickAndAdd(ctx.app)

    suspend fun pickAndAdd(app: Context): String {
        val s = ScreenService.current ?: return "Error: screen control (accessibility) is off."
        val version = EdgeExtension.latestVersion(app)
        val file = EdgeExtension.crxName(version)
        val deadline = System.currentTimeMillis() + 45_000
        var picked = false
        var triedRoots = 0
        var scrolls = 0
        var log = mutableListOf<String>()
        while (System.currentTimeMillis() < deadline) {
            s.waitIdle()
            val pkg = s.rootInActiveWindow?.packageName?.toString().orEmpty()
            fun has(vararg t: String) = t.firstNotNullOfOrNull { s.findByText(it)?.takeIf { n -> s.label(n).equals(it, true) } }
            when {
                // Edge asks to add / update it: done after this tap.
                picked && pkg.startsWith("com.microsoft.emmx") -> {
                    val b = CONFIRM.firstNotNullOfOrNull { has(it) }
                    if (b != null) { s.tap(b); log += "confirmed"; s.waitIdle(400, 600, 3000); return "Installed $file in Edge (${log.joinToString(" → ")}). Check edge_profiles shows $version in a minute." }
                }
                // "Open with" chooser: the system files app, just once.
                pkg == "android" || "resolver" in pkg || "intentresolver" in pkg -> {
                    CHOOSER_APPS.firstNotNullOfOrNull { s.findByText(it) }?.let { s.tap(it); log += "chooser" }
                    s.waitIdle()
                    JUST_ONCE.firstNotNullOfOrNull { has(it) }?.let { s.tap(it) }
                }
                // The file picker: tap our file; else go to Downloads; else scroll.
                "documentsui" in pkg || "filemanager" in pkg || "files" in pkg -> {
                    val node = has(file)
                    if (node != null) { s.tap(node); picked = true; log += "picked $file"; continue }
                    if (triedRoots < 2) {
                        triedRoots++
                        ROOTS.firstNotNullOfOrNull { s.findByText(it) }?.let { s.tap(it); s.waitIdle() }
                        DOWNLOADS.firstNotNullOfOrNull { has(it) }?.let { s.tap(it); log += "downloads" }
                    } else if (scrolls < 6) { scrolls++; s.scroll(true) }
                    else return "Error: $file isn't in the picker's Downloads (did the build finish?). Steps: ${log.joinToString(" → ")}"
                }
                picked -> {} // waiting for Edge's dialog
            }
            kotlinx.coroutines.delay(500)
        }
        return if (picked) "Picked $file but Edge's Add button didn't show; look at the screen and press Add/إضافة yourself." else
            "Error: the file picker didn't open. In Edge Canary tap Settings → Developer options → 'Extension install by crx', then call this again."
    }
}


/** The whole extension update with no AI in it: build → Edge's crx installer → pick the file → Add. */
object EdgeUpdater {
    @Volatile private var running = false
        private set

    private const val EDGE = "com.microsoft.emmx.canary"
    /** An automatic run that stopped because the user is using the phone (never shown). */
    private const val LEFT_HOME = "left-home"
    private val MENU = listOf("More options", "المزيد من الخيارات", "خيارات إضافية", "المزيد", "Customize and control", "تخصيص Microsoft Edge والتحكم فيه")
    private val SETTINGS = listOf("Settings", "الإعدادات")
    private val DEV = listOf("Developer options", "خيارات المطور", "خيارات المطوّر", "خيارات المطورين")
    private val CRX = listOf("Extension install by crx", "install by crx", "crx")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("edge_updater", Context.MODE_PRIVATE)

    /** A newer version is waiting to be put in Edge (done by itself on the home screen, see [maybeAuto]). */
    fun markPending(ctx: Context, version: String) {
        if (prefs(ctx).getString("pending", "") == version) return
        prefs(ctx).edit { putString("pending", version).putInt("tries", 0) }
        runCatching {
            com.myassistant.app.terminal.Termux.notifyDone(ctx, "تحديث لإضافة Edge ($version)",
                "هحدّثها لوحدي أول ما تكون على الشاشة الرئيسية (دقيقة واحدة). أو من ⚡ ← «حدّث إضافة Edge».")
        }
    }

    private var lastAutoCheck = 0L

    /** From the screen watcher: on the home screen, not in a lock, with an update waiting → do it now. */
    fun maybeAuto(ctx: Context, pkg: String) {
        if (running || !isHome(pkg)) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastAutoCheck < 30_000) return
        lastAutoCheck = now
        val p = prefs(ctx)
        val want = p.getString("pending", "").orEmpty()
        if (want.isBlank() || p.getInt("tries", 0) >= 3) return
        if (EdgeExtension.installedVersions().any { !com.myassistant.app.modules.ModuleManifest.newer(want, it) }) {
            p.edit { remove("pending") }; return
        }
        if (com.myassistant.app.focus.StrictMode.active(ctx)) return
        p.edit { putInt("tries", p.getInt("tries", 0) + 1) }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            android.widget.Toast.makeText(ctx, "بحدّث إضافة Edge لوحدي… سيب الموبايل دقيقة", android.widget.Toast.LENGTH_LONG).show()
            val r = run(ctx, auto = true)
            if (r == LEFT_HOME) { p.edit { putInt("tries", (p.getInt("tries", 0) - 1).coerceAtLeast(0)) }; return@launch }
            if (r.startsWith("✅")) p.edit { remove("pending") }
            runCatching { com.myassistant.app.terminal.Termux.notifyDone(ctx, "إضافة Edge", r) }
        }
    }

    internal fun isHome(pkg: String) = pkg.contains("launcher") || pkg.contains("home")

    /** Only Edge Canary itself: anything else in front (a video, another app) is never tapped or swiped. */
    internal fun isEdge(pkg: String?) = pkg == EDGE

    private fun frontPkg(s: ScreenService) = s.rootInActiveWindow?.packageName?.toString()

    /** Edge can take a moment to open, or not open at all (the phone refused, or the user went elsewhere). */
    private suspend fun waitForEdge(s: ScreenService): Boolean {
        repeat(25) { if (isEdge(frontPkg(s))) return true; kotlinx.coroutines.delay(200) }
        return false
    }

    private suspend fun scrollEdge(s: ScreenService) {
        if (isEdge(frontPkg(s))) { s.scroll(true); s.waitIdle() }
    }

    /**
     * Returns an Arabic line for the user (✅ … when it worked). [auto]: nobody asked for it now, so if the user left
     * the home screen while the file was being built, it stops with [LEFT_HOME] and waits for the next time.
     */
    suspend fun run(ctx: Context, auto: Boolean = false, onStep: (String) -> Unit = { com.myassistant.app.agent.AgentStatus.set(it) }): String {
        if (running) return "التحديث شغال بالفعل، استنى يخلص."
        running = true
        try {
            onStep("بدوّر على آخر نسخة…")
            runCatching { (ctx.applicationContext as? com.myassistant.app.AssistantApp)?.graph?.moduleUpdater?.check() }
            val v = EdgeExtension.latestVersion(ctx).ifBlank { return "مش لاقي ملفات الإضافة جوه نوفا." }
            val have = EdgeExtension.installedVersions()
            if (have.isNotEmpty() && have.all { !com.myassistant.app.modules.ModuleManifest.newer(v, it) }) return "✅ الإضافة أصلًا آخر نسخة ($v)."
            onStep("ببني نسخة $v في Termux…")
            // An automatic run that stopped after building doesn't build the same file again.
            if (!auto || prefs(ctx).getString("built", "") != v) {
                EdgeExtension.build(ctx)?.let { return "مقدرتش أبني الإضافة: $it" }
            }
            prefs(ctx).edit { remove("built") }
            val s = ScreenService.current ?: return "اتبنت (التنزيلات ← ${EdgeExtension.crxName(v)}) بس التحكم في الشاشة مقفول، فركّبها من Edge بإيدك."
            if (auto && !isHome(frontPkg(s).orEmpty())) { prefs(ctx).edit { putString("built", v) }; return LEFT_HOME }
            onStep("بفتح Edge…")
            if (!openCrxInstaller(ctx, s)) return if (!isEdge(frontPkg(s))) "اتبنت (${EdgeExtension.crxName(v)}) بس Edge مش هو المفتوح على الشاشة، فوقفت التركيب." else "اتبنت (${EdgeExtension.crxName(v)}) بس موصلتش لـ «Extension install by crx» في Edge. " +
                "علّمني الطريق مرة: ⚡ ← «🎓 علّم نوفا طريق تحديث Edge»، واعمل الخطوات بإيدك وأنا هحفظها."
            onStep("بختار الملف وبركّب…")
            val r = EdgeInstallCrxTool().pickAndAdd(ctx)
            return if (r.startsWith("Installed")) "✅ الإضافة اتحدّثت لنسخة $v. هتتربط بنوفا لوحدها خلال دقيقة."
            else "وصلت لحد شاشة الملفات بس: ${r.removePrefix("Error: ")}"
        } finally { running = false }
    }

    /** Every node on Edge's screen (to look things up by view id or exact label); nothing when another app is in front. */
    private fun nodes(s: ScreenService): List<android.view.accessibility.AccessibilityNodeInfo> {
        val out = ArrayList<android.view.accessibility.AccessibilityNodeInfo>()
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > 30 || out.size > 400) return
            out += n
            for (i in 0 until n.childCount) walk(n.getChild(i), d + 1)
        }
        s.rootInActiveWindow?.takeIf { isEdge(it.packageName?.toString()) }?.let { walk(it, 0) }
        return out
    }

    /** Exact labels only (a "contains" match picked the profile button for "Menu" = "Account menu"). */
    private suspend fun tapAny(s: ScreenService, words: List<String>, exact: Boolean = true): Boolean {
        val all = nodes(s)
        for (w in words) {
            val n = all.firstOrNull { s.label(it).equals(w, true) }
                ?: if (!exact) all.firstOrNull { s.label(it).contains(w, true) } else null
            if (n != null && s.tap(n)) { s.waitIdle(250, 300, 2500); return true }
        }
        return false
    }

    /** Edge's ⋯ button: by its view id first, then by its exact name — never the profile/account button. */
    private suspend fun tapMenu(s: ScreenService): Boolean {
        val all = nodes(s)
        val byId = all.firstOrNull { (it.viewIdResourceName ?: "").let { id -> id.endsWith(":id/menu_button") || id.endsWith(":id/menu_button_wrapper") } }
        if (byId != null && s.tap(byId)) { s.waitIdle(250, 300, 2500); return true }
        val profile = Regex("(account|profile|حساب|ملف|بروفايل|signed in|مسجل)", RegexOption.IGNORE_CASE)
        val n = all.firstOrNull { val l = s.label(it); MENU.any { m -> l.equals(m, true) } && !profile.containsMatchIn(l) } ?: return false
        if (!s.tap(n)) return false
        s.waitIdle(250, 300, 2500)
        return true
    }

    // ---- learning the way from the user: they do it once by hand, Nova saves their taps ----

    @Volatile var learning = false
        private set
    private val learned = ArrayList<JSONObject>()

    /** Builds the file, opens Edge and watches the user's taps until they tap "Extension install by crx". */
    suspend fun teach(ctx: Context): String {
        if (running) return "التحديث شغال بالفعل، استنى يخلص."
        com.myassistant.app.agent.AgentStatus.set("ببني الإضافة الأول…")
        EdgeExtension.build(ctx)?.let { return "مقدرتش أبني الإضافة: $it" }
        val open = ctx.packageManager.getLaunchIntentForPackage(EDGE)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return "Edge Canary مش موجود."
        synchronized(learned) { learned.clear() }
        learning = true
        ctx.startActivity(open)
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(ctx, "اعمل الخطوات بإيدك: ⋯ ← الإعدادات ← خيارات المطور ← Extension install by crx — وأنا بتفرج وبحفظ", android.widget.Toast.LENGTH_LONG).show()
        }
        return "فتحتلك Edge. اعمل الخطوات بإيدك مرة واحدة (⋯ ← الإعدادات ← خيارات المطور ← Extension install by crx). " +
            "أول ما تدوس «Extension install by crx» هحفظ الطريق وأكمّل أنا اختيار الملف والتركيب. المرات الجاية هعمله لوحدي بنفس خطواتك."
    }

    /** From the screen watcher: a tap in Edge while learning. */
    fun onEdgeTap(ctx: Context, id: String?, label: String) {
        if (!learning) return
        val step = JSONObject().put("id", id.orEmpty()).put("label", label.take(80))
        synchronized(learned) { if (learned.size < 20) learned += step }
        if (label.contains("crx", true)) {
            learning = false
            val path = synchronized(learned) { org.json.JSONArray(learned.toList()) }
            prefs(ctx).edit { putString("path", path.toString()) }
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
                kotlinx.coroutines.delay(1200)
                val r = EdgeInstallCrxTool().pickAndAdd(ctx)
                val msg = if (r.startsWith("Installed")) "✅ اتعلمت الطريق (${path.length()} خطوات) والإضافة اتحدّثت." else "اتعلمت الطريق، بس التركيب: ${r.removePrefix("Error: ")}"
                runCatching { com.myassistant.app.terminal.Termux.notifyDone(ctx, "إضافة Edge", msg) }
            }
        }
    }

    /** Replays the user's own taps (by view id, else exact label). */
    private suspend fun replayLearned(ctx: Context, s: ScreenService): Boolean {
        val path = runCatching { org.json.JSONArray(prefs(ctx).getString("path", "[]")) }.getOrNull() ?: return false
        if (path.length() == 0) return false
        val open = ctx.packageManager.getLaunchIntentForPackage(EDGE)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return false
        ctx.startActivity(open)
        if (!waitForEdge(s)) return false
        kotlinx.coroutines.delay(1800); s.waitIdle(300, 400, 3000)
        for (i in 0 until path.length()) {
            val st = path.getJSONObject(i)
            val id = st.optString("id"); val label = st.optString("label")
            var done = false
            repeat(4) {
                if (done) return@repeat
                val all = nodes(s)
                val n = all.firstOrNull { id.isNotBlank() && it.viewIdResourceName == id && (label.isBlank() || s.label(it).equals(label, true)) }
                    ?: all.firstOrNull { label.isNotBlank() && s.label(it).equals(label, true) }
                    ?: all.firstOrNull { id.isNotBlank() && it.viewIdResourceName == id && all.count { o -> o.viewIdResourceName == id } == 1 }
                if (n != null && s.tap(n)) { s.waitIdle(250, 300, 2500); done = true } else scrollEdge(s)
            }
            if (!done) return false
        }
        return true
    }

    /** Edge Canary → Settings → Developer options → "Extension install by crx" (tapped). */
    private suspend fun openCrxInstaller(ctx: Context, s: ScreenService): Boolean {
        // The way the user showed Nova, if they did.
        val hasPath = prefs(ctx).getString("path", "[]") != "[]"
        if (runCatching { replayLearned(ctx, s) }.getOrDefault(false)) return true
        // It stopped because Edge isn't in front (the user went elsewhere): don't pull them back into Edge.
        if (hasPath && !isEdge(frontPkg(s))) return false
        val open = ctx.packageManager.getLaunchIntentForPackage(EDGE)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return false
        // Straight to Edge's settings when it allows it; else through its menu.
        val direct = runCatching {
            ctx.startActivity(Intent().setClassName(EDGE, "org.chromium.chrome.browser.settings.SettingsActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        }.getOrDefault(false)
        if (!direct) {
            ctx.startActivity(open)
            if (!waitForEdge(s)) return false
            kotlinx.coroutines.delay(1800); s.waitIdle(300, 400, 3000)
            if (!tapMenu(s)) return false
            // If a profile/account screen opened instead, go back and try once more.
            if (!tapAny(s, SETTINGS)) {
                if (!isEdge(frontPkg(s))) return false
                s.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); s.waitIdle()
                if (!tapMenu(s) || !tapAny(s, SETTINGS)) return false
            }
        } else { if (!waitForEdge(s)) return false; kotlinx.coroutines.delay(1200); s.waitIdle(300, 400, 3000) }
        repeat(8) {
            if (tapAny(s, DEV)) {
                repeat(4) { if (tapAny(s, CRX.take(2)) || tapAny(s, listOf("crx"), exact = false)) return true; scrollEdge(s) }
                return false
            }
            if (!isEdge(frontPkg(s))) return false
            scrollEdge(s)
        }
        return false
    }
}
