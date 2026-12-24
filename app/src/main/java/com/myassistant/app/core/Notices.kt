package com.myassistant.app.core

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** What every notification of Nova's needs: the user's permission, and its channel. */
object Notices {
    fun allowed(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Makes [channel] the first time (after that Android keeps what the user chose for it). False = Nova may not notify. */
    fun ready(ctx: Context, channel: String, name: String, high: Boolean = false): Boolean {
        if (!allowed(ctx)) return false
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(channel) == null) nm.createNotificationChannel(
            NotificationChannel(channel, name, if (high) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT),
        )
        return true
    }

    @SuppressLint("MissingPermission") // asked for right here
    fun post(ctx: Context, id: Int, n: Notification) {
        if (allowed(ctx)) runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
    }
}

/** Wakes the phone for [pi] at [at]: on the minute when the user allows exact alarms, else as close as Android gives. */
fun AlarmManager.wakeAt(at: Long, pi: PendingIntent) {
    if (canScheduleExactAlarms()) setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    else setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
}
