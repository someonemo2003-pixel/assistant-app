package com.myassistant.app.focus

import android.content.Context
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * A weekly record of the protection, kept inside Nova and sent only inside the diagnosis file (the user shares it
 * himself): how many times strict mode started by itself, how many 18+ things were removed from Telegram, and how
 * many times the Telegram shield was unlinked. No words, sites or names. The last 12 weeks are kept.
 */
object WeeklyReport {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("weekly_report", Context.MODE_PRIVATE)
    private const val WEEK = 7 * 86_400_000L

    private fun counters(ctx: Context): Triple<Int, Int, Int> {
        val adult = ctx.getSharedPreferences("adult_trigger", Context.MODE_PRIVATE).getInt("count", 0)
        val tg = ctx.getSharedPreferences("tg_shield", Context.MODE_PRIVATE)
        return Triple(adult, tg.getInt("removed_total", 0), tg.getInt("revoked_count", 0))
    }

    private fun current(ctx: Context, now: Long): JSONObject {
        val p = prefs(ctx)
        val (a, t, r) = counters(ctx)
        return JSONObject()
            .put("from", p.getLong("week_start", now)).put("to", now)
            .put("strict_by_itself", a - p.getInt("base_adult", a))
            .put("telegram_removed", t - p.getInt("base_tg", t))
            .put("telegram_unlinked", r - p.getInt("base_revoked", r))
            .put("protection_on", com.myassistant.app.admin.ProtectionLock.isOn(ctx))
    }

    /** Closes the week when it's due (called by the worker). */
    fun roll(ctx: Context) {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        if (!p.contains("week_start")) { startWeek(ctx, now); return }
        if (now - p.getLong("week_start", now) < WEEK) return
        val log = runCatching { JSONArray(p.getString("log", "[]")) }.getOrDefault(JSONArray())
        log.put(current(ctx, now))
        val keep = JSONArray()
        for (i in maxOf(0, log.length() - 12) until log.length()) keep.put(log.get(i))
        p.edit { putString("log", keep.toString()) }
        startWeek(ctx, now)
    }

    private fun startWeek(ctx: Context, now: Long) {
        val (a, t, r) = counters(ctx)
        prefs(ctx).edit { putLong("week_start", now).putInt("base_adult", a).putInt("base_tg", t).putInt("base_revoked", r) }
    }

    /** For the diagnosis file: this week so far + the past weeks. */
    fun json(ctx: Context): JSONObject {
        val p = prefs(ctx)
        return JSONObject()
            .put("this_week", current(ctx, System.currentTimeMillis()))
            .put("past_weeks", runCatching { JSONArray(p.getString("log", "[]")) }.getOrDefault(JSONArray()))
    }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<WeeklyReportWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("weekly_report", ExistingPeriodicWorkPolicy.UPDATE, req)
    }
}

class WeeklyReportWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { WeeklyReport.roll(applicationContext) }
        return Result.success()
    }
}
