package com.myassistant.app.admin

import com.myassistant.app.update.reportTo
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.ServiceCompat

/**
 * Bank apps (InstaPay, Mashreq …) refuse to open while a sideloaded app's accessibility service is on ("Accessibility
 * Active - Sideloaded App", Mashreq error 235). Nova can't come from the Play Store, so while a bank app is in front its
 * accessibility service is turned off, and turned on again as soon as the bank app leaves the screen (the owner chose
 * this on 17 Dec 2026, 7.7.21).
 *
 * Turning it back on needs WRITE_SECURE_SETTINGS, which only adb can grant (once): /bank opens USB / wireless debugging
 * for a short while for that, and closes it again the moment the grant is there.
 */
object BankPause {
    /** Bank and wallet apps, by a word in their package name. */
    private val BANK_WORDS = listOf(
        "instapay", "mashreq", "bank", "banque", "banking", "com.cib", "nbe", "alahli", "qnb", "hsbc", "adib", "fawry",
        "valu", "vodafone.cash", "vodafonecash", "orange.cash", "etisalat.cash", "wepay", "telda", "khazna", "paymob",
    )

    fun isBank(pkg: String?): Boolean {
        val p = pkg?.lowercase() ?: return false
        if (p.startsWith("com.myassistant")) return false
        return BANK_WORDS.any { it in p }
    }

    private const val MAX_PAUSE_MS = 30 * 60_000L
    /** How long another app must stay in front before the protection comes back (copying an SMS code and back is fine). */
    private const val LEAVE_GRACE_MS = 8_000L
    /** On the home screen / recents: longer, so a bank app that showed its error can be closed and opened again. */
    private const val HOME_GRACE_MS = 25_000L
    private const val ADB_WINDOW_MIN = 20L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("bank_pause", Context.MODE_PRIVATE)

    fun canToggle(ctx: Context) =
        ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED

    private fun component(ctx: Context) = ctx.packageName + "/" + com.myassistant.app.control.ScreenService::class.java.name
    private fun isOurs(ctx: Context, entry: String): Boolean {
        val e = entry.trim()
        return e.equals(component(ctx), true) || e.equals(ctx.packageName + "/.control.ScreenService", true)
    }

    fun serviceOn(ctx: Context): Boolean =
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').any { isOurs(ctx, it) }

    fun pausedSince(ctx: Context): Long = prefs(ctx).getLong("paused_at", 0)

    /** A bank app is (about to be) in front: turn the accessibility service off until it leaves. */
    fun pause(ctx: Context, pkg: String) {
        if (!canToggle(ctx) || pausedSince(ctx) > 0) return
        prefs(ctx).edit().putLong("paused_at", System.currentTimeMillis()).putString("bank", pkg).apply()
        runCatching {
            val i = Intent(ctx, BankPauseService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }.onFailure { prefs(ctx).edit().remove("paused_at").apply(); return }
        val cur = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val left = cur.split(':').filter { it.isNotBlank() && !isOurs(ctx, it) }.joinToString(":")
        runCatching { Settings.Secure.putString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, left) }
    }

