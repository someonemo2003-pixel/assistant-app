package com.myassistant.app.cycles

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.os.bundleOf
import com.myassistant.app.MainActivity
import com.myassistant.app.core.Background
import com.myassistant.app.core.Notices
import com.myassistant.app.core.wakeAt

/** Every change to a streak goes through here, so its reminder always follows. Blocking: use from IO. */
object Cycles {
    private fun now() = System.currentTimeMillis()
    private fun store(ctx: Context) = CycleStore.get(ctx)

    fun all(ctx: Context): List<CycleInfo> = store(ctx).all(CycleMath.today())
    fun get(ctx: Context, id: Long): CycleInfo? = store(ctx).get(id, CycleMath.today())

    fun add(ctx: Context, c: Cycle, rule: CycleRule): Long =
        now().let { store(ctx).add(c, rule, CycleMath.today(it), it) }.also { CycleReminders.schedule(ctx) }

    fun update(ctx: Context, c: Cycle, rule: CycleRule?) = change(ctx, c.id) { today, now -> update(c, rule, today, now) }
    fun done(ctx: Context, t: CycleToken, early: Boolean = true) = change(ctx, t.id) { today, now -> settle(t, CycleEventKind.DONE, today, now, early) }
    fun skip(ctx: Context, t: CycleToken) = change(ctx, t.id) { today, now -> settle(t, CycleEventKind.SKIP, today, now) }
    fun pause(ctx: Context, id: Long) = change(ctx, id) { today, now -> pause(id, today, now) }
    fun resume(ctx: Context, id: Long, due: Long) = change(ctx, id) { today, now -> resume(id, due, today, now) }
    fun correct(ctx: Context, id: Long, edit: CycleEdit) = change(ctx, id) { today, now -> correct(id, edit, today, now) }
    fun delete(ctx: Context, id: Long) = change(ctx, id) { _, _ -> delete(id); CycleOutcome.SAVED }

    private fun change(ctx: Context, id: Long, block: CycleStore.(today: Long, now: Long) -> CycleOutcome): CycleOutcome {
        val now = now()
        val out = store(ctx).block(CycleMath.today(now), now)
        // What a notification still on screen says may no longer be true, and its buttons would do nothing.
        if (out != CycleOutcome.STALE) CycleReminders.dismiss(ctx, id)
        CycleReminders.schedule(ctx)
        return out
    }
}

/** One alarm, for whichever streak's reminder comes first. */
object CycleReminders {
    private const val CHANNEL = "cycles"
    /** In each notification: which date it is for. */
    private const val TOKEN = "cycle_token"
    private const val ALARM = 8950
    private const val NOTIFICATION = 30_000_000
    private const val SNOOZE_MS = 60 * 60_000L
    const val ACTION_REMIND = "com.myassistant.app.CYCLE_REMIND"
    const val ACTION_DONE = "com.myassistant.app.CYCLE_DONE:"
    const val ACTION_SNOOZE = "com.myassistant.app.CYCLE_SNOOZE:"

    /** When [info] should next speak up after [now], a put-off reminder included. */
    fun next(info: CycleInfo, now: Long): Long? = listOfNotNull(
        info.cycle.remindAt?.let { CycleMath.nextReminder(info.state, it, now) },
        info.cycle.snoozeAt?.takeIf { snoozed(info) && it > now },
    ).minOrNull()

    /** The reminder to show at [now], as the time it was meant for; null when there is none or it was shown. */
    fun waiting(info: CycleInfo, now: Long): Long? = listOfNotNull(
        info.cycle.remindAt?.let { CycleMath.reminderDue(info.state, it, now) },
        info.cycle.snoozeAt?.takeIf { snoozed(info) && it <= now },
    ).filter { it > info.cycle.shownAt }.maxOrNull()

