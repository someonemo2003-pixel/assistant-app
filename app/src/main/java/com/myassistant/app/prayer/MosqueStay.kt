package com.myassistant.app.prayer

import org.json.JSONObject
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One reading of where the phone is. [up] counts since the phone started, so changing the clock can't stretch a stay. */
data class Fix(val at: Long, val up: Long, val lat: Double, val lng: Double, val accuracy: Float, val speed: Float = 0f)

/** What is known about the spot a fix is at. */
sealed interface Spot {
    /** A mosque the user saved or confirmed. */
    data class Sure(val key: String, val name: String?) : Spot
    /** Maybe a mosque: on the map ([name] may be known), or a place Nova knows nothing about ([mapped] = false). */
    data class Maybe(val name: String?, val lat: Double, val lng: Double, val mapped: Boolean) : Spot
    /** A saved place that isn't a mosque, a place the user said isn't one, or on the move. */
    data object Other : Spot
}

/** Time spent at one mosque (or possible one), from the first fix there to the last. */
data class Stay(
    val sure: Boolean, val key: String, val name: String?, val lat: Double, val lng: Double, val mapped: Boolean,
    val arriveAt: Long, val arriveUp: Long, val lastAt: Long, val lastUp: Long, val missed: Boolean = false,
    /** The latest reading looked at, also one from outside. */
    val seenAt: Long = lastAt, val seenUp: Long = lastUp,
) {
    /** Whole minutes there after [adhan]; only time between two fixes counts. */
    fun minutesAfter(adhan: Long): Int = (minOf(lastUp - arriveUp, lastAt - adhan).coerceAtLeast(0) / 60_000L).toInt()

    fun json(): String = JSONObject().put("sure", sure).put("key", key).put("name", name ?: "").put("lat", lat).put("lng", lng).put("mapped", mapped)
        .put("arriveAt", arriveAt).put("arriveUp", arriveUp).put("lastAt", lastAt).put("lastUp", lastUp).put("missed", missed)
        .put("seenAt", seenAt).put("seenUp", seenUp).toString()

    companion object {
        fun of(text: String?): Stay? = runCatching {
            val o = JSONObject(text ?: return null)
            Stay(
                o.getBoolean("sure"), o.getString("key"), o.getString("name").ifBlank { null }, o.getDouble("lat"), o.getDouble("lng"), o.getBoolean("mapped"),
                o.getLong("arriveAt"), o.getLong("arriveUp"), o.getLong("lastAt"), o.getLong("lastUp"), o.getBoolean("missed"),
                o.getLong("seenAt"), o.getLong("seenUp"),
            )
        }.getOrNull()
    }
}

/** The rules for places and stays. Pure, so they are tested with made-up walks. */
object MosqueStay {
    /** Two fixes further apart than this don't prove the user was there in between. */
    const val MAX_GAP_MS = 15 * 60_000L
    const val MAX_ACCURACY = 100f
    /** Faster than this (m/s) is a car passing by, not someone in a mosque. */
    private const val MOVING = 3f
    private const val SAME_SPOT_M = 100.0
    const val MOSQUE_RADIUS = 60

