package com.myassistant.app.telegram

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** The Telegram shield's sweep: every hour, and when Telegram is opened (at most every 10 minutes). */
class TgShieldWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!TgShield.linked(ctx)) return Result.success()
        // The module (tgshield) runs its own hourly sweep with its own rules; the built-in one is only the fallback.
        if (TgShield.moduleOn()) { TgShield.start(ctx); return Result.success() }
        val report = runCatching { TgShield.sweep(ctx) }.getOrElse {
            com.myassistant.app.update.Reporter.report(ctx, "حماية تليجرام فشلت", it)
            null
        }
        if (report != null && ("خرجت" in report || "شلت" in report)) {
            runCatching { com.myassistant.app.update.Updater.notify(ctx, "🛡️ حماية تليجرام", report) }
        }
        return Result.success()
    }

    companion object {
        private const val WORK = "tg_shield"
        private var lastNow = 0L

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<TgShieldWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun runNow(ctx: Context, minGapMs: Long = 0) {
            val now = System.currentTimeMillis()
            if (minGapMs > 0 && now - lastNow < minGapMs) return
            lastNow = now
            val req = OneTimeWorkRequestBuilder<TgShieldWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("${WORK}_now", ExistingWorkPolicy.KEEP, req)
        }
    }
}
