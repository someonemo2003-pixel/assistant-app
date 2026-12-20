package com.myassistant.app.memory

/** Light Arabic normalisation so "أحمد" finds "احمد" and "الدكتور" finds "دكتور". */
object ArabicText {
    private val diacritics = Regex("[\\u064B-\\u0652\\u0640]")
    private val prefixes = listOf("وال", "بال", "فال", "كال", "لل", "ال")

    /** Lower case, one form of alef, ya and ta marbuta, no diacritics or tatweel (spaces and prefixes kept). */
    fun fold(s: String): String = s.lowercase().replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي').replace('ة', 'ه')
        .replace(diacritics, "")

    fun normalizeWord(raw: String): String {
        var w = raw.lowercase()
            .replace(diacritics, "")
            .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
            .replace('ة', 'ه').replace('ى', 'ي')
        for (p in prefixes) {
            if (w.startsWith(p) && w.length - p.length >= 2) {
                w = w.removePrefix(p)
                break
            }
        }
        return w
    }

    fun words(text: String): List<String> =
        text.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }.map { normalizeWord(it) }.filter { it.isNotBlank() }

    fun normalizeForIndex(text: String): String = words(text).joinToString(" ")

    private val stopWords = setOf(
        "في", "من", "علي", "عن", "الي", "انا", "انت", "هو", "هي", "ده", "دي", "اللي", "مع", "او", "و",
        "the", "a", "an", "is", "to", "of", "and", "my", "me", "i",
    )

    fun terms(query: String): List<String> =
        words(query).filter { it.length >= 2 && it !in stopWords }.distinct().take(12)
}
