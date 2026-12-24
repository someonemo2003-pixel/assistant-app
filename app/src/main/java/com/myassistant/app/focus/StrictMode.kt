package com.myassistant.app.focus

import androidx.core.content.edit
import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.telecom.TelecomManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myassistant.app.admin.DeviceOwner
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * The strict mode: like the prayer lock, a screen you can't leave for the time you chose, except for calls, WhatsApp
 * and Telegram. It can't be ended early (that's the point); it ends by itself when the time is up.
 */
object StrictMode {
    /** Ready-made lengths (minutes → label). */
    val PRESETS = listOf(15 to "ربع ساعة", 30 to "نص ساعة", 60 to "ساعة", 90 to "ساعة ونص", 120 to "ساعتين", 180 to "3 ساعات", 240 to "4 ساعات")
    const val MAX_MINUTES = 8 * 60

    private val CHAT_PKGS = listOf(
        "com.whatsapp", "com.whatsapp.w4b",
        "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram",
    )
    private val CALL_PKGS = listOf("com.android.server.telecom", "com.android.incallui", "com.android.dialer", "com.google.android.dialer",
        "com.hihonor.contacts", "com.huawei.contacts", "com.android.contacts",
        "com.samsung.android.dialer", "com.samsung.android.app.contacts", "com.samsung.android.incallui")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("strict_mode", Context.MODE_PRIVATE)

    fun until(ctx: Context): Long = prefs(ctx).getLong("until", 0L)
    fun active(ctx: Context) = until(ctx) > System.currentTimeMillis()
    fun leftMs(ctx: Context) = (until(ctx) - System.currentTimeMillis()).coerceAtLeast(0)

    fun dialer(ctx: Context): String? = runCatching { ctx.getSystemService(TelecomManager::class.java).defaultDialerPackage }.getOrNull()

    fun allowWhatsApp(ctx: Context) = prefs(ctx).getBoolean("whatsapp", true)
    /** Telegram is never part of a strict mode that a search for adult content started (that's where it leads). */
    fun allowTelegram(ctx: Context) = prefs(ctx).getBoolean("telegram", true) && !punished(ctx)
    fun punished(ctx: Context) = prefs(ctx).getLong("punish_until", 0L) > System.currentTimeMillis()
    fun extraApps(ctx: Context): List<String> = prefs(ctx).getStringSet("extra", emptySet()).orEmpty().toList()

