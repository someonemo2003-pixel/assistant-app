package com.myassistant.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.myassistant.app.admin.StoreGate
import com.myassistant.app.ai.Http
import com.myassistant.app.core.Notices
import com.myassistant.app.data.ChatLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Keeps Nova up to date from the GitHub releases. As device owner the update installs silently;
 * otherwise Android shows its normal "update this app?" screen.
 */
object Updater {
    private const val REPO = "someonemo2003-pixel/assistant-app"
    private const val WORK = "auto_update"
    private const val CHANNEL = "updates"
    private const val CHANNEL_NAME = "التحديثات"

    /** The label under what the chat says about Nova's own update. */
    const val LABEL = "⬆️ التحديث"

    fun prefs(ctx: Context) = ctx.getSharedPreferences("updates", Context.MODE_PRIVATE)
    fun autoOn(ctx: Context) = prefs(ctx).getBoolean("auto", true)

    fun setAuto(ctx: Context, on: Boolean) {
        prefs(ctx).edit { putBoolean("auto", on) }
        schedule(ctx)
    }

    fun current(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"

    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        if (!autoOn(ctx)) { wm.cancelUniqueWork(WORK); return }
        // Checks and downloads (the APK is ~100 MB) on any connection.
        // While roaming the user is asked once per version instead.
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** "1.2.1" > "1.2"? */
    internal fun newer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val a = parts(remote); val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** [size] is the APK's size in bytes as GitHub lists it (0 = unknown). */
    data class Release(val version: String, val apkUrl: String, val size: Long = 0L)

    suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val j: JSONObject = Http.getJson("https://api.github.com/repos/$REPO/releases/latest", mapOf("Accept" to "application/vnd.github+json"))
        val assets = j.optJSONArray("assets") ?: return@withContext null
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk") } ?: return@withContext null
        Release(j.optString("tag_name").removePrefix("v"), apk.getString("browser_download_url"), apk.optLong("size", 0L))
    }

    private fun onWifi(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        !cm.isActiveNetworkMetered
    }.getOrDefault(false)

