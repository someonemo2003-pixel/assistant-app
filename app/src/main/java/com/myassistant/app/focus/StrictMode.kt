package com.myassistant.app.focus

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The strict mode was removed (the user asked on 2026-12-17). What's left only clears what an older version left
 * behind: a running lock's end time, the daily sessions and their alarm, and the clock restriction.
 */
object StrictMode {
    /** Safe to call on every start: does nothing once it's clean. */
    fun turnOff(ctx: Context) {
        val p = ctx.getSharedPreferences("strict_mode", Context.MODE_PRIVATE)
        runCatching {
            val am = ctx.getSystemService(AlarmManager::class.java)
            PendingIntent.getBroadcast(ctx, 7070, Intent(ctx, StrictReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
        }
        if (p.all.isEmpty()) return
        p.edit().clear().commit()
        // The clock was locked while a strict mode ran: open it again.
        runCatching { com.myassistant.app.admin.DeviceOwner.lockProfiles(ctx) }
    }
}

/** An alarm an older version set may still fire once: it only cleans up. */
class StrictReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        StrictMode.turnOff(ctx)
    }
}
