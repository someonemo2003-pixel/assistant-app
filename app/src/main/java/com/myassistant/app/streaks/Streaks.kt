package com.myassistant.app.streaks

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.myassistant.app.MainActivity
import com.myassistant.app.places.PlaceTracker
import com.myassistant.app.prayer.HabitStore
import java.util.Calendar

/**
 * Daily streaks over the habit log: log_habit records what the user did, and a day counts once its goal is reached.
 * Reached days are kept on their own (streak_days), so changing a goal later never rewrites the past.
 * One reminder in the evening, only when something is still left. Blocking: use from IO.
 */
object Streaks {
    private const val CHANNEL = "streaks"
    private const val NOTIFICATION = 8900
    private const val DEFAULT_TIME = "21:00"
    private const val OFF = "off"
    const val ACTION_REMIND = "com.myassistant.app.STREAK_REMIND"
    const val ACTION_DONE = "com.myassistant.app.STREAK_DONE:"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("streaks", Context.MODE_PRIVATE)
    private fun today() = StreakMath.day(System.currentTimeMillis())

    fun find(ctx: Context, name: String): Streak? {
        val key = StreakMath.key(name)
        return HabitStore.get(ctx).streaks().firstOrNull { it.habit == key || StreakMath.key(it.title) == key }
    }

    fun state(ctx: Context, s: Streak): StreakState {
        val store = HabitStore.get(ctx)
        val today = today()
        val done = store.streakDays(s.habit)
        val progress = if (s.habit == StreakMath.PRAYERS) (store.prayedPerDay()[today] ?: 0).toDouble()
            else StreakMath.progress(s, store.rowsSince(System.currentTimeMillis() - 2 * 86_400_000L), today)
        return StreakState(s, StreakMath.current(done, today), StreakMath.best(done), progress)
    }

    fun states(ctx: Context): List<StreakState> = HabitStore.get(ctx).streaks().map { state(ctx, it) }

    /** Adds a streak, or changes its goal. A new one also counts the days already in the habit log. */
    fun save(ctx: Context, s: Streak) {
        val store = HabitStore.get(ctx)
        val isNew = store.streaks().none { it.habit == s.habit }
        store.saveStreak(s)
        if (s.habit == StreakMath.PRAYERS) {
            val byDay = store.prayedPerDay()
            for (d in if (isNew) byDay.keys else setOf(today())) {
                store.setStreakDay(s.habit, d, StreakMath.reached((byDay[d] ?: 0).toDouble(), s.goal))
            }
        } else {
            val rows = store.rowsSince(0).filter { StreakMath.key(it.habit) == s.habit }
            val days = if (isNew) rows.map { StreakMath.day(it.at) }.toSet() else setOf(today())
            for (d in days) store.setStreakDay(s.habit, d, StreakMath.reached(StreakMath.progress(s, rows, d), s.goal))
        }
        schedule(ctx)
    }

    /**
     * [amount] was logged for [habit] at [at]: updates that day. Returns the streak's state, if it has one.
     * A past day may have been reached under a smaller goal, so only a correction (a negative amount) can take it back.
     */
    fun onLogged(ctx: Context, habit: String, amount: Double, at: Long): StreakState? {
        val s = find(ctx, habit) ?: return null
        if (s.habit != StreakMath.PRAYERS) {
            val store = HabitStore.get(ctx)
            val day = StreakMath.day(at)
            val reached = StreakMath.reached(StreakMath.progress(s, store.rowsSince(at - 2 * 86_400_000L), day), s.goal)
            if (reached || amount < 0 || day == today()) store.setStreakDay(s.habit, day, reached)
        }
        return state(ctx, s)
    }

    fun report(ctx: Context): String {
        val all = states(ctx)
        if (all.isEmpty()) return "مفيش ستريكات لسه. قولّي مثلًا: اعملي ستريك للمشي ساعة كل يوم."
        return all.joinToString("\n") { StreakMath.line(it) }
    }

    /** For Nova's context; null when there are none. */
    fun contextLine(ctx: Context): String? = states(ctx).takeIf { it.isNotEmpty() }?.joinToString("; ") { StreakMath.line(it) }

    // ---------- the evening reminder ----------

    /** "HH:mm", or "off". */
    fun reminderTime(ctx: Context): String = prefs(ctx).getString("remind_at", DEFAULT_TIME) ?: DEFAULT_TIME

    /** Returns false if [value] is neither a time nor "off". */
    fun setReminder(ctx: Context, value: String): Boolean {
        val v = value.trim().lowercase()
        if (v != OFF && minutes(v) == null) return false
        prefs(ctx).edit { putString("remind_at", v) }
        schedule(ctx)
        return true
    }

