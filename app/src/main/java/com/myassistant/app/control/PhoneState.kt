package com.myassistant.app.control

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.core.content.ContextCompat

/**
 * What the phone looks like right now, in a line or two for the AI: what's on screen, locked or not, battery,
 * internet, and which of Nova's permissions are off (so it doesn't try something that can't work).
 */
object PhoneState {

    fun contextLine(ctx: Context): String {
        val parts = mutableListOf<String>()
        val locked = ctx.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true
        val screenOn = ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive == true
        parts += when {
            !screenOn -> "screen off"
            locked -> "locked"
            else -> "unlocked, on screen: " + (foreground(ctx) ?: "unknown")
        }
        battery(ctx)?.let { parts += it }
        parts += network(ctx)
        return parts.joinToString("; ")
    }

    /** Nova's abilities that are switched off right now. */
    fun missing(ctx: Context): List<String> {
        val out = mutableListOf<String>()
        if (ScreenService.current == null) out += "screen control (accessibility) — can't open/tap inside other apps"
        if (NotificationReader.current == null) out += "notification access — can't read or reply to chat messages"
        fun off(p: String) = ContextCompat.checkSelfPermission(ctx, p) != PackageManager.PERMISSION_GRANTED
        if (off(Manifest.permission.READ_CONTACTS)) out += "contacts"
        if (off(Manifest.permission.READ_CALENDAR)) out += "calendar"
        if (off(Manifest.permission.ACCESS_FINE_LOCATION) && off(Manifest.permission.ACCESS_COARSE_LOCATION)) out += "location"
        if (off(Manifest.permission.CALL_PHONE)) out += "phone calls"
        if (off(Manifest.permission.SEND_SMS)) out += "SMS"
        return out
    }

    private fun foreground(ctx: Context): String? {
        val pkg = ScreenService.current?.rootInActiveWindow?.packageName?.toString() ?: return null
        if (pkg == ctx.packageName) return "Nova (this app)"
        return runCatching {
            ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
    }

    private fun battery(ctx: Context): String? {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        if (level < 0) return null
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        return "battery ${level * 100 / scale}%" + if (plugged) " charging" else ""
    }

    private fun network(ctx: Context): String {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return "internet unknown"
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "no internet"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "internet: Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "internet: mobile data"
            else -> "internet: on"
        }
    }

    @Volatile private var appsCache: Pair<Long, String>? = null

    /** Names of the apps the user can open (cached 10 minutes). */
    fun apps(ctx: Context): String {
        appsCache?.let { (at, s) -> if (System.currentTimeMillis() - at < 600_000L) return s }
        val pm = ctx.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val names = runCatching { pm.queryIntentActivities(launcher, 0) }.getOrDefault(emptyList())
            .map { it.loadLabel(pm).toString().trim() }.filter { it.isNotEmpty() }.distinct().sorted().take(150)
        return names.joinToString(", ").also { appsCache = System.currentTimeMillis() to it }
    }
}
