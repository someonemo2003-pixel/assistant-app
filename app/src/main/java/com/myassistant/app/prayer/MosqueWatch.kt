package com.myassistant.app.prayer

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.location.Location
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import com.myassistant.app.AssistantApp
import com.myassistant.app.core.Notices
import com.myassistant.app.core.wakeAt
import com.myassistant.app.health.Health
import com.myassistant.app.reminders.ReminderStore
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File

/** Being in a mosque for one prayer. [left] = the user was seen outside after it, so [last] is close to when they left. */
data class MosqueVisit(val prayer: Prayer, val name: String?, val adhan: Long, val arrive: Long, val last: Long, val left: Boolean)

/** Places the user answered about, and time spent in mosques. Kept on the phone, in a file of its own. Blocking. */
class MosqueStore private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "mosques.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE places (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, lat REAL NOT NULL, lng REAL NOT NULL, mosque INTEGER NOT NULL, at INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE visits (day TEXT NOT NULL, prayer TEXT NOT NULL, name TEXT, adhan INTEGER NOT NULL, arrive INTEGER NOT NULL, " +
                "last INTEGER NOT NULL, left INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(day, prayer))",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun answer(name: String?, lat: Double, lng: Double, mosque: Boolean): Long =
        writableDatabase.insert("places", null, ContentValues().apply {
            put("name", name); put("lat", lat); put("lng", lng); put("mosque", if (mosque) 1 else 0); put("at", System.currentTimeMillis())
        })

    fun places(): List<MosqueStay.Known> = readableDatabase.rawQuery("SELECT id, name, lat, lng, mosque FROM places", null).use { c ->
        buildList { while (c.moveToNext()) add(MosqueStay.Known("m:${c.getLong(0)}", c.getString(1), c.getDouble(2), c.getDouble(3), MosqueStay.MOSQUE_RADIUS, c.getInt(4) == 1)) }
    }

    fun save(day: String, v: MosqueVisit) {
        writableDatabase.insertWithOnConflict("visits", null, ContentValues().apply {
            put("day", day); put("prayer", v.prayer.key); put("name", v.name); put("adhan", v.adhan)
            put("arrive", v.arrive); put("last", v.last); put("left", if (v.left) 1 else 0)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun visits(day: String): List<MosqueVisit> =
        readableDatabase.rawQuery("SELECT prayer, name, adhan, arrive, last, left FROM visits WHERE day = ? ORDER BY adhan", arrayOf(day)).use { c ->
            buildList {
                while (c.moveToNext()) Prayer.of(c.getString(0))?.let { add(MosqueVisit(it, c.getString(1), c.getLong(2), c.getLong(3), c.getLong(4), c.getInt(5) == 1)) }
            }
        }

    companion object {
        @Volatile private var instance: MosqueStore? = null
        fun get(ctx: Context) = instance ?: synchronized(this) { instance ?: MosqueStore(ctx.applicationContext).also { instance = it } }
    }
}

/**
 * Follows where the user is around each adhan: one location reading every ~5 minutes from shortly before it to an hour
 * after (Android may space them out), plus the ordinary place fixes until the prayer's time ends. Enough minutes in a
 * known mosque → [Prayers.onStay] records it. A mosque Nova doesn't know is asked about once. Everything is looked up
 * on the phone. Its readings never reach PlaceTracker, so they can't disturb "is the user driving?".
 */
object MosqueWatch {
    private const val MIN = 60_000L
    private const val EVERY = 5 * MIN
    private const val AFTER = 60 * MIN
    /** A reading older than this says nothing about now. */
    private const val FRESH = 12 * MIN
    /** The same limit as PlaceTracker.movingFast (m/s). */
    private const val DRIVING = 5.5f
    private const val ASK_ID = 7160
    const val ACTION_WATCH = "com.myassistant.app.PRAYER_WATCH"
    const val ACTION_YES = "com.myassistant.app.MOSQUE_YES"
    const val ACTION_NO = "com.myassistant.app.MOSQUE_NO"

    /** What is being followed now. Not in the backup: it means nothing on another phone or another day. */
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("mosque_now", Context.MODE_PRIVATE)

    private fun setting(ctx: Context, key: String): String =
        runCatching { (ctx.applicationContext as AssistantApp).graph.modules.settingJson("prayer", key) }.getOrDefault("null").trim('"')

    fun on(ctx: Context): Boolean = setting(ctx, "detect") != "false" &&
        Health.granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION) && Health.granted(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    fun minStay(ctx: Context): Int = setting(ctx, "min_stay").toIntOrNull()?.coerceIn(5, 15) ?: 5

    // ---------- when to look ----------

    private fun pi(ctx: Context, code: Int, p: Prayer, adhan: Long, end: Long, start: Boolean) = PendingIntent.getBroadcast(
        ctx, code,
        Intent(ctx, PrayerReceiver::class.java).setAction(ACTION_WATCH).putExtra("p", p.key).putExtra("adhan", adhan).putExtra("end", end).putExtra("start", start),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun wake(ctx: Context, at: Long, pi: PendingIntent) {
        runCatching { ctx.getSystemService(AlarmManager::class.java).wakeAt(at, pi) }
    }

    /** With every "next adhan" alarm: start following shortly before it (Friday Dhuhr: people come early). */
    fun arm(ctx: Context, p: Prayer, adhan: Long, end: Long, friday: Boolean) {
        if (!on(ctx)) { stop(ctx); return }
        resume(ctx)
        if (prefs(ctx).getLong("adhan", 0) == adhan) return // already following it
        val start = adhan - (if (p == Prayer.DHUHR && friday) 40 else 10) * MIN
        wake(ctx, maxOf(start, System.currentTimeMillis() + 5_000), pi(ctx, 7104, p, adhan, end, start = true))
    }

    /** A restart of the phone drops the alarms: the prayer being followed goes on from here, before or after its adhan. */
    private fun resume(ctx: Context) {
        val pr = prefs(ctx)
        val p = Prayer.of(pr.getString("p", null) ?: return) ?: return
        val adhan = pr.getLong("adhan", 0); val end = pr.getLong("end", 0); val now = System.currentTimeMillis()
        if (now >= minOf(adhan + AFTER, end)) return
        val going = PendingIntent.getBroadcast(ctx, 7103, Intent(ctx, PrayerReceiver::class.java).setAction(ACTION_WATCH), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)
        if (going == null) wake(ctx, now + 5_000, pi(ctx, 7103, p, adhan, end, start = false))
    }

    /** Switched off: no more readings, and no question left waiting. */
    @Synchronized
    private fun stop(ctx: Context) {
        if (prefs(ctx).all.isEmpty()) return
        prefs(ctx).edit { clear() }
        ctx.getSystemService(NotificationManager::class.java).cancel(ASK_ID)
    }

    fun onAlarm(ctx: Context, p: Prayer, adhan: Long, end: Long, start: Boolean) {
        if (!on(ctx)) { stop(ctx); return }
        if (start) begin(ctx, p, adhan, end)
        if (prefs(ctx).getLong("adhan", 0) != adhan) return // the next prayer has taken over
        if (!Prayers.follow(ctx, p, adhan)) { stop(ctx); return } // the module may have switched it off meanwhile
        val now = System.currentTimeMillis()
        if (now + EVERY <= minOf(adhan + AFTER, end)) wake(ctx, now + EVERY, pi(ctx, 7103, p, adhan, end, start = false))
        runBlocking { runCatching { Health.currentLocation(ctx, 15_000) }.getOrNull() }?.let { onLocation(ctx, it) }
    }

    @Synchronized
    private fun begin(ctx: Context, p: Prayer, adhan: Long, end: Long) {
        val pr = prefs(ctx)
        val old = pr.getLong("adhan", 0)
        if (old == adhan) return
        pr.edit {
            // The last prayer can still be prayed until its own time ends, so it is followed until then too.
            if (old != 0L) putString("p0", pr.getString("p", null)).putLong("adhan0", old).putLong("end0", pr.getLong("end", 0))
            // The stay itself carries over: someone may sit in the mosque from Maghrib to Isha.
            putString("p", p.key).putLong("adhan", adhan).putLong("end", end)
        }
    }

    // ---------- where the user is ----------

    /** [mosque]: in a known mosque or not; null = no recent reading, or one odd reading in the middle of a stay. */
    data class Seen(val mosque: Boolean?, val driving: Boolean)

    /** What the latest reading says. Null = [adhan] isn't being followed. Takes no lock: [Prayers] calls it under its own. */
    fun seen(ctx: Context, adhan: Long): Seen? {
        val p = prefs(ctx)
        if (!on(ctx) || (p.getLong("adhan", 0) != adhan && p.getLong("adhan0", 0) != adhan)) return null
        val age = SystemClock.elapsedRealtime() - p.getLong("fixUp", Long.MIN_VALUE / 2)
        val s = Stay.of(p.getString("stay", null))
        return Seen(
            mosque = if (age !in 0..FRESH || (s != null && s.sure && s.missed)) null else s?.sure ?: false,
            driving = age in 0..EVERY + MIN && p.getFloat("speed", 0f) > DRIVING,
        )
    }

    /** Every reading, from here or from the ordinary place tracking. */
    @Synchronized
    fun onLocation(ctx: Context, loc: Location) {
        val pr = prefs(ctx)
        val followed = listOf("0", "").mapNotNull { n ->
            Prayer.of(pr.getString("p$n", null) ?: "")?.let { Triple(it, pr.getLong("adhan$n", 0), pr.getLong("end$n", 0)) }
        }
        if (followed.isEmpty()) return
        val nowUp = SystemClock.elapsedRealtime(); val up = loc.elapsedRealtimeNanos / 1_000_000
        // The phone may hand back an old position; the time comes from the reading's age, not from its own clock.
        if (!on(ctx) || nowUp - up !in 0..2 * MIN || !loc.hasAccuracy() || loc.accuracy > MosqueStay.MAX_ACCURACY) return
        // Not newer than the last one looked at (a counter ahead of now is from before a restart).
        if (pr.getLong("fixUp", -1) in up..nowUp) return
        val fix = Fix(System.currentTimeMillis() - (nowUp - up), up, loc.latitude, loc.longitude, loc.accuracy, if (loc.hasSpeed()) loc.speed else 0f)
        val open = followed.filter { fix.at < it.third }
        if (open.isEmpty()) return
        if (!Prayers.follow(ctx, open.last().first, open.last().second)) { stop(ctx); return }
        val before = Stay.of(pr.getString("stay", null))
        val stay = MosqueStay.next(before, fix, MosqueStay.spot(fix, known(ctx), map(ctx)))
        pr.edit { putLong("fixUp", up).putFloat("speed", fix.speed).putString("stay", stay?.json()) }
        for ((p, adhan, end) in open) onStay(ctx, p, adhan, end, fix, before, stay)
    }

    private fun onStay(ctx: Context, p: Prayer, adhan: Long, end: Long, fix: Fix, before: Stay?, stay: Stay?) {
        val up = fix.up
        if (before != null && before.sure && (stay == null || stay.arriveUp != before.arriveUp))
            saveVisit(ctx, p, adhan, before, left = up - before.lastUp in 0..MosqueStay.MAX_GAP_MS) // after a long silence nobody saw them leave
        if (stay == null || fix.at < adhan) return
        if (!stay.sure) { if (MosqueStay.worthAsking(stay, adhan, minStay(ctx))) ask(ctx, p, adhan, stay); return }
        if (stay.missed) return
        Prayers.onStay(ctx, p, adhan, end, stay.minutesAfter(adhan), stay.arriveAt)
        saveVisit(ctx, p, adhan, stay, left = false)
    }

    /** Kept only for a prayer recorded in the mosque; a later visit during the same prayer's time doesn't replace it. */
    private fun saveVisit(ctx: Context, p: Prayer, adhan: Long, s: Stay, left: Boolean) {
        val day = Prayers.dayKey(adhan)
        if (s.lastAt <= adhan || HabitStore.get(ctx).status(day, p) != PrayerStatus.MOSQUE) return
        val store = MosqueStore.get(ctx)
        if (store.visits(day).any { it.prayer == p && it.arrive != s.arriveAt }) return
        store.save(day, MosqueVisit(p, s.name, adhan, s.arriveAt, s.lastAt, left))
    }

    private fun known(ctx: Context): List<MosqueStay.Known> =
        ReminderStore.get(ctx).places().map { MosqueStay.Known("p:${it.name}", it.name, it.lat, it.lng, it.radius, MosqueStay.isMosqueName(it.name)) } +
            MosqueStore.get(ctx).places()

    private var mapCache: Pair<Long, List<MosqueStay.Mapped>>? = null

    /** The module's list of mosques, read from its folder; empty while the module isn't there. */
    private fun map(ctx: Context): List<MosqueStay.Mapped> {
        val f = File(ctx.filesDir, "modules/prayer/current/mosques.tsv")
        val stamp = f.lastModified()
        mapCache?.takeIf { it.first == stamp }?.let { return it.second }
        return (runCatching { MosqueStay.parseMap(f.readText()) }.getOrNull() ?: emptyList()).also { mapCache = stamp to it }
    }

    // ---------- a mosque Nova doesn't know ----------

    private fun ask(ctx: Context, p: Prayer, adhan: Long, s: Stay) {
        val pr = prefs(ctx)
        val today = Prayers.dayKey(System.currentTimeMillis())
        // The same stay goes on: the answer should count all of it.
        val waiting = pr.getString("question", null)?.let { JSONObject(it) }
        if (waiting != null && waiting.optLong("adhan") == adhan && Stay.of(waiting.optString("stay"))?.arriveUp == s.arriveUp) {
            pr.edit { putString("question", waiting.put("stay", s.json()).toString()) }
            return
        }
        if (setting(ctx, "ask") == "false" || pr.getString("asked", null) == today) return
        if (!Notices.ready(ctx, Prayers.CHANNEL, "الصلاة", high = true)) return
        pr.edit { putString("asked", today).putString("question", JSONObject().put("p", p.key).put("adhan", adhan).put("stay", s.json()).toString()) }
        fun button(action: String, code: Int) = PendingIntent.getBroadcast(
            ctx, code, Intent(ctx, PrayerReceiver::class.java).setAction(action).putExtra("adhan", adhan),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        Notices.post(ctx, ASK_ID, NotificationCompat.Builder(ctx, Prayers.CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (s.name != null) "إنت في ${s.name}؟" else "إنت في جامع؟")
            .setContentText("لو أيوه، هسجّل صلاة ${p.ar} في الجامع، والمرة الجاية من غير سؤال.")
            .addAction(0, "أيوه، جامع", button(ACTION_YES, 7105))
            .addAction(0, "لأ", button(ACTION_NO, 7106))
            .setAutoCancel(true)
            .build())
    }

    @Synchronized
    fun onAnswer(ctx: Context, adhan: Long, yes: Boolean) {
        ctx.getSystemService(NotificationManager::class.java).cancel(ASK_ID)
        val pr = prefs(ctx)
        val q = pr.getString("question", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        if (q.optLong("adhan") != adhan) return
        pr.edit { remove("question") }
        val s = Stay.of(q.optString("stay")) ?: return
        val p = Prayer.of(q.optString("p")) ?: return
        if (!on(ctx) || !Prayers.follow(ctx, p, adhan)) { stop(ctx); return } // switched off since the question
        val id = MosqueStore.get(ctx).answer(s.name, s.lat, s.lng, yes)
        val current = Stay.of(pr.getString("stay", null))?.takeIf { it.arriveUp == s.arriveUp }
        if (!yes) { if (current != null) pr.edit { remove("stay") }; return }
        // Still there: from now on it counts as a known mosque, from when they arrived.
        val known = (current ?: s).copy(sure = true, key = "m:$id")
        if (current != null) pr.edit { putString("stay", known.json()) }
        // A late "yes" still counts: the stay itself was during the prayer's time. If the user asked for more minutes
        // since then, the next readings record it.
        if (known.minutesAfter(adhan) < minStay(ctx)) return
        Prayers.recordMosque(ctx, p, adhan)
        saveVisit(ctx, p, adhan, known, left = false)
    }
}