    private fun minutes(t: String): Int? {
        val m = Regex("""(\d{1,2}):(\d{2})""").matchEntire(t) ?: return null
        val (h, min) = m.destructured
        return (h.toInt() * 60 + min.toInt()).takeIf { h.toInt() < 24 && min.toInt() < 60 }
    }

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            ctx, NOTIFICATION, Intent(ctx, StreakReceiver::class.java).setAction(ACTION_REMIND),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val at = minutes(reminderTime(ctx))
        if (at == null || HabitStore.get(ctx).streaks().isEmpty()) { am.cancel(pi); return }
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, at / 60); set(Calendar.MINUTE, at % 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_MONTH, 1)
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pi)
    }

    /** Shows what's left today; takes the reminder away when nothing is. */
    fun remind(ctx: Context) {
        val left = states(ctx).filterNot { it.doneToday }
        if (left.isEmpty()) { NotificationManagerCompat.from(ctx).cancel(NOTIFICATION); return }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "الستريكات", NotificationManager.IMPORTANCE_HIGH))
        }
        val text = left.joinToString("\n") {
            "${it.streak.title}: فاضل ${StreakMath.amountText(it.streak.goal - it.today, it.streak.unit)}" +
                if (it.current > 0) " (الستريك ${StreakMath.daysText(it.current)})" else ""
        }
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("ستريك النهارده")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(PendingIntent.getActivity(ctx, 9, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            // It's about today only: gone when the streak day ends (3 AM).
            .setTimeoutAfter((PlaceTracker.dayStart(daysAgo = -1) - System.currentTimeMillis()).coerceAtLeast(1_000L))
        // Prayers are confirmed with "صليت", each at its own time.
        left.filter { it.streak.habit != StreakMath.PRAYERS }.take(3).forEach {
            val done = Intent(ctx, StreakReceiver::class.java).setAction(ACTION_DONE + it.streak.habit).putExtra("day", today())
            b.addAction(0, "تم: ${it.streak.title}", PendingIntent.getBroadcast(ctx, NOTIFICATION, done, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIFICATION, b.build()) }
    }

    /** Logs [amount] towards [s] now; a negative one corrects a wrong entry. Returns where it stands. */
    fun log(ctx: Context, s: Streak, amount: Double): StreakState {
        val now = System.currentTimeMillis()
        HabitStore.get(ctx).log(s.habit, amount, s.unit, null, now)
        return onLogged(ctx, s.habit, amount, now) ?: state(ctx, s)
    }

    /** Stops following a streak. What was logged stays in the habit log. */
    fun remove(ctx: Context, habit: String) {
        HabitStore.get(ctx).removeStreak(habit)
        schedule(ctx)
    }

    /** The last [days] days, newest first: how much was done on each, and whether its goal was reached. */
    fun history(ctx: Context, s: Streak, days: Int): List<StreakDay> {
        val store = HabitStore.get(ctx)
        val today = today()
        val reached = store.streakDays(s.habit)
        val prayed = if (s.habit == StreakMath.PRAYERS) store.prayedPerDay() else null
        val rows = if (prayed != null) emptyList() else store.rowsSince(System.currentTimeMillis() - (days + 1) * 86_400_000L)
        return (0 until days).map { ago ->
            val day = today - ago
            StreakDay(day, prayed?.let { (it[day] ?: 0).toDouble() } ?: StreakMath.progress(s, rows, day), day in reached)
        }
    }

    /** The "done" button: logs what's left of today's goal. A reminder left from another [day] logs nothing. */
    fun completeToday(ctx: Context, habit: String, day: Long) {
        if (day != today()) { NotificationManagerCompat.from(ctx).cancel(NOTIFICATION); return }
        val before = find(ctx, habit)?.let { state(ctx, it) } ?: return
        if (!before.doneToday) {
            val after = log(ctx, before.streak, before.streak.goal - before.today)
            com.myassistant.app.data.ChatLog.post(ctx, StreakMath.line(after), "ستريك")
        }
        remind(ctx) // what's still left, or nothing
    }
}

/** The evening alarm and the reminder's "done" buttons. Not exported. */
class StreakReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val action = intent.action ?: return
        com.myassistant.app.core.Background.finish(ctx, "تذكير الستريكات", goAsync()) {
            if (action.startsWith(Streaks.ACTION_DONE)) Streaks.completeToday(ctx, action.removePrefix(Streaks.ACTION_DONE), intent.getLongExtra("day", -1))
            else if (action == Streaks.ACTION_REMIND) {
                Streaks.schedule(ctx)
                Streaks.remind(ctx)
            }
        }
    }
}
