package com.myassistant.app.fast

/**
 * Words that mean something only after what was said just before: "اه", "تمام", "التاني". What such a word did once says
 * nothing about the next time, so it is never learned automatically, and one learned by an older version isn't replayed.
 * A shortcut the user taught on purpose is not affected.
 */
internal object InContext {
    private val words = setOf(
        "اه", "اها", "ايوه", "ايوا", "نعم", "لا", "لأ", "تمام", "ماشي", "اوكي", "اوك", "اكيد", "طبعا", "حاضر", "طيب", "موافق", "يلا",
        "خلاص", "صح", "كمل", "كملي", "نفذ", "نفذها", "اعمل", "اعملها", "اعمله", "عيدها", "تاني", "برضه", "كمان", "كده", "بس", "هو", "هي",
        "ده", "دي", "دول", "الاول", "الاولي", "التاني", "التانيه", "التالت", "التالته", "الاخير", "الاخيره", "ابعته", "ابعتها", "افتحه", "افتحها",
        "yes", "yeah", "ok", "okay", "sure", "no", "do", "it", "go", "ahead", "again",
    )

    /** Nothing in [text] says what is wanted. */
    fun only(text: String): Boolean {
        val said = FastParser.phraseKey(text).split(' ').filter { w -> w.any(Char::isLetterOrDigit) }
        return said.isNotEmpty() && said.all { it in words || it.all(Char::isDigit) }
    }

    /** [text] is short and comes right after a question Nova asked ([before] is her last answer). */
    fun answers(text: String, before: String): Boolean =
        before.trimEnd { !it.isLetterOrDigit() && it != '؟' && it != '?' }.lastOrNull() in setOf('؟', '?') &&
            FastParser.phraseKey(text).split(' ').count { it.isNotEmpty() } <= 3
}