    fun meters(aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
        fun rad(d: Double) = Math.toRadians(d)
        val h = sin(rad(bLat - aLat) / 2).pow(2) + cos(rad(aLat)) * cos(rad(bLat)) * sin(rad(bLng - aLng) / 2).pow(2)
        return 2 * 6_371_000.0 * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    private val PLACE_WORD = Regex("""^(?:ال)?(?:جامع(?:نا)?|مسجد\p{L}*|mosques?|masjid)$""", RegexOption.IGNORE_CASE)

    /** By whole words: "الجامعة" (the university) is not a "جامع". */
    fun isMosqueName(name: String?): Boolean = name != null && name.split(Regex("""[^\p{L}\p{M}]+""")).any { PLACE_WORD.matches(it) }

    /** A place the user saved, or answered about ([mosque] = their answer). */
    data class Known(val key: String, val name: String?, val lat: Double, val lng: Double, val radius: Int, val mosque: Boolean)
    data class Mapped(val lat: Double, val lng: Double, val name: String?)

    /** Any known place that isn't a mosque wins, so living next to (or above) a mosque never counts as being in it. */
    fun spot(f: Fix, known: List<Known>, map: List<Mapped>): Spot {
        if (f.speed > MOVING) return Spot.Other
        val near = known.map { it to meters(f.lat, f.lng, it.lat, it.lng) }.filter { (k, d) -> d <= k.radius + minOf(f.accuracy, 60f) }
        if (near.any { !it.first.mosque }) return Spot.Other
        near.minByOrNull { it.second }?.first?.let { return Spot.Sure(it.key, it.name) }
        val m = map.asSequence().filter { kotlin.math.abs(it.lat - f.lat) < 0.002 }.map { it to meters(f.lat, f.lng, it.lat, it.lng) }
            .filter { it.second <= MOSQUE_RADIUS + minOf(f.accuracy, 40f) }.minByOrNull { it.second }?.first
        return if (m != null) Spot.Maybe(m.name, m.lat, m.lng, mapped = true) else Spot.Maybe(null, f.lat, f.lng, mapped = false)
    }

    /** The stay after [f]. One fix outside a mosque is forgiven (GPS jumps); two end the stay. */
    fun next(s: Stay?, f: Fix, spot: Spot): Stay? {
        if (f.accuracy > MAX_ACCURACY) return s
        // Old or repeated. The second's slack: a reading's time is worked out from its age, so it wobbles a little.
        if (s != null && (f.up == s.seenUp || (f.up < s.seenUp && f.at <= s.seenAt + 1_000))) return s
        // Restarted phone (the counter went back) or a long silence: nothing proves the time in between.
        val broken = s == null || f.up < s.lastUp || f.up - s.lastUp > MAX_GAP_MS
        if (!broken && same(s!!, spot)) return s.copy(
            lastAt = f.at, lastUp = f.up, missed = false, seenAt = f.at, seenUp = f.up,
            name = s.name ?: (spot as? Spot.Maybe)?.name, mapped = s.mapped || (spot as? Spot.Maybe)?.mapped == true,
        )
        if (!broken && s!!.sure && !s.missed && spot !is Spot.Sure) return s.copy(missed = true, seenAt = f.at, seenUp = f.up)
        return when (spot) {
            is Spot.Sure -> Stay(true, spot.key, spot.name, f.lat, f.lng, false, f.at, f.up, f.at, f.up)
            is Spot.Maybe -> Stay(false, "", spot.name, spot.lat, spot.lng, spot.mapped, f.at, f.up, f.at, f.up)
            Spot.Other -> null
        }
    }

    private fun same(s: Stay, spot: Spot) = when (spot) {
        is Spot.Sure -> s.sure && s.key == spot.key
        is Spot.Maybe -> !s.sure && meters(s.lat, s.lng, spot.lat, spot.lng) <= SAME_SPOT_M
        Spot.Other -> false
    }

    /** Whether to ask "are you in a mosque?": long enough there, and early enough after the adhan to be praying. */
    fun worthAsking(s: Stay, adhan: Long, minStay: Int): Boolean = !s.sure &&
        s.minutesAfter(adhan) >= (if (s.mapped) minStay else maxOf(minStay, 10)) && s.arriveAt <= adhan + 40 * 60_000L

    /** modules/prayer/mosques.tsv: "lat<tab>lng<tab>name", "#" for comments. Broken lines are skipped. */
    fun parseMap(text: String): List<Mapped> = text.lineSequence().filter { !it.startsWith("#") }.mapNotNull { line ->
        val c = line.split('\t')
        val lat = c.getOrNull(0)?.toDoubleOrNull(); val lng = c.getOrNull(1)?.toDoubleOrNull()
        if (lat == null || lng == null || lat !in -90.0..90.0 || lng !in -180.0..180.0) null
        else Mapped(lat, lng, c.getOrNull(2)?.trim()?.take(80)?.ifBlank { null })
    }.toList()
}
