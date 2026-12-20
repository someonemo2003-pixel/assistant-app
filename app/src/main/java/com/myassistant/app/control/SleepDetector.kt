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
import androidx.core.content.edit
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
                    Intent.ACTION_SCREEN_OFF -> prefs(app).edit { putLong("off_at", System.currentTimeMillis()) }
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
        val p = prefs(ctx)
        val since = asleepSince(ctx, now)
        // The night is counted from the last unlock before it (the user's rule), not from when the screen went off.
        val lastUnlock = p.getLong("unlock_at", 0L)
        val start = if (since != null && lastUnlock in 1..since) lastUnlock else since
        val e = p.edit().putLong("off_at", 0).putLong("unlock_at", now)
        if (start != null) {
            e.putLong("last_start", start).putLong("last_end", now)
            if (now - start >= 2 * 3_600_000L) {
                val h = runCatching { org.json.JSONArray(p.getString("nights", "[]")) }.getOrDefault(org.json.JSONArray())
                h.put(org.json.JSONObject().put("start", start).put("end", now))
                val keep = org.json.JSONArray()
                for (i in maxOf(0, h.length() - 90) until h.length()) keep.put(h.get(i))
                e.putString("nights", keep.toString())
            }
        }
        e.apply()
        if (start != null && now - start >= 2 * 3_600_000L) runCatching { goodMorning(ctx, start, now) }
    }

    /** The last nights (start = last unlock before sleeping, end = first unlock after), newest last. For modules. */
    fun nights(ctx: Context): String = prefs(ctx).getString("nights", "[]") ?: "[]"

    private fun clock(t: Long) = SimpleDateFormat("h:mm a", Locale.forLanguageTag("ar")).format(t)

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

    /** Today's calendar events (up to 3): "10:00 ص اجتماع". */
    private fun todayEvents(ctx: Context): List<String> {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val from = System.currentTimeMillis()
        val to = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59) }.timeInMillis
        val uri = android.provider.CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            android.content.ContentUris.appendId(it, from); android.content.ContentUris.appendId(it, to)
        }.build()
        val out = mutableListOf<String>()
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(android.provider.CalendarContract.Instances.TITLE, android.provider.CalendarContract.Instances.BEGIN,
                android.provider.CalendarContract.Instances.ALL_DAY), null, null, android.provider.CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
                while (c.moveToNext() && out.size < 3) {
                    val title = c.getString(0).orEmpty()
                    if (title.isNotBlank()) out += if (c.getInt(2) == 1) title else "${clock(c.getLong(1))} $title"
                }
            }
        }
        return out
    }

    private fun nextPrayer(ctx: Context): String? = runCatching {
        val t = com.myassistant.app.prayer.Prayers.times(ctx)
        val now = System.currentTimeMillis()
        com.myassistant.app.prayer.Prayer.entries.map { it to t.at(it) }.filter { it.second > now }.minByOrNull { it.second }
            ?.let { (p, at) -> "الصلاة الجاية: ${p.ar} ${clock(at)}." }
    }.getOrNull()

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
            // Who wrote while you slept and is still waiting.
            runCatching {
                val waiting = NotificationStore.get(ctx).query(start, onlyMessages = true, limit = 300)
                    .filter { !it.fromMe }.groupBy { it.conversation.ifBlank { it.sender } }.keys
                    .filterNot { n -> names.any { AutoReply.norm(it) == AutoReply.norm(n) } }
                if (waiting.isNotEmpty()) append("\nمستنيين ردك: ${waiting.take(5).joinToString("، ")}" + if (waiting.size > 5) " و${waiting.size - 5} كمان." else ".")
            }
            todayEvents(ctx).takeIf { it.isNotEmpty() }?.let { append("\nالنهارده: ${it.joinToString("، ")}.") }
            nextPrayer(ctx)?.let { append("\n$it") }
        }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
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