    /** From the module's settings: which chat apps, plus other apps by name (e.g. "القرآن"). Unknown names are returned. */
    fun configure(ctx: Context, whatsapp: Boolean, telegram: Boolean, extraNames: List<String>, quran: Boolean = true, docs: Boolean = true): List<String> {
        val pm = ctx.packageManager
        val launchable = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val found = mutableSetOf<String>()
        // Built-in: any Quran app, and Honor Docs (found by name, whatever the exact app is).
        launchable.forEach { r ->
            val label = r.loadLabel(pm).toString().lowercase()
            val pkg = r.activityInfo.packageName.lowercase()
            if (quran && (Regex("قرآن|قران|مصحف|quran|mushaf|koran").containsMatchIn(label) || Regex("quran|mushaf|koran").containsMatchIn(pkg))) found += r.activityInfo.packageName
            if (docs && (label == "docs" || "honor docs" in label || label == "المستندات" || "مستندات" in label ||
                    Regex("hihonor.*(docs|office)|honor.*(docs|office)|huawei.*(docs|office)").containsMatchIn(pkg))) found += r.activityInfo.packageName
        }
        val unknown = mutableListOf<String>()
        extraNames.map { it.trim() }.filter { it.isNotBlank() }.forEach { name ->
            val n = name.lowercase()
            val hit = launchable.firstOrNull { it.loadLabel(pm).toString().lowercase() == n || it.activityInfo.packageName == name }
                ?: launchable.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(n) }
            if (hit != null) found += hit.activityInfo.packageName else unknown += name
        }
        // Never: browsers, YouTube, social apps — the point is focus.
        val banned = Regex("(chrome|browser|emmx|firefox|opera|youtube|facebook|instagram|tiktok|musically|twitter|snapchat|reddit)")
        prefs(ctx).edit {
            putBoolean("configured", true).putBoolean("whatsapp", whatsapp).putBoolean("telegram", telegram)
                .putStringSet("extra", found.filterNot { banned.containsMatchIn(it) }.toSet())
        }
        return unknown + found.filter { banned.containsMatchIn(it) }.map { "$it (مش مسموح في الوضع الحازم)" }
    }

    /** What may be used during the strict mode (installed ones only). */
    fun allowed(ctx: Context): List<String> {
        val pm = ctx.packageManager
        fun installed(p: String) = runCatching { pm.getPackageInfo(p, 0); true }.getOrDefault(false)
        val chats = CHAT_PKGS.filter { (it.startsWith("com.whatsapp") && allowWhatsApp(ctx)) || (!it.startsWith("com.whatsapp") && allowTelegram(ctx)) }
        return (listOf(ctx.packageName) + listOfNotNull(dialer(ctx)) + CALL_PKGS + chats + extraApps(ctx)).distinct()
            .filter { it == ctx.packageName || installed(it) }
    }

    // ---- daily sessions (from the module's settings), on exact alarms ----

    fun setSessions(ctx: Context, list: org.json.JSONArray) {
        prefs(ctx).edit { putString("sessions", list.toString()) }
        scheduleNext(ctx)
    }

    private fun sessions(ctx: Context): List<Triple<Int, Int, Set<Int>>> = runCatching {
        val a = org.json.JSONArray(prefs(ctx).getString("sessions", "[]"))
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val m = Regex("^(\\d{1,2})[:.](\\d{2})").find(o.optString("at"))?.groupValues ?: return@mapNotNull null
            val days = o.optJSONArray("days")?.let { d -> (0 until d.length()).map { d.optInt(it) }.toSet() }.orEmpty()
            Triple(m[1].toInt() * 60 + m[2].toInt(), o.optInt("minutes", 60).coerceIn(1, MAX_MINUTES), days)
        }
    }.getOrDefault(emptyList())

    /** The next warning (5 minutes before) or start, as an exact alarm. */
    fun scheduleNext(ctx: Context) {
        val am = ctx.getSystemService(android.app.AlarmManager::class.java)
        val now = System.currentTimeMillis()
        var best: Triple<Long, String, Int>? = null
        for ((at, minutes, days) in sessions(ctx)) for (d in 0..7) {
            val c = java.util.Calendar.getInstance().apply {
                add(java.util.Calendar.DAY_OF_YEAR, d)
                set(java.util.Calendar.HOUR_OF_DAY, at / 60); set(java.util.Calendar.MINUTE, at % 60)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            }
            if (days.isNotEmpty() && (c.get(java.util.Calendar.DAY_OF_WEEK) - 1) !in days) continue
            val start = c.timeInMillis
            val warn = start - 5 * 60_000L
            val next = when { warn > now + 1000 -> Triple(warn, "warn", minutes); start > now + 1000 -> Triple(start, "start", minutes); else -> null }
            val cur = best
            if (next != null && (cur == null || next.first < cur.first)) best = next
            if (next != null) break
        }
        val b = best
        val pi = android.app.PendingIntent.getBroadcast(ctx, 7070,
            Intent(ctx, StrictReceiver::class.java).putExtra("kind", b?.second).putExtra("minutes", b?.third ?: 0).putExtra("at", b?.first ?: 0L),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        if (b == null) { am.cancel(pi); return }
        runCatching {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, b.first, pi)
            else am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, b.first, pi)
        }
    }

    fun statusJson(ctx: Context): JSONObject = JSONObject().put("active", active(ctx)).put("until", until(ctx))
        .put("left_minutes", if (active(ctx)) leftMs(ctx) / 60000 + 1 else 0)
        .put("whatsapp", allowWhatsApp(ctx)).put("telegram", allowTelegram(ctx)).put("extra", org.json.JSONArray(extraApps(ctx)))

    /** Starts it (or makes it longer: the new end is never earlier than the current one). */
    fun start(ctx: Context, minutes: Int, punish: Boolean = false): Long {
        // First time (module never set it up): the defaults — WhatsApp, Telegram, the Quran app, Honor Docs.
        if (!prefs(ctx).getBoolean("configured", false)) runCatching { configure(ctx, true, true, emptyList()) }
        val m = minutes.coerceIn(1, MAX_MINUTES)
        val end = maxOf(until(ctx), System.currentTimeMillis() + m * 60_000L)
        val ed = prefs(ctx).edit().putLong("until", end).putLong("started", System.currentTimeMillis())
        if (punish) ed.putLong("punish_until", end)
        ed.commit()
        runCatching { DeviceOwner.lockProfiles(ctx) } // clock locked while it runs
        show(ctx)
        return end
    }

    fun show(ctx: Context) {
        ctx.startActivity(Intent(ctx, StrictLockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    private var lastShow = 0L

    /** From the screen watcher: during the strict mode, anything that isn't allowed brings the lock back. */
    fun guard(ctx: Context, pkg: String) {
        if (!active(ctx)) return
        if (pkg == "com.android.systemui" || pkg == "android" || pkg.contains("inputmethod") || pkg.contains("keyboard")) return
        if (pkg in allowed(ctx)) return
        val now = SystemClock.uptimeMillis()
        if (now - lastShow < 1500) return
        lastShow = now
        show(ctx)
    }

    fun label(minutes: Int): String = PRESETS.firstOrNull { it.first == minutes }?.second ?: when {
        minutes % 60 == 0 -> "${minutes / 60} ساعات"
        minutes > 60 -> "${minutes / 60} ساعة و${minutes % 60} دقيقة"
        else -> "$minutes دقيقة"
    }
}

class StrictReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val minutes = intent.getIntExtra("minutes", 60)
        val late = System.currentTimeMillis() - intent.getLongExtra("at", 0L) > 3 * 60_000L
        when (intent.getStringExtra("kind")) {
            "warn" -> if (!late) runCatching {
                com.myassistant.app.terminal.Termux.notifyDone(ctx, "الوضع الحازم بعد 5 دقايق", "هيبدأ لمدة ${StrictMode.label(minutes)}. خلّص اللي في إيدك.")
            }
            "start" -> if (!late) StrictMode.start(ctx, minutes)
        }
        StrictMode.scheduleNext(ctx)
    }
}