    /** Put off for the date still open, and nothing settled it since. */
    private fun snoozed(info: CycleInfo) = info.cycle.snoozeDue == info.state.due && !info.state.paused

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            ctx, ALARM, Intent(ctx, CycleReceiver::class.java).setAction(ACTION_REMIND),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val now = System.currentTimeMillis()
        val at = Cycles.all(ctx).mapNotNull { next(it, now) }.minOrNull()
        if (at == null) am.cancel(pi) else am.wakeAt(at, pi)
    }

    /** The user turned off just this kind of notification. Null channel = never made yet, so not off. */
    fun channelOff(ctx: Context): Boolean =
        ctx.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE

    /** Android's own page for this kind of notification. */
    fun channelSettings(ctx: Context): Intent = Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName).putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, CHANNEL)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Shows what is waiting (also what came while the phone was off, today only) and sets the next alarm. */
    fun refresh(ctx: Context) {
        val now = System.currentTimeMillis()
        val store = CycleStore.get(ctx)
        store.forgetFuture(now)
        // Without permission nothing is marked as shown: it still comes if the user allows notifications later today.
        if (Notices.ready(ctx, CHANNEL, "Streaks", high = true) && NotificationManagerCompat.from(ctx).areNotificationsEnabled() && !channelOff(ctx)) for (info in Cycles.all(ctx)) {
            val at = waiting(info, now) ?: continue
            if (store.claim(info.cycle.id, at)) show(ctx, info)
        }
        schedule(ctx)
    }

    private fun id(cycle: Long) = NOTIFICATION + (cycle % 1_000_000).toInt()

    fun dismiss(ctx: Context, cycle: Long) { ctx.getSystemService(NotificationManager::class.java)?.cancel(id(cycle)) }

    private fun show(ctx: Context, info: CycleInfo) {
        val s = info.state
        val text = when {
            s.lastChance && s.count > 0 -> "آخر فرصة النهارده عشان السلسلة تكمّل (${CycleMath.countText(s.count)})"
            s.status == CycleStatus.GRACE -> "كان ميعادها ${CycleMath.dayText(s.due, s.today)}، ولسه في السماح"
            s.count > 0 -> "ميعادها النهارده · ${CycleMath.countText(s.count)}"
            else -> "ميعادها النهارده"
        }
        val open = Intent(ctx, MainActivity::class.java).setAction("com.myassistant.app.OPEN_CYCLE:${info.cycle.id}").putExtra("open_screen", "streaks:${info.cycle.id}")
        Notices.post(
            ctx, id(info.cycle.id),
            NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(info.cycle.title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(PendingIntent.getActivity(ctx, ALARM, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(true)
                .addExtras(bundleOf(TOKEN to info.token.key))
                .addAction(0, "عملتها", button(ctx, ACTION_DONE, info.token))
                .addAction(0, "فكّرني بعد ساعة", button(ctx, ACTION_SNOOZE, info.token))
                .build(),
        )
    }

    private fun button(ctx: Context, action: String, t: CycleToken) = PendingIntent.getBroadcast(
        ctx, ALARM, Intent(ctx, CycleReceiver::class.java).setAction(action + t.key),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun pressed(ctx: Context, action: String) {
        val snooze = action.startsWith(ACTION_SNOOZE)
        val t = CycleToken.of(action.removePrefix(if (snooze) ACTION_SNOOZE else ACTION_DONE)) ?: return
        val now = System.currentTimeMillis()
        if (snooze) CycleStore.get(ctx).snooze(t, now + SNOOZE_MS, CycleMath.today(now)) else Cycles.done(ctx, t, early = false)
        // A button that no longer matches does nothing. Its own notification still goes, but not a newer one's.
        ctx.getSystemService(NotificationManager::class.java)?.let { nm ->
            if (nm.activeNotifications.any { it.id == id(t.id) && it.notification.extras.getString(TOKEN) == t.key }) dismiss(ctx, t.id)
        }
        schedule(ctx)
    }
}

/** The alarm, a notification's buttons, and the phone's clock or time zone changing. Not exported. */
class CycleReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val action = intent.action ?: return
        Background.finish(ctx, "تذكير Streaks", goAsync()) {
            if (action.startsWith(CycleReminders.ACTION_DONE) || action.startsWith(CycleReminders.ACTION_SNOOZE)) {
                CycleReminders.pressed(ctx, action)
            } else CycleReminders.refresh(ctx)
        }
    }
}
