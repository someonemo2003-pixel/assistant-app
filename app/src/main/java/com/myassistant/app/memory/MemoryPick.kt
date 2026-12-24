package com.myassistant.app.memory

import kotlin.math.ln

/** Which saved facts go with every request, whatever it is about: who the user is, their people, their tastes. */
object CoreFacts {
    private val categories = listOf("personal", "people", "preferences")
    private val nameWords = setOf("اسمي", "اسمه", "اسمها", "name")
    private const val NAMES = 2

    /**
     * Up to [limit] of [newestFirst]. The user's name always comes along, however old it is, and the folders take turns,
     * so many new facts in one can't push out the others.
     */
    fun pick(newestFirst: List<MemoryItem>, limit: Int): List<MemoryItem> {
        val folders = categories.map { c -> newestFirst.filter { it.category == c } }
        val names = folders[0].filter { m -> ArabicText.words(m.text).any { it in nameWords } }.take(NAMES)
        val turns = (0 until (folders.maxOfOrNull { it.size } ?: 0)).asSequence().flatMap { i -> folders.mapNotNull { it.getOrNull(i) } }
        return (names.asSequence() + turns).distinctBy { it.id }.take(limit).toList()
    }
}

/**
 * Finds facts by their words, for when the meaning model isn't on the phone. Arabic glues small words on and changes the
 * middle, so "لبنتي" also finds "بنتي", "امتحاني" finds "امتحان" and "شغلي" finds "شغال". A word that few facts have counts
 * more than one that many have.
 */
internal object FactWords {
    private val prefixes = listOf("بتت", "هتت", "بت", "بي", "بن", "هت", "هي", "هن", "و", "ف", "ل", "ب", "ك", "ه", "ح", "ت", "ي", "ن")
    private val suffixes = listOf("هم", "كم", "ها", "نا", "ني", "تي", "ات", "ين", "ون", "ي", "ك", "ه")
    private val longVowels = setOf('ا', 'و', 'ي')
    private const val SHORTEST = 3

    /** Question words say nothing about which fact is meant. */
    private val asking = setOf("ايه", "امتي", "فين", "مين", "ازاي", "ليه", "كام", "هل", "بتاعي", "بتاع", "بتاعتي", "ظبط", "انهي")

    /** Everyday words that mean the same (as [ArabicText.normalizeWord] writes them). */
    private val same = listOf(
        setOf("نت", "انترنت", "internet"), setOf("موبايل", "تليفون", "فون", "phone"), setOf("عربيه", "سياره", "car"),
        setOf("ساكن", "ساكنه", "عايش", "عايشه", "عنوان", "بيت"), setOf("دوا", "دواء", "علاج"), setOf("شغل", "وظيفه", "work", "job"),
        setOf("مراتي", "زوجتي", "خطيبتي"), setOf("جوزي", "زوجي", "خطيبي"), setOf("ميعاد", "معاد", "موعد"),
        setOf("مرتب", "راتب", "salary"), setOf("دكتور", "طبيب", "doctor"),
    )

    private class Term(val text: String) {
        val forms = forms(text)
        val roots = forms.mapNotNullTo(HashSet()) { root(it) }
        val group = same.indexOfFirst { g -> g.any { it in forms } }
    }

    /** The word without what is glued to its start or end. */
    private fun forms(word: String): Set<String> {
        val out = linkedSetOf(word)
        for (p in prefixes) if (word.startsWith(p) && word.length - p.length >= SHORTEST) out += word.substring(p.length)
        for (w in out.toList()) for (s in suffixes) if (w.endsWith(s) && w.length - s.length >= SHORTEST) out += w.dropLast(s.length)
        return out
    }

    /** "شغال" and "شغل" have the same letters once the long vowels go. The first letter stays. */
    private fun root(word: String): String? =
        (word.take(1) + word.drop(1).filterNot { it in longVowels }).takeIf { it.length >= SHORTEST }

    private fun weight(term: Term, word: String): Double {
        if (word.startsWith(term.text)) return 1.0
        if (word.length < 2) return 0.0
        val forms = forms(word)
        return when {
            forms.any { it.length >= SHORTEST && it in term.forms } -> 0.8
            term.group >= 0 && same[term.group].any { it in forms } -> 0.6
            forms.any { f -> root(f)?.let { it in term.roots } == true } -> 0.5
            else -> 0.0
        }
    }

    /** The [limit] best of [rows] (a fact and its indexed words) for [query], best first; the newer wins a tie. */
    fun rank(query: String, rows: Sequence<Pair<MemoryItem, String>>, limit: Int): List<MemoryItem> {
        val terms = ArabicText.terms(query).filterNot { it in asking }.map { Term(it) }
        if (terms.isEmpty()) return emptyList()
        val seen = HashMap<String, DoubleArray>() // each word is compared once, however many facts have it
        val hits = mutableListOf<Pair<MemoryItem, DoubleArray>>()
        var facts = 0
        for ((item, norm) in rows) {
            facts++
            val best = DoubleArray(terms.size)
            for (word in norm.split(' ')) {
                val w = seen.getOrPut(word) { DoubleArray(terms.size) { weight(terms[it], word) } }
                for (i in best.indices) if (w[i] > best[i]) best[i] = w[i]
            }
            if (best.any { it > 0 }) hits += item to best
        }
        val rare = DoubleArray(terms.size) { i -> ln(1.0 + facts.toDouble() / hits.count { it.second[i] > 0 }.coerceAtLeast(1)) }
        return hits.map { (item, w) -> item to w.indices.sumOf { w[it] * rare[it] } }
            .sortedWith(compareByDescending<Pair<MemoryItem, Double>> { it.second }.thenByDescending { it.first.id })
            .take(limit).map { it.first }
    }
}
