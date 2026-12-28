package com.myassistant.app.prayer

import org.json.JSONObject

/** When a prayer decision is needed. */
enum class PrayerMoment(val key: String) {
    ADHAN("adhan"),     // the prayer's time just started
    RECHECK("recheck"), // a few minutes after "wait"
    UNLOCK("unlock"),   // the phone was unlocked while a lock was waiting
    HALF("half"),       // halfway through the prayer's time
    WATCH("watch"),     // shortly before the adhan: follow where the user is around this prayer?
    STAY("stay"),       // a new reading from a mosque, during the prayer's time
}

/**
 * All a decision may look at: no position and no place names. [detect]: this adhan is followed with location readings, so
 * being in a mosque is recorded after [minStay] minutes there; without them it is recorded at the adhan itself.
 */
data class PrayerFacts(
    val moment: PrayerMoment, val prayer: Prayer, val friday: Boolean,
    val atMosque: Boolean, val lockHere: Boolean, val moving: Boolean, val screenOn: Boolean,
    val detect: Boolean = false, val stayed: Int = 0, val arrivedAfter: Int = 0, val minStay: Int = 5,
) {
    fun json(): String = JSONObject().put("v", 1).put("moment", moment.key).put("prayer", prayer.key).put("friday", friday)
        .put("atMosque", atMosque).put("lockHere", lockHere).put("moving", moving).put("screenOn", screenOn)
        .put("detect", detect).put("stayed", stayed).put("arrivedAfter", arrivedAfter).put("minStay", minStay).toString()
}

sealed interface PrayerAction {
    data object Mosque : PrayerAction  // record "in the mosque"
    data object Stay : PrayerAction    // in a mosque: no lock, recorded once they stayed long enough
    data object Watch : PrayerAction   // follow this prayer
    data object Notify : PrayerAction  // only an adhan notification
    data object Hold : PrayerAction    // lock at the next unlock
    data object Remind : PrayerAction  // "you haven't prayed yet"
    data object Nothing : PrayerAction
    data class Wait(val minutes: Int) : PrayerAction
    data class Lock(val min: Int, val max: Int) : PrayerAction
}

/**
 * What to do at each prayer moment. The rules live in the prayer module (modules/prayer), so they can change without a
 * new APK; [native] is the same rules built in, used whenever the module is off, missing, broken, slow or answers
 * something the core doesn't allow. Pure: [Prayers] reads the facts and carries the action out.
 */
object PrayerPolicy {
    /** Minutes until "صليت" can be tapped, and until the lock ends by itself. */
    fun usual(p: Prayer, friday: Boolean): Pair<Int, Int> = if (p == Prayer.DHUHR && friday) 25 to 60 else 7 to 20

    /**
     * Is the user in a mosque? [seen] = the latest reading's answer, null when there is no recent or clear one. Then the
     * place tracking ([tracked], up to 20 minutes old) only holds back the lock at the adhan: it never records a
     * followed prayer, and never cancels a lock that is already waiting.
     */
    fun atMosque(moment: PrayerMoment, followed: Boolean, seen: Boolean?, tracked: Boolean): Boolean =
        seen ?: (tracked && (!followed || moment == PrayerMoment.ADHAN))

    /**
     * May a stay still change what is recorded? A prayer the user already confirmed becomes "in the mosque" only if they
     * got there soon after its adhan: going early for Asr says nothing about a Dhuhr prayed at home.
     */
    fun mayRecordStay(status: String?, arrivedAfterMs: Long): Boolean = when (status) {
        PrayerStatus.MOSQUE -> false
        null, PrayerStatus.UNSURE -> true
        else -> arrivedAfterMs <= 40 * 60_000L
    }

    fun native(f: PrayerFacts): PrayerAction = when {
        f.moment == PrayerMoment.HALF -> PrayerAction.Remind
        f.moment == PrayerMoment.WATCH -> PrayerAction.Watch
        f.moment == PrayerMoment.STAY -> if (f.stayed >= f.minStay) PrayerAction.Mosque else PrayerAction.Nothing
        f.moment == PrayerMoment.ADHAN && f.atMosque -> if (f.detect) PrayerAction.Stay else PrayerAction.Mosque
        f.detect && f.atMosque -> PrayerAction.Nothing
        !f.lockHere -> if (f.moment == PrayerMoment.ADHAN) PrayerAction.Notify else PrayerAction.Nothing
        f.moving -> PrayerAction.Wait(3)
        !f.screenOn -> PrayerAction.Hold
        else -> usual(f.prayer, f.friday).let { (min, max) -> PrayerAction.Lock(if (f.moment == PrayerMoment.UNLOCK) 0 else min, max) }
    }

    /**
     * The core's limits on the module's answer: it never locks a driver, outside the lock places or for longer than
     * [usual], never drops a lock that is due, and never records a mosque the user isn't at or hasn't stayed in long enough.
     */
    fun allowed(f: PrayerFacts, a: PrayerAction): Boolean = when {
        f.moment == PrayerMoment.HALF -> a == PrayerAction.Remind || a == PrayerAction.Nothing
        f.moment == PrayerMoment.WATCH -> a == PrayerAction.Watch || a == PrayerAction.Nothing
        f.moment == PrayerMoment.STAY -> a == PrayerAction.Nothing || (a == PrayerAction.Mosque && f.atMosque && f.stayed >= f.minStay)
        f.moment == PrayerMoment.ADHAN && f.atMosque ->
            a == PrayerAction.Notify || a == if (f.detect) PrayerAction.Stay else PrayerAction.Mosque
        f.detect && f.atMosque -> a == PrayerAction.Nothing
        !f.lockHere -> a == if (f.moment == PrayerMoment.ADHAN) PrayerAction.Notify else PrayerAction.Nothing
        f.atMosque && a == PrayerAction.Nothing -> true
        f.moving -> a is PrayerAction.Wait && a.minutes in 1..10
        !f.screenOn -> a == PrayerAction.Hold
        else -> usual(f.prayer, f.friday).let { (min, max) ->
            a is PrayerAction.Lock && a.max <= max && a.max - a.min >= 5 &&
                a.min in (if (f.moment == PrayerMoment.UNLOCK) 0 else 1)..min
        }
    }

    /** The module's answer, or null if it isn't one we know. */
    fun parse(text: String): PrayerAction? = runCatching {
        val o = JSONObject(text)
        fun whole(key: String): Int? = (o.opt(key) as? Number)?.toDouble()?.takeIf { it % 1.0 == 0.0 && it in 0.0..1440.0 }?.toInt()
        when (o.optString("do")) {
            "mosque" -> PrayerAction.Mosque
            "stay" -> PrayerAction.Stay
            "watch" -> PrayerAction.Watch
            "notify" -> PrayerAction.Notify
            "hold" -> PrayerAction.Hold
            "remind" -> PrayerAction.Remind
            "none" -> PrayerAction.Nothing
            "wait" -> whole("waitMinutes")?.let { PrayerAction.Wait(it) }
            "lock" -> whole("min")?.let { min -> whole("max")?.let { max -> PrayerAction.Lock(min, max) } }
            else -> null
        }
    }.getOrNull()

    /** Asks the module ([ask] returns null when it can't answer), and falls back to [native]. [refused] hears a bad answer. */
    fun choose(f: PrayerFacts, refused: (String) -> Unit = {}, ask: (String) -> String?): PrayerAction {
        val said = runCatching { ask(f.json()) }.getOrNull() ?: return native(f)
        parse(said)?.takeIf { allowed(f, it) }?.let { return it }
        refused(said)
        return native(f)
    }
}