class StrictLockActivity : ComponentActivity() {
    private var finished = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!StrictMode.active(this)) { finish(); return }
        // No setShowWhenLocked: the phone's own PIN/password must always come first.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() = Unit })
        enterLockTask()
        val ctx = this
        val apps = StrictMode.allowed(this)
        setContent { LunarTheme { androidx.compose.foundation.layout.Box { SkyBackdrop()
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(Unit) {
                while (true) {
                    now = System.currentTimeMillis()
                    if (!StrictMode.active(ctx)) { done(); break }
                    delay(1000)
                }
            }
            val left = ((StrictMode.until(ctx) - now) / 1000).coerceAtLeast(0)
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("الوضع الحازم", style = Lunar.type.display, color = Lunar.colors.text)
                Spacer(Modifier.height(8.dp))
                Text("ركّز. المسموح بس هو اللي تحت.", color = Lunar.colors.textMuted, fontSize = 16.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(28.dp))
                Text(
                    if (left >= 3600) "%d:%02d:%02d".format(left / 3600, left % 3600 / 60, left % 60) else "%02d:%02d".format(left / 60, left % 60),
                    color = Lunar.colors.silver, fontSize = 56.sp, fontWeight = FontWeight.Light,
                )
                Text("فاضل", color = Lunar.colors.textMuted, fontSize = 14.sp)
                Spacer(Modifier.height(36.dp))
                val colors = ButtonKind.Quiet
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LunarButton(onClick = { openDialer() }, kind = colors, modifier = Modifier.weight(1f).height(56.dp)) { Text("📞 مكالمة", fontSize = 16.sp) }
                    if (apps.any { it.startsWith("com.whatsapp") }) LunarButton(onClick = { open(listOf("com.whatsapp", "com.whatsapp.w4b")) }, kind = colors,
                        modifier = Modifier.weight(1f).height(56.dp)) { Text("واتساب", fontSize = 16.sp) }
                    if (apps.any { "telegram" in it || "challegram" in it }) LunarButton(onClick = {
                        open(listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram"))
                    }, kind = colors, modifier = Modifier.weight(1f).height(56.dp)) { Text("تليجرام", fontSize = 16.sp) }
                }
                val extra = StrictMode.extraApps(ctx).mapNotNull { p ->
                    runCatching { p to packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() }.getOrNull()
                }
                if (extra.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        extra.take(3).forEach { (p, label) ->
                            LunarButton(onClick = { open(listOf(p)) }, kind = colors, modifier = Modifier.weight(1f).height(50.dp)) { Text(label, fontSize = 14.sp, maxLines = 1) }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                QuranCard(colors)
                Spacer(Modifier.height(16.dp))
                Text("مينفعش يتلغي قبل ما الوقت يخلص.", color = Lunar.colors.textFaint, fontSize = 13.sp)
            }
        } } }
    }

    /** 🎧 The Quran mp3s, played by Nova itself (keeps going while you're in WhatsApp etc.). */
    @androidx.compose.runtime.Composable
    private fun QuranCard(colors: ButtonKind) {
        val ctx = this
        LaunchedEffect(Unit) { if (QuranPlayer.tracks.isEmpty()) QuranPlayer.load(ctx) }
        val tracks = QuranPlayer.tracks
        Column(
            Modifier.fillMaxWidth().glass(Lunar.shapes.panel).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (tracks.isEmpty()) {
                Text("🎧 القرآن", color = Lunar.colors.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("حط ملفات الـmp3 في فولدر اسمه «Quran» أو «قرآن» (في التنزيلات أو الموسيقى) وهتظهر هنا.",
                    color = Lunar.colors.textMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
                return@Column
            }
            Text(QuranPlayer.current?.title ?: "🎧 القرآن — ${tracks.size} ملف", color = Lunar.colors.text, fontSize = 16.sp,
                fontWeight = FontWeight.Medium, maxLines = 1, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LunarButton(onClick = { QuranPlayer.prev(ctx) }, kind = colors, modifier = Modifier.height(48.dp)) { Text("⏮", fontSize = 18.sp) }
                LunarButton(onClick = { QuranPlayer.toggle(ctx) }, kind = colors, modifier = Modifier.height(48.dp).weight(1f)) {
                    Text(if (QuranPlayer.playing) "⏸ وقّف" else "▶ شغّل", fontSize = 16.sp)
                }
                LunarButton(onClick = { QuranPlayer.next(ctx) }, kind = colors, modifier = Modifier.height(48.dp)) { Text("⏭", fontSize = 18.sp) }
            }
            // 🎧 Bluetooth: where the sound goes, and a button to turn Bluetooth on (Quick Settings is off in the lock).
            var btTick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
            LaunchedEffect(btTick) {
                while (true) { QuranPlayer.refreshHeadset(ctx); kotlinx.coroutines.delay(3000) }
            }
            Spacer(Modifier.height(8.dp))
            val hs = QuranPlayer.headset
            if (hs != null) Text("🎧 شغال على $hs", color = Lunar.colors.success, fontSize = 13.sp)
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🔊 من سماعة الموبايل", color = Lunar.colors.textMuted, fontSize = 13.sp)
                Spacer(Modifier.width(8.dp))
                LunarButton(kind = ButtonKind.Ghost, onClick = {
                    val ok = QuranPlayer.turnOnBluetooth(ctx); btTick++
                    android.widget.Toast.makeText(ctx, if (ok) "البلوتوث اشتغل — شغّل السماعة وهتتوصل لوحدها" else "مقدرتش أشغّل البلوتوث", android.widget.Toast.LENGTH_SHORT).show()
                }) { Text(if (QuranPlayer.bluetoothOn(ctx)) "مستني السماعة…" else "شغّل البلوتوث", color = Lunar.colors.accent, fontSize = 13.sp) }
            }
        }
    }

    private fun enterLockTask() {
        if (!DeviceOwner.isOwner(this)) return
        runCatching {
            val dpm = getSystemService(DevicePolicyManager::class.java)
            val admin = DeviceOwner.admin(this)
            dpm.setLockTaskPackages(admin, StrictMode.allowed(this).toTypedArray())
            if (Build.VERSION.SDK_INT >= 28) {
                // KEYGUARD: without it, lock task turns the PIN screen off. No NOTIFICATIONS: Android only takes it together
                // with HOME and otherwise throws, which would drop every flag here.
                dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS or
                    DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD)
            }
            startLockTask()
        }
    }

    private fun open(pkgs: List<String>) {
        for (p in pkgs) {
            val i = packageManager.getLaunchIntentForPackage(p) ?: continue
            if (runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }

    private fun openDialer() {
        runCatching { startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun done() {
        if (finished) return
        finished = true
        QuranPlayer.stop()
        runCatching { DeviceOwner.lockProfiles(applicationContext) } // clock unlocked again
        runCatching {
            val am = getSystemService(ActivityManager::class.java)
            if (am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE) stopLockTask()
        }
        finishAndRemoveTask()
    }

    override fun onResume() {
        super.onResume()
        if (!StrictMode.active(this)) { done(); return }
        // Started behind the PIN screen, lock task may have been refused: enter it once the phone is unlocked.
        if (getSystemService(ActivityManager::class.java).lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) enterLockTask()
    }

    /** Not device owner: leaving brings the lock back (unless it's one of the allowed apps). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!finished && !DeviceOwner.isOwner(this) && StrictMode.active(this)) {
            window.decorView.postDelayed({ if (!isFinishing) StrictMode.show(this) }, 1200)
        }
    }
}
