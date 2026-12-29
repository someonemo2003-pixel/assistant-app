package com.myassistant.app.admin

import java.util.Locale

/** An app as the Play Store's search page shows it. */
data class StoreApp(val pkg: String, val name: String, val publisher: String)

/** The decisions behind the store lock and /download, apart from Android so they can be tested. */
internal object StoreRules {
    const val PLAY = "com.android.vending"

    /**
     * Play's own full pages. Its small windows over other apps (paying, in-app updates, security checks) have other
     * names and are never closed: an app the user pays with may be waiting for them. Unknown names count as those.
     */
    fun isStorePage(className: String?): Boolean {
        val c = className?.substringAfterLast('.') ?: return false
        return c == "AssetBrowserActivity" || (c == "MainActivity" && "finsky" in className)
    }

    /**
     * Whether an opened store page must be left: only when the user opened it himself, from the home screen or the
     * phone's search. Any app (a bank, InstaPay, RedotPay, a browser on their behalf) that sends him to the store is left
     * alone.
     */
    fun mustLeave(locked: Boolean, className: String?, byHand: Boolean, openUntil: Long, now: Long): Boolean =
        locked && byHand && now >= openUntil && isStorePage(className)

    /**
     * Whether a button on an app's page is that app's own, by its place: right under the publisher's name. A paid app has
     * a price there, and the only "Install" on its page can then be an advert's, further down. All in pixels.
     */
    fun isOwnButton(publisherBottom: Int, buttonTop: Int, screenHeight: Int): Boolean =
        buttonTop >= publisherBottom && buttonTop - publisherBottom <= screenHeight / 4

    /** The main install button is wide; the ones on adverts are small. */
    fun isMainButton(buttonWidth: Int, screenWidth: Int): Boolean = buttonWidth * 5 >= screenWidth * 2

    private val AD_LABELS = listOf("إعلان", "إعلانات", "Ad", "Ads")

    /** The label Play puts on an advert. "Contains ads" is about the app itself, so it isn't one. */
    fun isAdLabel(label: String): Boolean =
        AD_LABELS.any { label.equals(it, true) } || label.startsWith("Sponsored", true) || label.startsWith("مموّل") || label.startsWith("ممول")

    // ---------- finding the app ----------

    sealed interface Pick {
        data class One(val app: StoreApp) : Pick
        data class Ask(val apps: List<StoreApp>) : Pick
        data object None : Pick
    }

    private fun norm(s: String) = s.trim().lowercase(Locale.ROOT)
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي').replace('ة', 'ه')
        .filter { it.isLetterOrDigit() }

    /** "RedotPay: Crypto Card & Pay" is called RedotPay. */
    private fun shortName(name: String) = name.split(":", " - ", " – ", " | ", " (").first()

    private fun isCalled(app: StoreApp, query: String): Boolean {
        val q = norm(query)
        return q.isNotEmpty() && (norm(app.name) == q || norm(shortName(app.name)) == q || app.pkg.equals(query.trim(), true) ||
            AppLists.KNOWN[app.pkg]?.any { norm(it) == q } == true)
    }

    /**
     * One app only when the first result, and no other, has exactly the name asked for. Anything else is the user's
     * choice: the first result can be an advert, and a copy can carry nearly the same name.
     */
    fun pick(query: String, found: List<StoreApp>): Pick {
        if (found.isEmpty()) return Pick.None
        val same = found.filter { isCalled(it, query) }
        if (same.size == 1 && same.first() == found.first()) return Pick.One(same.first())
        return Pick.Ask((same + found).distinctBy { it.pkg }.take(MAX_CHOICES))
    }

    const val MAX_CHOICES = 4

    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val LINK = Regex("play\\.google\\.com/store/apps/details\\?(?:[^\\s#]*&)?id=([A-Za-z0-9_.]+)")

    /** The package in a Play link or a typed package name, else null. */
    fun packageIn(text: String): String? =
        LINK.find(text)?.groupValues?.get(1)?.takeIf { PACKAGE.matches(it) } ?: text.trim().takeIf { PACKAGE.matches(it) }

    private val CARD = Regex("href=\"/store/apps/details\\?id=([A-Za-z0-9_.]+)\"")
    private val TEXT = Regex(">([^<>]+)<")

    /**
     * The apps on Play's public search page, in its order. It isn't an API and its class names change, so this reads only
     * what a card is made of: a link to the app, then its name, then its publisher. A card that doesn't fit is skipped.
     */
    fun parseSearch(html: String): List<StoreApp> {
        val cards = CARD.findAll(html).toList()
        return cards.mapIndexedNotNull { i, m ->
            val end = cards.getOrNull(i + 1)?.range?.first ?: minOf(html.length, m.range.last + 6000)
            val words = TEXT.findAll(html.substring(m.range.last + 1, end)).map { unescape(it.groupValues[1]).trim() }
                .filter { it.isNotEmpty() }.take(2).toList()
            if (words.size < 2) null else StoreApp(m.groupValues[1], words[0], words[1])
        }.distinctBy { it.pkg }
    }

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&#39;", "'").replace("&nbsp;", " ").replace("&amp;", "&").replace(Regex("\\s+"), " ")
}
