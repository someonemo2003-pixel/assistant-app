package com.myassistant.app.admin

import android.content.Context
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import androidx.core.content.edit
import com.myassistant.app.control.ScreenNodes
import com.myassistant.app.focus.StrictMode
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Instagram for 24 hours, once, on the owner's phone only (he asked on 31 Dec 2026). "/insta <code>" starts it: only he has
 * the code, and only its hash is here, so every other phone keeps the block. When the day ends the block is back by
 * itself. Only [PKG] itself is let through; its website, Instagram Lite, Threads and the rest of the list stay blocked.
 */
object InstagramDay {
    const val PKG = "com.instagram.android"
    internal const val DAY_MS = 24 * 3_600_000L

    /** The code can't start the day after this (8 Jan 2027, 00:00 UTC). */
    internal const val START_BEFORE = 1_799_366_400_000L
    private const val SALT = "nova-insta-2026-12-31:"
    private const val CODE_SHA256 = "f08e634f631060214f51fdfe5e9c8303591ccfaea2fdfc7bf3a7c89ffb2655f3"

    /** The clock setting itself right may move it back a little; more than this ends the day. */
    private const val CLOCK_SLACK_MS = 10 * 60_000L

    // In "guard", which a restore never replaces and /fresh leaves alone.
    private const val START = "insta_day_start"
    private const val START_UPTIME = "insta_day_start_uptime"
    private const val START_BOOT = "insta_day_start_boot"
    private const val OVER = "insta_day_over"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("guard", Context.MODE_PRIVATE)

    internal fun isCode(typed: String, hash: String = CODE_SHA256): Boolean {
        val code = typed.uppercase(Locale.ROOT).filter { it in 'A'..'Z' || it in '0'..'9' }
        val got = MessageDigest.getInstance("SHA-256").digest((SALT + code).toByteArray()).joinToString("") { "%02x".format(Locale.ROOT, it) }
        return got == hash
    }

    /** Whether a day that began at [start] still runs. [ranMs]: time since then by the phone's uptime, null after a restart. */
    internal fun runs(start: Long, now: Long, ranMs: Long?): Boolean =
        start > 0 && now >= start - CLOCK_SLACK_MS && now < start + DAY_MS && (ranMs == null || ranMs < DAY_MS)

    private fun boot(ctx: Context) = Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1)

    /** When the day ends (epoch ms), or 0 when it isn't running. Once it's over it stays over, whatever the clock says. */
    @Synchronized
    fun until(ctx: Context): Long {
        val p = prefs(ctx)
        val start = p.getLong(START, 0)
        if (start == 0L || p.getBoolean(OVER, false)) return 0
        val ran = if (p.getInt(START_BOOT, -1) == boot(ctx)) SystemClock.elapsedRealtime() - p.getLong(START_UPTIME, 0) else null
        if (runs(start, System.currentTimeMillis(), ran)) return start + DAY_MS
        p.edit(commit = true) { putBoolean(OVER, true) }
        return 0
    }

    fun active(ctx: Context) = until(ctx) > 0

    /** The owner blocked Instagram himself during the day: it's over. */
    @Synchronized
    fun end(ctx: Context) {
        if (active(ctx)) prefs(ctx).edit(commit = true) { putBoolean(OVER, true) }
    }

    /** Another app that calls itself Instagram: the day is for the real one only. */
    internal fun isLookalike(pkg: String, label: String?): Boolean =
        pkg != PKG && label != null &&
            (DeviceOwner.knownPkg(label) == PKG || AppLists.KNOWN[PKG].orEmpty().any { ScreenNodes.isTitle(label.trim(), it) })

    /** What "/insta" says, and whether Instagram should be downloaded now. */
    class Answer(val text: String, val download: Boolean = false)

    @Synchronized
    fun start(ctx: Context, code: String): Answer {
        val end = until(ctx)
        if (end > 0) return Answer("انستجرام مسموح لحد ${time(end)}.", download = !StoreGate.has(ctx, PKG))
        if (prefs(ctx).getLong(START, 0) > 0) return Answer("يوم انستجرام اتستخدم قبل كده، وهو لمرة واحدة بس.")
        if (!isCode(code)) return Answer("الكود مش مظبوط. اكتب /insta وبعدها الكود.")
        if (System.currentTimeMillis() >= START_BEFORE) return Answer("الكود ده انتهى.")
        if (!DeviceOwner.isOwner(ctx)) return Answer("نوفا مش مدير الجهاز على الموبايل ده، فمقدرش أرجّع الحظر لوحدي.")
        // Checked before the day is used up: the download needs the store and its screen.
        if (StoreGate.job.isLocked) return Answer("المتجر شغال على حاجة تانية. استنى تخلص وجرّب تاني. اليوم لسه ما بدأش.")
        StoreGate.notNow(ctx)?.let { return Answer("$it اليوم لسه ما بدأش.") }
        // The clock stays locked for the day, so moving it can't make the day longer.
        DeviceOwner.lockClock(ctx, true)
        if (!ctx.getSystemService(UserManager::class.java).hasUserRestriction(UserManager.DISALLOW_CONFIG_DATE_TIME)) {
            return Answer("مقدرتش أقفل ساعة الموبايل، فما بدأتش اليوم.")
        }
        val now = System.currentTimeMillis()
        val saved = prefs(ctx).edit()
            .putLong(START, now).putLong(START_UPTIME, SystemClock.elapsedRealtime()).putInt(START_BOOT, boot(ctx)).commit()
        if (!saved) { // a failed write still counts in memory: take it back
            prefs(ctx).edit { remove(START).remove(START_UPTIME).remove(START_BOOT) }
            DeviceOwner.lockClock(ctx, StrictMode.active(ctx))
            return Answer("مقدرتش أحفظ بداية اليوم. جرّب تاني.")
        }
        DeviceOwner.show(ctx, PKG)
        RelockWorker.schedule(ctx, DAY_MS / 60_000 + 1)
        return Answer("انستجرام مسموح لحد ${time(now + DAY_MS)}، وبعدها هيتشال ويتمنع تاني لوحده.", download = true)
    }

    private fun time(at: Long) = SimpleDateFormat("EEEE h:mm a", Locale.forLanguageTag("ar")).format(Date(at))
}
