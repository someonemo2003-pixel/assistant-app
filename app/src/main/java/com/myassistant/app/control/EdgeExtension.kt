package com.myassistant.app.control

import android.content.ContentValues
import android.content.Context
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
        require(Build.VERSION.SDK_INT >= 29) { "needs Android 10+" }
        val r = ctx.contentResolver
        // Replace an earlier copy of ours with the same name (otherwise Android makes "name (1).zip").
        runCatching {
            r.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?", arrayOf(name, "Download/Nova/"))
        }
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Nova/")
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
        "Build the newest 'Nova for Edge' extension (it comes inside Nova) as Download/nova-edge-<version>.crx in Termux (old copies are " +
            "deleted). Then install it: open Edge Canary → ⋯ → Settings → Developer options (if missing: Settings → About Microsoft Edge, " +
            "tap the version 5 times) → 'Extension install by crx'. The moment you tap that, call edge_install_crx: it handles the " +
            "'open with' chooser, the file picker and Edge's Add button by itself. NEVER open Files / a file manager / the .crx yourself. " +
            "Use when the user asks to install or update the Edge extension, or it asks for its update."
    override val parameters = Schema.obj()
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        runCatching { (ctx.app as? com.myassistant.app.AssistantApp)?.graph?.moduleUpdater?.check() }
        val v = EdgeExtension.latestVersion(ctx.app)
        val have = EdgeExtension.installedVersions()
        EdgeExtension.build(ctx.app)?.let { return "Couldn't build the extension: $it" }
        return "Built Download/${EdgeExtension.crxName(v)} (extension $v; Edge profiles now have: ${have.ifEmpty { listOf("none linked") }.joinToString()}). " +
            "Now in Edge Canary go to Settings → Developer options → 'Extension install by crx', tap it, then call edge_install_crx right away."
    }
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

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val s = ScreenService.current ?: return "Error: screen control (accessibility) is off."
        val version = EdgeExtension.latestVersion(ctx.app)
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
