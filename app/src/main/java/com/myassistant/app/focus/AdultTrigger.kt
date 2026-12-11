package com.myassistant.app.focus

import android.content.Context
import android.os.SystemClock

/**
 * The moment Nova sees a search for porn (typed in a search box or the address bar, a search page, or a blocked
 * site in Edge), the strict mode starts for half an hour. The user asked for this.
 */
object AdultTrigger {
    const val MINUTES = 30

    /** Whole words (short or common ones must match exactly). */
    private val WORDS = setOf(
        "porn", "porno", "pornos", "xxx", "nsfw", "hentai", "nude", "nudes", "naked", "milf", "boobs", "tits", "pussy",
        "blowjob", "camgirl", "camgirls", "rule34", "sex", "sexy", "سكس", "نيك", "نياكه", "بورن", "اباحي", "اباحيه", "اباحيات",
        "عاري", "عاريه", "عاريات", "زب", "كس", "شرموطه", "سحاق", "لحس",
    )
    /** Distinctive pieces that count anywhere in the text. */
    private val PIECES = listOf(
        "pornhub", "xvideo", "xnxx", "xhamster", "onlyfans", "brazzers", "spankbang", "redtube", "youporn", "chaturbate",
        "stripchat", "sexvid", "sex video", "سكس", "افلام سكس", "فيديو سكس", "اباحي", "بورنو",
    )

    fun norm(s: String) = s.lowercase().replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي').replace('ة', 'ه')
        .replace(Regex("[\\u064B-\\u0652\\u0640]"), "")

    fun matches(text: String): Boolean {
        val t = norm(text)
        if (t.isBlank()) return false
        if (PIECES.any { t.contains(it) }) return true
        return t.split(Regex("[^\\p{L}\\p{N}]+")).any { it in WORDS }
    }

    private var last = 0L

    /** Starts (or stretches to at least) half an hour of strict mode. */
    fun fire(ctx: Context, source: String) {
        if (StrictMode.OFF) return // the strict mode is off for good (the owner, 11 Dec 2026)
        val now = SystemClock.elapsedRealtime()
        if (now - last < 60_000 && StrictMode.active(ctx)) return
        last = now
        val app = ctx.applicationContext
        val left = StrictMode.leftMs(app)
        if (left >= MINUTES * 60_000L) return // already longer
        val p = app.getSharedPreferences("adult_trigger", Context.MODE_PRIVATE)
        p.edit().putInt("count", p.getInt("count", 0) + 1).putLong("last", System.currentTimeMillis()).putString("source", source.take(40)).apply()
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching { StrictMode.start(app, MINUTES, punish = true) }
            android.widget.Toast.makeText(app, "نوفا لاحظ إنك بتدوّر على حاجة مش كويسة — الوضع الحازم نص ساعة. انت أقوى من كده 💪", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
