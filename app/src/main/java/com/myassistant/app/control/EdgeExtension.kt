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

    /** The extension's source as Download/Nova/nova-edge-src-<version>.zip (for Termux). */
    private fun exportSource(ctx: Context, version: String): String {
        val name = "nova-edge-src-$version.zip"
        val bytes = ByteArrayOutputStream().also { bo ->
            ZipOutputStream(bo).use { z ->
                FILES.forEach { f ->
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
        val version = bundledVersion(ctx).ifBlank { return "the extension isn't inside this Nova build" }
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
            crx3 -p edge.pem -o ~/storage/downloads/nova-edge.crx edge
            cp edge.pem ~/storage/downloads/edge.pem
            echo "BUILT"
        """.trimIndent()
        val r = Termux.run(ctx, script, listOf(src), timeoutSec = 420)
        val out = r.out + "\n" + r.err
        return when {
            out.contains("BUILT") -> null
            out.contains("NEEDS_STORAGE") -> "Termux can't see Downloads yet: the user runs `termux-setup-storage` in Termux once and allows it."
            r.error != null -> r.error
            else -> "the build failed: " + r.text(800)
        }
    }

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
        "Build and install the newest 'Nova for Edge' extension (it comes inside Nova). Step 1 (this tool) builds " +
            "Download/nova-edge.crx in Termux by itself. Step 2 YOU install it with the screen tools: open Edge Canary → " +
            "Settings → Developer options (if missing: Settings → About Microsoft Edge, tap the version 5 times) → 'Extension " +
            "install by crx' → Downloads → nova-edge.crx → confirm/Add. Do it in every Edge profile. If it was a fresh key, the " +
            "user may need to type the pairing code in the extension (edge_pair_code). Use when the user asks to install or " +
            "update the Edge extension, or Nova says a new version is ready."
    override val parameters = Schema.obj()
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val v = EdgeExtension.bundledVersion(ctx.app)
        val have = EdgeExtension.installedVersions()
        EdgeExtension.build(ctx.app)?.let { return "Couldn't build the extension: $it" }
        return "Built Download/nova-edge.crx (extension $v; Edge profiles now have: ${have.ifEmpty { listOf("none linked") }.joinToString()}). " +
            "Now install it in Edge Canary with your screen tools as described, then check edge_profiles shows version $v."
    }
}