    /** Turns the accessibility service on again (also used as a safety net on start-up). */
    fun resume(ctx: Context) {
        prefs(ctx).edit().remove("paused_at").apply()
        if (!canToggle(ctx) || serviceOn(ctx)) return
        val cur = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val list = cur.split(':').filter { it.isNotBlank() } + component(ctx)
        runCatching {
            Settings.Secure.putString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.joinToString(":"))
            Settings.Secure.putInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        }
    }

    /**
     * On start-up and after an update: some phones (Honor among them) switch an app's accessibility service off when
     * the app is updated. Outside a bank pause, Nova turns its screen control back on. If it's listed as on but never
     * connected, it's switched off and on once so Android binds it again.
     */
    fun keepOn(ctx: Context) {
        if (!canToggle(ctx) || pausedSince(ctx) > 0) return
        if (!serviceOn(ctx)) { resume(ctx); return }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            runCatching {
                if (pausedSince(ctx) > 0 || com.myassistant.app.control.ScreenService.current != null || !serviceOn(ctx)) return@runCatching
                val cur = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                Settings.Secure.putString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    cur.split(':').filter { it.isNotBlank() && !isOurs(ctx, it) }.joinToString(":"))
                resume(ctx)
            }.reportTo(ctx, "تشغيل خدمة الوصول فشل")
        }, 20_000)
    }

    /** On start-up: a pause that outlived its bank visit (the phone restarted, Nova was killed) ends now. */
    fun recover(ctx: Context) {
        val since = pausedSince(ctx)
        if (since == 0L) return
        if (System.currentTimeMillis() - since > MAX_PAUSE_MS || !isBank(foreground(ctx))) resume(ctx)
        else runCatching { ctx.startForegroundService(Intent(ctx, BankPauseService::class.java)) }
    }

    /** The app in front now, from usage events (null if unknown). */
    fun foreground(ctx: Context): String? = runCatching {
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        val ev = usm.queryEvents(now - 6 * 3_600_000L, now)
        val e = UsageEvents.Event()
        var last: String? = null
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = e.packageName
        }
        last
    }.getOrNull()

    /** Checked every second while paused: true once the protection is back on. */
    internal fun tick(ctx: Context, leftAt: LongArray): Boolean {
        val since = pausedSince(ctx)
        if (since == 0L) { resume(ctx); return true }
        val now = System.currentTimeMillis()
        if (now - since > MAX_PAUSE_MS) { resume(ctx); return true }
        val fg = foreground(ctx)
        val away = fg != null && !isBank(fg) && fg != "com.android.systemui"
        val screenOff = runCatching { !ctx.getSystemService(android.os.PowerManager::class.java).isInteractive }.getOrDefault(false)
        if (!away && !screenOff) { leftAt[0] = 0; return false }
        if (leftAt[0] == 0L) leftAt[0] = now
        val home = fg != null && (fg.contains("launcher") || fg == homePackage(ctx))
        if (now - leftAt[0] >= (if (home && !screenOff) HOME_GRACE_MS else LEAVE_GRACE_MS)) { resume(ctx); return true }
        return false
    }

    private fun homePackage(ctx: Context): String? = runCatching {
        ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
    }.getOrNull()

    /** /adb: opens USB / wireless debugging for [ADB_WINDOW_MIN] minutes (the owner's own laptop), then it locks again. */
    fun openAdb(ctx: Context): String {
        if (!DeviceOwner.isOwner(ctx)) return "نوفا مش مدير الجهاز على الموبايل ده."
        prefs(ctx).edit().putLong("adb_until", System.currentTimeMillis() + ADB_WINDOW_MIN * 60_000).putBoolean("adb_manual", true).apply()
        val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
        runCatching { dpm.clearUserRestriction(DeviceOwner.admin(ctx), "no_debugging_features") }
        RelockWorker.schedule(ctx, ADB_WINDOW_MIN + 1)
        return "خيارات المطوّر والـ USB debugging مفتوحين لمدة $ADB_WINDOW_MIN دقيقة، وبعدها بيتقفلوا لوحدهم."
    }

    // ---------- one-time setup (the adb grant) ----------

    fun manualAdb(ctx: Context) = prefs(ctx).getBoolean("adb_manual", false)

    fun adbOpenUntil(ctx: Context): Long = prefs(ctx).getLong("adb_until", 0).takeIf { it > System.currentTimeMillis() } ?: 0

    /** Closes debugging again (the grant is in, or the window ran out). */
    fun closeAdb(ctx: Context) {
        prefs(ctx).edit().remove("adb_until").remove("adb_manual").apply()
        if (!DeviceOwner.isOwner(ctx)) return
        val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
        runCatching { dpm.addUserRestriction(DeviceOwner.admin(ctx), "no_debugging_features") }
    }

    /** /bank: ready, or opens debugging for a few minutes and says how to give the permission. */
    fun setup(ctx: Context): String {
        if (canToggle(ctx)) {
            if (!manualAdb(ctx)) closeAdb(ctx)
            return "✅ جاهز: أول ما تفتح تطبيق بنك (إنستاباي، المشرق …) نوفا بتوقف خدمة إمكانية الوصول، وبترجعها لوحدها " +
                "بعد ما تخرج منه بـ٨ ثواني (أو بعد نص ساعة بالكتير). لو البنك طلّع رسالة الخطأ، اقفله خالص وافتحه تاني."
        }
        if (!DeviceOwner.isOwner(ctx)) return "نوفا مش مدير الجهاز على الموبايل ده، فمقدرش أفتح الـ USB debugging."
        val until = System.currentTimeMillis() + ADB_WINDOW_MIN * 60_000
        prefs(ctx).edit().putLong("adb_until", until).apply()
        val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
        runCatching { dpm.clearUserRestriction(DeviceOwner.admin(ctx), "no_debugging_features") }
        RelockWorker.schedule(ctx, ADB_WINDOW_MIN + 1)
        runCatching { ctx.startForegroundService(Intent(ctx, BankPauseService::class.java).setAction(BankPauseService.WATCH_GRANT)) }
        return """
            🏦 عشان البنوك تفتح، نوفا محتاجة صلاحية بتتدّي مرة واحدة بأمر adb. فتحتلك خيارات المطوّر لمدة $ADB_WINDOW_MIN دقيقة، وهتتقفل لوحدها أول ما الصلاحية توصل.

            من نفس الموبايل (Termux):
            1. الإعدادات ← خيارات المطوّر ← شغّل "تصحيح الأخطاء اللاسلكي" (Wireless debugging)، وادخل جواه ← "إقران الجهاز برمز إقران".
            2. في Termux اكتب: pkg install android-tools
            3. adb pair localhost:PORT CODE  (الـ PORT والكود من شاشة الإقران)
            4. adb connect localhost:PORT  (الـ PORT اللي ظاهر في صفحة تصحيح الأخطاء اللاسلكي نفسها)
            5. adb shell pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS

            أو من كمبيوتر بكابل USB: شغّل "تصحيح أخطاء USB" ونفّذ الأمر رقم 5 بس.
            لما تخلص اكتب /bank تاني تتأكد إنه جاهز.
        """.trimIndent()
    }
}

