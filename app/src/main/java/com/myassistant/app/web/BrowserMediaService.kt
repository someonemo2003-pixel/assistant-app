package com.myassistant.app.web

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.myassistant.app.MainActivity

/**
 * Keeps sound or video from Nova's browser playing when you leave the app (like Chrome), with a
 * notification to pause it. Stops by itself when nothing plays.
 */
class BrowserMediaService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE) {
            HiddenBrowser.pauseMedia()
            stopSelf()
            return START_NOT_STICKY
        }
        val title = intent?.getStringExtra("title").orEmpty().ifBlank { "متصفح نوفا" }
        val n = notification(this, title)
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(ID, n)
        }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    companion object {
        private const val ID = 5151
        private const val CHANNEL = "browser_media"
        private const val ACTION_PAUSE = "com.myassistant.app.BROWSER_PAUSE"

        private fun notification(ctx: Context, title: String): Notification {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "تشغيل من المتصفح", NotificationManager.IMPORTANCE_LOW))
            }
            val open = PendingIntent.getActivity(
                ctx, 51, Intent(ctx, MainActivity::class.java).putExtra("open_screen", "web"),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val pause = PendingIntent.getService(
                ctx, 52, Intent(ctx, BrowserMediaService::class.java).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title.take(80))
                .setContentText("شغّال من متصفح نوفا")
                .setContentIntent(open)
                .addAction(android.R.drawable.ic_media_pause, "إيقاف", pause)
                .setOngoing(true)
                .setSilent(true)
                .build()
        }

        fun start(ctx: Context, title: String) {
            runCatching {
                ContextCompat.startForegroundService(ctx, Intent(ctx, BrowserMediaService::class.java).putExtra("title", title))
            }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, BrowserMediaService::class.java)) }
        }
    }
}
