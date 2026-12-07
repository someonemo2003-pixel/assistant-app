package com.myassistant.app.focus

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.myassistant.app.AssistantApp
import com.myassistant.app.control.WhatsAppSender
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * A trusted person the user chose gets a short weekly WhatsApp message: whether the protection is on, how many times
 * the strict mode started by itself, how many 18+ things were removed from Telegram, and whether anyone unlinked the
 * Telegram shield. No details (no words, sites or names). Changing or removing the person tells the old one.
 */
object WeeklyReport {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("weekly_report", Context.MODE_PRIVATE)
    private const val WEEK = 7 * 86_400_000L

    fun partner(ctx: Context): String = prefs(ctx).getString("partner", "") ?: ""

    private fun counters(ctx: Context): Triple<Int, Int, Int> {
        val adult = ctx.getSharedPreferences("adult_trigger", Context.MODE_PRIVATE).getInt("count", 0)
        val tg = ctx.getSharedPreferences("tg_shield", Context.MODE_PRIVATE)
        return Triple(adult, tg.getInt("removed_total", 0), tg.getInt("revoked_count", 0))
    }

    private fun snapshot(ctx: Context) {
        val (a, t, r) = counters(ctx)
        prefs(ctx).edit().putInt("base_adult", a).putInt("base_tg", t).putInt("base_revoked", r)
            .putLong("last_sent", System.currentTimeMillis()).apply()
    }

    private fun userName(ctx: Context) = com.myassistant.app.setup.Setup.name(ctx).ifBlank { "صاحب الموبايل" }

    private suspend fun whatsapp(ctx: Context, to: String, text: String): String {
        val g = (ctx.applicationContext as AssistantApp).graph
        return WhatsAppSender.send(g.toolContext, to, text)
    }

    /** Sets (or changes) the person. The new one gets a first message saying what this is; the old one is told. */
    suspend fun setPartner(ctx: Context, name: String): String {
        val n = name.trim()
        if (n.length < 2) return "Who? Give the contact's name as saved in WhatsApp."
        val old = partner(ctx)
        val me = userName(ctx)
        if (old.isNotBlank() && !old.equals(n, true)) {
            runCatching { whatsapp(ctx, old, "نوفا: $me غيّر الشخص اللي بيوصله تقرير الحماية الأسبوعي، فمش هيوصلك تاني. شكرًا إنك كنت معاه 🤍") }
        }
        val r = whatsapp(ctx, n, "أهلاً 👋 أنا نوفا، المساعد اللي على موبايل $me. هو اختارك تكون الشخص اللي يوصله كل أسبوع تقرير قصير عن " +
            "حماية موبايله من المحتوى الوحش (من غير أي تفاصيل). لو حاجة اتكررت كتير، اسأل عليه 🤍")
        prefs(ctx).edit().putString("partner", n).apply()
        snapshot(ctx)
        schedule(ctx)
        return "Partner set to $n. First message: $r. A short report goes every week."
    }

    suspend fun removePartner(ctx: Context): String {
        val old = partner(ctx)
        if (old.isBlank()) return "There's no partner."
        runCatching { whatsapp(ctx, old, "نوفا: ${userName(ctx)} وقف تقرير الحماية الأسبوعي، فمش هيوصلك تاني.") }
        prefs(ctx).edit().remove("partner").apply()
        return "Stopped. $old was told."
    }

    fun text(ctx: Context): String {
        val p = prefs(ctx)
        val (a, t, r) = counters(ctx)
        val adult = a - p.getInt("base_adult", a)
        val tg = t - p.getInt("base_tg", t)
        val revoked = r - p.getInt("base_revoked", r)
        val on = com.myassistant.app.admin.ProtectionLock.isOn(ctx)
        return buildString {
            append("📋 تقرير نوفا الأسبوعي — ${userName(ctx)}\n")
            append(if (on) "• الحماية شغالة ✅\n" else "• ⚠️ الحماية مش شغالة\n")
            append("• الوضع الحازم اشتغل لوحده: $adult ${if (adult == 1) "مرة" else "مرات"}\n")
            if (tg > 0) append("• اتشال من تليجرام: $tg حاجة +18\n")
            if (revoked > 0) append("• ⚠️ حماية تليجرام اتفصلت $revoked ${if (revoked == 1) "مرة" else "مرات"}\n")
            if (adult == 0 && revoked == 0) append("أسبوع نضيف 💪")
        }.trim()
    }

    /** Due: a week since the last one, in the evening, with the phone unlocked (sending opens WhatsApp for a few seconds). */
    suspend fun maybeSend(ctx: Context) {
        val to = partner(ctx)
        if (to.isBlank()) return
        if (System.currentTimeMillis() - prefs(ctx).getLong("last_sent", 0L) < WEEK) return
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (hour < 18 || hour > 23) return
        val pm = ctx.getSystemService(PowerManager::class.java)
        val km = ctx.getSystemService(KeyguardManager::class.java)
        if (!pm.isInteractive || km.isKeyguardLocked) return
        val r = runCatching { whatsapp(ctx, to, text(ctx)) }.getOrElse { it.message.orEmpty() }
        if (r.startsWith("Sent")) snapshot(ctx)
    }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<WeeklyReportWorker>(30, TimeUnit.MINUTES).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("weekly_report", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class WeeklyReportWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { WeeklyReport.maybeSend(applicationContext) }
        return Result.success()
    }
}
