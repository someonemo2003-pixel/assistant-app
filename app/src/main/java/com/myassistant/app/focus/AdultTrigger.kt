package com.myassistant.app.focus

import android.content.Context

/**
 * Spots a search for porn (typed in a search box or the address bar, a search page, or a blocked site in Edge) and
 * counts it for the weekly record.
 */
object AdultTrigger {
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

    /** Counts it for the weekly record (no words, sites or names). The strict mode it used to start was removed. */
    fun fire(ctx: Context, source: String) {
        val p = ctx.applicationContext.getSharedPreferences("adult_trigger", Context.MODE_PRIVATE)
        p.edit().putInt("count", p.getInt("count", 0) + 1).putLong("last", System.currentTimeMillis()).putString("source", source.take(40)).apply()
    }
}