/** Keeps Nova alive while its accessibility service is off for a bank app, and turns it back on when the bank app leaves. */
class BankPauseService : Service() {
    companion object {
        const val WATCH_GRANT = "watch_grant"
        private const val CHANNEL = "bank_pause"
        private const val NOTE_ID = 4711
    }

    @Volatile private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val grant = intent?.action == WATCH_GRANT
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "البنوك", NotificationManager.IMPORTANCE_LOW))
        val text = if (grant) "خيارات المطوّر مفتوحة لحد ما صلاحية البنوك توصل" else "حماية نوفا واقفة وانت في تطبيق البنك، وهترجع أول ما تخرج منه"
        val n = androidx.core.app.NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock).setContentTitle("نوفا").setContentText(text)
            .setOngoing(true).build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        runCatching { ServiceCompat.startForeground(this, NOTE_ID, n, type) }.onFailure { stopSelf(); return START_NOT_STICKY }
        if (running) return START_STICKY
        running = true
        Thread {
            val leftAt = longArrayOf(0)
            try {
                while (running) {
                    Thread.sleep(1000)
                    val paused = BankPause.pausedSince(this) > 0
                    // Debugging window: closed as soon as the grant is in, or when it runs out.
                    if (BankPause.canToggle(this) && BankPause.adbOpenUntil(this) > 0 && !BankPause.manualAdb(this)) BankPause.closeAdb(this)
                    if (!paused && BankPause.adbOpenUntil(this) == 0L) {
                        if (prefsHasAdb()) BankPause.closeAdb(this)
                        break
                    }
                    if (paused && BankPause.tick(this, leftAt)) {
                        if (BankPause.adbOpenUntil(this) == 0L) break
                    }
                }
            } catch (_: InterruptedException) {
            } finally {
                running = false
                if (BankPause.pausedSince(this) > 0) runCatching { BankPause.resume(this) }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }.start()
        return START_STICKY
    }

    /** The window ran out while nothing else kept the service: make sure debugging is closed again. */
    private fun prefsHasAdb() = getSharedPreferences("bank_pause", MODE_PRIVATE).contains("adb_until")

    override fun onDestroy() {
        running = false
        // Never leave the phone without its protection because this service died.
        if (BankPause.pausedSince(this) > 0) BankPause.resume(this)
        super.onDestroy()
    }
}