    private fun roaming(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING) == false
    }.getOrDefault(false)

    /**
     * Background check: installs on Wi-Fi and on mobile data (the owner's choice, 29 Dec 2026); while roaming it asks once
     * per version (notification with a button).
     */
    suspend fun backgroundCheck(ctx: Context) {
        val r = runCatching { latest() }.getOrNull() ?: return
        if (!newer(r.version, current(ctx))) return
        if (onWifi(ctx) || !roaming(ctx)) { checkAndInstall(ctx, r); return }
        if (prefs(ctx).getString("asked", "") == r.version) return
        prefs(ctx).edit { putString("asked", r.version) }
        val now = PendingIntent.getBroadcast(
            ctx, 79, Intent(ctx, UpdateReceiver::class.java).setAction(ACTION_NOW),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (!Notices.ready(ctx, CHANNEL, CHANNEL_NAME)) return
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("نسخة نوفا جديدة ${r.version}")
            .setContentText("إنت على تجوال. هتنزل لوحدها بعد التجوال أو على واي فاي (حوالي 100 ميجا).")
            .addAction(0, "نزّلها دلوقتي على الداتا", now)
            .setAutoCancel(true).build()
        Notices.post(ctx, 7071, n)
    }

    /**
     * Checks and installs if there's a newer version. Returns a short status for the UI, or throws [UpdateFailed] with the
     * reason. Android's refusal comes later ([UpdateReceiver]): a notification, and with [tellChat] (the owner asked for
     * the update in the chat) a message there each time.
     */
    suspend fun checkAndInstall(ctx: Context, known: Release? = null, tellChat: Boolean = false): String {
        val r = known ?: runCatching { latest() }
            .getOrElse { if (it is CancellationException) throw it; return "معرفتش أوصل لـ GitHub: ${it.message}" }
            ?: return "مفيش نسخ منشورة"
        val cur = current(ctx)
        if (!newer(r.version, cur)) return "عندك آخر نسخة ($cur)"
        // The 6-hour check, the notification's button and /update write to the same file: one at a time.
        oneAtATime.withLock {
            val file = try { download(ctx, r) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                throw UpdateFailed.downloading(e)
            }
            // Installing closes Nova: not while it is pressing something in the store.
            StoreGate.job.withLock {
                try {
                    withContext(Dispatchers.IO) { install(ctx, file, r.version, tellChat) }
                } catch (e: CancellationException) { throw e } catch (e: Exception) { throw UpdateFailed.preparing(e) }
            }
        }
        return "بيتسطب ${r.version}…"
    }

    private val oneAtATime = Mutex()

    /** The notification's "download now" button. A job of its own: a broadcast receiver is stopped long before 100 MB are in. */
    fun installNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<UpdateNowWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("update_now", ExistingWorkPolicy.KEEP, req)
    }

    /**
     * Downloads the APK, carrying on from where a cut download stopped instead of starting over ([ApkDownload]). It is
     * only kept when its size is the one GitHub lists.
     */
    private suspend fun download(ctx: Context, r: Release): File = withContext(Dispatchers.IO) {
        val dir = ctx.cacheDir
        val part = File(dir, "update-${r.version}.apk.part")
        // A part of another version is no use.
        dir.listFiles { f -> f.name.startsWith("update-") && f.name.endsWith(".apk.part") && f != part }?.forEach { it.delete() }
        ApkDownload.fetch(Http.downloads, Http.downloadsFallback, r.apkUrl, part, r.size)
        val apk = File(dir, "update.apk")
        apk.delete()
        if (!part.renameTo(apk)) { part.copyTo(apk, overwrite = true); part.delete() }
        apk
    }

    private suspend fun install(ctx: Context, apk: File, version: String, tellChat: Boolean) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        try {
            pi.openSession(id).use { s ->
                s.openWrite("nova.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
                prefs(ctx).edit(commit = true) { putString("installing", version); if (tellChat) putBoolean("chat_$id", true) }
                val status = PendingIntent.getBroadcast(
                    ctx, 77, Intent(ctx, UpdateReceiver::class.java).setAction(ACTION_STATUS),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                currentCoroutineContext().ensureActive() // stopped while the file was being copied: don't install it
                StoreGate.novaIsUpdating(id)
                s.commit(status.intentSender)
            }
        } catch (e: Exception) {
            // Not handed over: Nova isn't closing, and the copy Android was keeping is no use.
            StoreGate.novaUpdateFailed(id)
            takeAskedInChat(ctx, id)
            runCatching { pi.abandonSession(id) }
            throw e
        }
    }

    /** Whether the install Android numbered [session] was asked for in the chat. Forgotten once asked: that install is over. */
    fun takeAskedInChat(ctx: Context, session: Int): Boolean {
        val asked = prefs(ctx).getBoolean("chat_$session", false)
        if (asked) prefs(ctx).edit { remove("chat_$session") }
        return asked
    }

    const val ACTION_STATUS = "com.myassistant.app.UPDATE_STATUS"
    const val ACTION_NOW = "com.myassistant.app.UPDATE_NOW"

    /** [inChat]: the chat has these words already, so the notification isn't copied into it. */
    fun notify(ctx: Context, title: String, text: String, intent: Intent? = null, inChat: Boolean = false) {
        if (!Notices.ready(ctx, CHANNEL, CHANNEL_NAME)) return
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title).setContentText(text).setAutoCancel(true)
            .addExtras(Bundle().apply { putBoolean(ChatLog.IN_CHAT, inChat) })
        if (intent != null) b.setContentIntent(
            PendingIntent.getActivity(ctx, 78, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
        Notices.post(ctx, 7070, b.build())
    }
}

class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (!Updater.autoOn(applicationContext)) return Result.success()
        reportFailure { Updater.backgroundCheck(applicationContext) }
        return Result.success()
    }
}

class UpdateNowWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        reportFailure { Updater.checkAndInstall(applicationContext) }
        return Result.success()
    }
}

/** A failed update is kept for the 3-day report (it used to vanish); being stopped by the system isn't a failure. */
private suspend fun CoroutineWorker.reportFailure(update: suspend () -> Unit) {
    try { update() } catch (e: CancellationException) { throw e } catch (e: Exception) {
        Reporter.report(applicationContext, "تحديث نوفا فشل", e)
    }
}

/** Install results, and "Nova was updated" after the new version starts. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Updater.ACTION_STATUS -> when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    // Not device owner: Android asks the user. Open it, and leave a notification in case it can't open now.
                    runCatching { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    Updater.notify(ctx, "تحديث Nova جاهز", "دوس عشان تسطّبه", confirm)
                }
                PackageInstaller.STATUS_SUCCESS -> { Updater.takeAskedInChat(ctx, intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)) }
                else -> {
                    val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                    val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                    val why = UpdateFailed.installing(status)
                    StoreGate.novaUpdateFailed(session)
                    val inChat = Updater.takeAskedInChat(ctx, session)
                    if (inChat) ChatLog.post(ctx, "ما قدرتش أحدّث نوفا. $why", Updater.LABEL)
                    Updater.notify(ctx, "تحديث Nova فشل", why, inChat = inChat)
                    Reporter.report(ctx, "تحديث نوفا فشل", "$status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}")
                }
            }
            Updater.ACTION_NOW -> {
                NotificationManagerCompat.from(ctx).cancel(7071)
                Updater.installNow(ctx.applicationContext)
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val v = Updater.current(ctx)
                Updater.prefs(ctx).edit { remove("installing") }
                Updater.notify(ctx, "Nova اتحدّث", "النسخة $v")
            }
        }
    }
}
