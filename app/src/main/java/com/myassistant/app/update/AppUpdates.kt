package com.myassistant.app.update

import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.myassistant.app.data.ChatLog
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * Tells the owner every morning which apps were updated. Google Play does the updating by itself at night; Nova only
 * compares each app's version with the one it saw last time.
 */
object AppUpdates {
    private const val WORK = "app_updates"
    private const val HOUR = 9
    private const val QUIET_DAYS = 3

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("app_updates", Context.MODE_PRIVATE)

    /** Packages whose version went up since [before]. New and removed apps aren't updates. */
    internal fun updated(before: Map<String, Long>, now: Map<String, Long>): List<String> =
        now.filter { (pkg, v) -> before[pkg]?.let { v > it } == true }.keys.toList()

    /** What to say, or null for nothing: the first look only remembers, and a quiet spell is mentioned once. */
    internal fun message(first: Boolean, names: List<String>, quietDays: Int): String? = when {
        first -> null
        names.isNotEmpty() -> "اتحدّث من آخر فحص (${names.size}): " + names.sorted().joinToString("، ")
        quietDays == QUIET_DAYS -> "مفيش تطبيقات اتحدّثت من $QUIET_DAYS أيام. لو عايز تحدّثها دلوقتي اكتب /update."
        else -> null
    }

    internal fun minutesUntilMorning(now: LocalDateTime): Long {
        val today = now.toLocalDate().atTime(HOUR, 0)
        return Duration.between(now, if (now.isBefore(today)) today else today.plusDays(1)).toMinutes()
    }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<AppUpdatesWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(minutesUntilMorning(LocalDateTime.now()), TimeUnit.MINUTES).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    private fun versions(ctx: Context): Map<String, Long> {
        val pm = ctx.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.distinct().filter { it != ctx.packageName } // Nova says its own updates itself
        return apps.mapNotNull { pkg -> runCatching { pkg to pm.getPackageInfo(pkg, 0).longVersionCode }.getOrNull() }.toMap()
    }

    /** Before the very first /update: what the versions were, so the next morning's report can name what changed. */
    fun rememberOnce(ctx: Context) {
        if (prefs(ctx).contains("seen")) return
        val now = versions(ctx)
        if (now.isNotEmpty()) prefs(ctx).edit { putString("seen", JSONObject(now).toString()) }
    }

    internal fun report(ctx: Context) {
        val pm = ctx.packageManager
        val now = versions(ctx)
        if (now.isEmpty()) return
        val saved = prefs(ctx).getString("seen", null)
        val before = saved?.let { s -> runCatching { JSONObject(s).let { j -> j.keys().asSequence().associateWith { j.getLong(it) } } }.getOrNull() }
        val names = updated(before.orEmpty(), now).map { pkg ->
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        }
        val quiet = if (before == null || names.isNotEmpty()) 0 else prefs(ctx).getInt("quiet", 0) + 1
        // Remembered before it's said: if Nova stops in between, a report is lost rather than repeated.
        prefs(ctx).edit(commit = true) { putString("seen", JSONObject(now).toString()).putInt("quiet", quiet) }
        message(before == null, names, quiet)?.let { ChatLog.post(ctx, it, ChatLog.APP_UPDATES) }
    }
}

class AppUpdatesWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { AppUpdates.report(applicationContext) }.reportTo(applicationContext, "تقرير تحديث التطبيقات فشل")
        return Result.success()
    }
}
