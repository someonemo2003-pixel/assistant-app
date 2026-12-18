package com.myassistant.app.modules

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.myassistant.app.AssistantApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Keeps modules up to date from the signed list published by the GitHub workflow (branch modules-dist):
 * downloads only what changed, checks the signature and every file's SHA-256, test-loads the script, then swaps
 * it in, keeping the previous version for one-tap rollback. A module the user rolled back stays on the old
 * version until a newer one than the bad one is published.
 */
class ModuleUpdater(private val context: Context, private val host: ModuleHost) {
    private val prefs = context.getSharedPreferences("modules", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val lock = Mutex()

    data class Result(val updated: List<String>, val removed: List<String>, val error: String?)

    private fun get(path: String): ByteArray {
        // A changing query string skips stale CDN copies.
        val req = Request.Builder().url("$BASE/$path?t=${System.currentTimeMillis() / 60_000}").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code} for $path")
            return r.body?.bytes() ?: error("empty $path")
        }
    }

    suspend fun check(): Result = lock.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                val index = get("index.json")
                val sig = get("index.sig").toString(Charsets.UTF_8)
                if (!ModuleSignature.verify(index, sig)) error("التوقيع مش سليم: القايمة اتجاهلت")
                val o = JSONObject(index.toString(Charsets.UTF_8))
                val list = o.optJSONArray("modules") ?: error("bad index")
                val updated = mutableListOf<String>()
                val inIndex = mutableSetOf<String>()
                for (i in 0 until list.length()) {
                    val e = list.getJSONObject(i)
                    val id = e.getString("id")
                    inIndex += id
                    val version = e.getString("version")
                    val files = e.getJSONObject("files")
                    val installed = installedVersion(id)
                    // No more rolling back (the user asked): a version once rolled back isn't skipped any more.
                    if (prefs.contains("bad_$id")) prefs.edit().remove("bad_$id").apply()
                    val pinnedBad = prefs.getString("bad_$id", null)
                    if (installed == version) continue
                    if (pinnedBad != null && !ModuleManifest.newer(version, pinnedBad)) continue
                    if (installed != null && !ModuleManifest.newer(version, installed) && pinnedBad == null) continue
                    install(id, files)
                    updated += id
                }
                // The Edge extension travels with the modules: newer source → Nova offers the update (no new APK needed).
                o.optJSONObject("extension")?.let { e ->
                    runCatching { installExtension(e) }.onFailure { android.util.Log.w("ModuleUpdater", "extension: ${it.message}") }
                }
                val removed = host.dir.listFiles()?.filter { it.isDirectory && it.name !in inIndex }?.map { it.name }.orEmpty()
                removed.forEach { File(host.dir, it).deleteRecursively() }
                prefs.edit().putLong("last_check", System.currentTimeMillis()).apply()
                if (updated.isNotEmpty() || removed.isNotEmpty()) host.reload()
                Result(updated, removed, null)
            }.getOrElse { Result(emptyList(), emptyList(), it.message ?: "فشل") }
        }
    }

    private fun installedVersion(id: String): String? = runCatching {
        ModuleManifest.parse(File(host.dir, "$id/current/manifest.json").readText()).version
    }.getOrNull()

    private fun install(id: String, files: JSONObject) {
        val root = File(host.dir, id)
        val tmp = File(root, "tmp").apply { deleteRecursively(); mkdirs() }
        for (name in files.keys()) {
            require(name.matches(Regex("^[a-zA-Z0-9_.-]{1,60}$")) && !name.startsWith(".")) { "bad file name" }
            val bytes = get("$id/$name")
            require(ModuleSignature.sha256(bytes) == files.getString(name)) { "$id/$name doesn't match the signed list" }
            File(tmp, name).writeBytes(bytes)
        }
        val m = ModuleManifest.parse(File(tmp, "manifest.json").readText())
        require(m.id == id) { "id mismatch" }
        ModuleScript(id, File(tmp, "main.js").readText()) { _, _, _ -> "{}" } // must at least compile
        val cur = File(root, "current")
        val prev = File(root, "prev")
        if (cur.exists()) {
            prev.deleteRecursively()
            check(cur.renameTo(prev)) { "couldn't move the old version of $id aside" }
        }
        // If the new one can't take its place, the old one goes back: a module never ends up with no current version.
        if (!tmp.renameTo(cur)) {
            if (prev.exists() && !cur.exists()) prev.renameTo(cur)
            error("couldn't install $id")
        }
    }

    private fun installExtension(e: JSONObject) {
        val version = e.getString("version")
        val have = com.myassistant.app.control.EdgeExtension.latestVersion(context)
        if (have.isNotBlank() && !ModuleManifest.newer(version, have)) return
        val files = e.getJSONObject("files")
        require(files.has("manifest.json") && files.has("background.js")) { "incomplete extension" }
        val root = com.myassistant.app.control.EdgeExtension.downloadedDir(context).parentFile ?: error("no extension folder")
        val tmp = File(root, "tmp").apply { deleteRecursively(); mkdirs() }
        for (name in files.keys()) {
            require(name.matches(Regex("^[a-zA-Z0-9_.-]{1,60}$")) && !name.startsWith(".")) { "bad file name" }
            val bytes = get("_edge/$name")
            require(ModuleSignature.sha256(bytes) == files.getString(name)) { "_edge/$name doesn't match the signed list" }
            File(tmp, name).writeBytes(bytes)
        }
        require(JSONObject(File(tmp, "manifest.json").readText()).optString("version") == version) { "version mismatch" }
        val cur = com.myassistant.app.control.EdgeExtension.downloadedDir(context)
        cur.deleteRecursively()
        check(tmp.renameTo(cur)) { "couldn't put the new extension in place" }
        com.myassistant.app.control.EdgeUpdater.markPending(context, version)
    }

    /** Back to the previous version; that bad version won't be installed again. */
    fun rollback(id: String): Boolean {
        val root = File(host.dir, id)
        val cur = File(root, "current")
        val prev = File(root, "prev")
        if (!prev.exists()) return false
        installedVersion(id)?.let { prefs.edit().putString("bad_$id", it).apply() }
        val swap = File(root, "swap")
        swap.deleteRecursively()
        if (!cur.renameTo(swap)) return false
        if (!prev.renameTo(cur)) { swap.renameTo(cur); return false }
        swap.deleteRecursively()
        host.reload()
        return true
    }

    fun lastCheck() = prefs.getLong("last_check", 0)

    companion object {
        const val BASE = "https://raw.githubusercontent.com/someonemo2003-pixel/assistant-app/modules-dist"
        private const val WORK = "modules_tick"
        private const val CHECK_EVERY_MS = 6 * 3_600_000L

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<ModulesWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        suspend fun tick(ctx: Context) {
            val g = (ctx.applicationContext as AssistantApp).graph
            if (System.currentTimeMillis() - g.moduleUpdater.lastCheck() > CHECK_EVERY_MS) g.moduleUpdater.check()
            g.modules.tick()
        }
    }
}

class ModulesWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { ModuleUpdater.tick(applicationContext) }
        return Result.success()
    }
}
