package com.myassistant.app.control

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Knows when the user is asleep, with no button: the screen stayed off for 30 minutes at night (21:00–08:00), or for
 * 3 hours at any time. The first unlock after that = awake (a screen lit by a notification doesn't count).
 * Used by auto replies ("while I'm asleep"), by the AI's true facts, and for a good-morning note.
 */
object SleepDetector {
    private const val NIGHT_AFTER_MS = 30 * 60_000L
    private const val DAY_AFTER_MS = 3 * 3_600_000L
    private const val CHANNEL = "sleep_morning"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sleep", Context.MODE_PRIVATE)

    private var registered = false

    /** Called once from a long-running service (the notification listener). */
    fun register(ctx: Context) {
        if (registered) return
        registered = true
        val app = ctx.applicationContext
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    Intent.ACTION_SCREEN_OFF -> prefs(app).edit().putLong("off_at", System.currentTimeMillis()).apply()
                    Intent.ACTION_USER_PRESENT -> onUnlock(app)
                }
            }
        }
        val f = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT) }
        runCatching { ContextCompat.registerReceiver(app, r, f, ContextCompat.RECEIVER_NOT_EXPORTED) }
            .onFailure { registered = false }
    }

    private fun isNight(t: Long): Boolean {
        val h = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.HOUR_OF_DAY)
        return h >= 21 || h < 8
    }

    /** When the user fell asleep, or null if they're awake. */
    fun asleepSince(ctx: Context, now: Long = System.currentTimeMillis()): Long? {
        val off = prefs(ctx).getLong("off_at", 0)
        if (off <= 0 || now < off) return null
        val off2 = now - off
        return off.takeIf { (isNight(off) && off2 >= NIGHT_AFTER_MS) || off2 >= DAY_AFTER_MS }
    }

    private fun onUnlock(ctx: Context) {
        val now = System.currentTimeMillis()
        val since = asleepSince(ctx, now)
        val e = prefs(ctx).edit().putLong("off_at", 0)
        if (since != null) e.putLong("last_start", since).putLong("last_end", now)
        e.apply()
        if (since != null && now - since >= 2 * 3_600_000L) runCatching { goodMorning(ctx, since, now) }
    }

    private fun clock(t: Long) = SimpleDateFormat("h:mm a", Locale("ar")).format(t)

    private fun span(ms: Long): String {
        val h = ms / 3_600_000L
        val m = (ms / 60_000L) % 60
        return if (h > 0) "$h ساعة" + (if (m > 0) " و$m دقيقة" else "") else "$m دقيقة"
    }

    /** One line for the AI: asleep now, or how the last sleep went. */
    fun describe(ctx: Context): String? {
        asleepSince(ctx)?.let { return "the user is asleep (since ${clock(it)})" }
        val s = prefs(ctx).getLong("last_start", 0)
        val e = prefs(ctx).getLong("last_end", 0)
        if (s <= 0 || e <= s || System.currentTimeMillis() - e > 20 * 3_600_000L) return null
        return "the user last slept from ${clock(s)} to ${clock(e)} (${span(e - s)})"
    }

    /** "صباح الخير — نمت 7 ساعات، ونوفا رد على 3 وانت نايم." */
    private fun goodMorning(ctx: Context, start: Long, end: Long) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val sent = AutoReply.log(ctx).filter { it.has("text") && it.optLong("at") in start..end }
        val names = sent.map { it.optString("to") }.distinct()
        val text = buildString {
            append("نمت ${span(end - start)} (من ${clock(start)} لـ ${clock(end)}).")
            if (sent.isNotEmpty()) append("\nوانت نايم رديت ${sent.size} مرة على: ${names.joinToString("، ")}.")
        }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "صباح الخير", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("صباح الخير ☀️")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(4711, n)
    }
}
