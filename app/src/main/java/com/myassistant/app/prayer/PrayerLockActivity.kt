package com.myassistant.app.prayer

import com.myassistant.app.ui.lunar.*
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.telecom.TelecomManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myassistant.app.admin.DeviceOwner
import kotlinx.coroutines.delay

/**
 * The prayer lock: a full screen the user can't leave (device-owner lock task) until they confirm they prayed
 * (after [min] minutes) or [max] minutes pass. Calls and the emergency dialer stay available.
 */
class PrayerLockActivity : ComponentActivity() {

    private lateinit var prayer: Prayer
    private var adhan = 0L
    private var started = 0L
    private var finished = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prayer = Prayer.of(intent.getStringExtra("p") ?: "") ?: run { finish(); return }
        adhan = intent.getLongExtra("adhan", System.currentTimeMillis())
        started = intent.getLongExtra("started", System.currentTimeMillis())
        val minMs = intent.getIntExtra("min", 7) * 60_000L
        val maxMs = intent.getIntExtra("max", 20) * 60_000L

        // No setShowWhenLocked: the phone's own PIN/password must always come first.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() = Unit })
        enterLockTask()

        setContent { LunarTheme { androidx.compose.foundation.layout.Box { SkyBackdrop()
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(Unit) {
                while (true) {
                    now = System.currentTimeMillis()
                    if (Prayers.inMosque == adhan) { close(); break } // recorded in the mosque meanwhile
                    if (now - started >= maxMs) { done(confirmed = false); break }
                    delay(1000)
                }
            }
            val canConfirm = now - started >= minMs
            val leftToButton = ((minMs - (now - started)) / 1000).coerceAtLeast(0)
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("صلاة ${prayer.ar}", style = Lunar.type.display, color = Lunar.colors.text, fontSize = 34.sp)
                Spacer(Modifier.height(10.dp))
                Text(
                    if (canConfirm) "لما تخلص صلاتك دوس «صليت»" else "زرار «صليت» هيظهر بعد",
                    color = Lunar.colors.textMuted, fontSize = 16.sp,
                )
                Spacer(Modifier.height(30.dp))
                LunarButton(
                    onClick = { done(confirmed = true) },
                    // Disabled until the time is up (as before the redesign), but drawn at full strength so the countdown
                    // stays readable on this dark screen.
                    enabled = canConfirm,
                    dimWhenDisabled = false,
                    kind = if (canConfirm) ButtonKind.Primary else ButtonKind.Quiet,
                    modifier = Modifier.width(220.dp).height(56.dp),
                ) {
                    Text(if (canConfirm) "صليت" else "%d:%02d".format(leftToButton / 60, leftToButton % 60), fontSize = 20.sp)
                }
                Spacer(Modifier.height(24.dp))
                LunarButton(kind = ButtonKind.Ghost, onClick = { openDialer() }) { Text("مكالمة", color = Lunar.colors.textMuted, fontSize = 17.sp) }
            }
        } } }
    }

    private fun dialerPkg(): String? = runCatching { getSystemService(TelecomManager::class.java).defaultDialerPackage }.getOrNull()

    private fun enterLockTask() {
        if (!DeviceOwner.isOwner(this)) return
        runCatching {
            val dpm = getSystemService(DevicePolicyManager::class.java)
            val admin = DeviceOwner.admin(this)
            dpm.setLockTaskPackages(admin, listOfNotNull(packageName, dialerPkg(), "com.android.server.telecom").toTypedArray())
            // KEYGUARD: without it, lock task turns the phone's PIN screen off.
            dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS or
                DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD)
            startLockTask()
        }
    }

    private fun openDialer() {
        runCatching { startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun done(confirmed: Boolean) {
        if (finished) return
        finished = true
        com.myassistant.app.core.Background.run(applicationContext, "تسجيل الصلاة") {
            if (confirmed) Prayers.confirm(applicationContext, prayer)
            else Prayers.unsure(applicationContext, prayer, adhan)
        }
        leave()
    }

    /** Closes without recording anything. */
    private fun close() {
        if (finished) return
        finished = true
        leave()
    }

    private fun leave() {
        runCatching {
            val am = getSystemService(ActivityManager::class.java)
            if (am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE) stopLockTask()
        }
        finishAndRemoveTask()
    }

    /** Started behind the PIN screen, lock task may have been refused: enter it once the phone is unlocked. */
    override fun onResume() {
        super.onResume()
        if (!finished && ::prayer.isInitialized &&
            getSystemService(ActivityManager::class.java).lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) enterLockTask()
    }

    /** Not device owner: if the user leaves, bring the lock back. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!finished && !DeviceOwner.isOwner(this)) {
            startActivity(Intent(this, PrayerLockActivity::class.java).putExtras(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
    }

    companion object {
        fun start(ctx: Context, p: Prayer, adhan: Long, end: Long, min: Int, max: Int) {
            ctx.startActivity(
                Intent(ctx, PrayerLockActivity::class.java)
                    .putExtra("p", p.key).putExtra("adhan", adhan).putExtra("end", end)
                    .putExtra("min", min).putExtra("max", max).putExtra("started", System.currentTimeMillis())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }
    }
}
