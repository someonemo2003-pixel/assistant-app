package com.myassistant.app.fast

/** Split a lesson without executing its action or changing the spelling of the shortcut. */
object TeachPhrase {
    data class Lesson(val phrase: String, val action: String)

    private val whenSaid = Regex("""^لما\s+[اأإ]قول(?:ك)?\s+(.+)$""")
    private val separator = Regex("""\s+(?:[اأإ]عمل|خلّ?[يى]ك\s+تعمل)\s+""")
    private val means = Regex("""^(.+?)\s+يعني\s+(.+)$""")
    private val taught = Regex("""^علّ?متك\s*[:：]?\s*(.+?)\s*=\s*(.+)$""")
    private val boundary = Regex("""\s+""")
    private val verbs = setOf(
        "افتح", "افتحلي", "شغل", "شغلي", "صحيني", "اصحيني", "نبهني", "منبه", "فوقني",
        "تايمر", "مؤقت", "موقت", "عداد", "صليت", "قريت", "قرات", "خلصت", "ذاكرت", "ذكرت",
        "زاكرت", "نمت", "اتمرنت", "لعبت", "جريت", "شربت", "open", "alarm", "timer",
    )
    private val saveWords = setOf("احفظها", "اتعلمها", "خليها اختصار", "احفظ دي", "كده صح اتعلمها")

    fun saveLast(text: String): Boolean {
        val n = FastParser.normalize(text)
        return n.length <= 30 && n in saveWords
    }

    fun parse(text: String, known: (String) -> Boolean = { false }): Lesson? {
        val raw = text.trim()
        val body = whenSaid.matchEntire(raw)?.groupValues?.get(1)
        if (body == null) {
            taught.matchEntire(raw)?.let { return lesson(it.groupValues[1], it.groupValues[2]) }
            return meansLesson(raw)?.let { lesson(it.first, it.second) }
        }
        separator.find(body)?.let { return lesson(body.take(it.range.first), body.drop(it.range.last + 1)) }

        // Without "اعمل", prefer a clear verb boundary, then an exact saved suffix.
        val gaps = boundary.findAll(body).takeWhile { it.range.first <= 64 }.toList()
        val split = gaps.firstOrNull {
            FastParser.normalize(body.drop(it.range.last + 1).substringBefore(' ')) in verbs
        } ?: gaps.firstOrNull { known(unquote(body.drop(it.range.last + 1))) }
            ?: return null
        return lesson(body.take(split.range.first), body.drop(split.range.last + 1))
    }

    fun multipleActions(text: String): Boolean {
        val words = FastParser.normalize(text).split(' ')
        var actions = 0
        for (word in words) {
            if (word == "وبعدين" || word == "ثم" || word == "وكمان") return true
            if (word.removePrefix("و") in verbs) actions++
            if (actions > 1) return true
        }
        return false
    }

    fun looksLikeLesson(text: String): Boolean {
        val raw = text.trim()
        return whenSaid.matches(raw) || taught.matches(raw) || meansLesson(raw) != null
    }

    /**
     * "X يعني Y" is everyday Egyptian filler ("انا تعبان يعني مش هقدر"), so it is a lesson only when the whole
     * message is short, X is at most 3 words and Y starts with a command verb ("استراحة يعني تايمر خمس دقايق").
     */
    private fun meansLesson(raw: String): Pair<String, String>? {
        if (raw.length > 60) return null
        val m = means.matchEntire(raw) ?: return null
        val x = m.groupValues[1].trim()
        val y = m.groupValues[2].trim()
        if (x.split(boundary).size > 3) return null
        if (FastParser.normalize(unquote(y)).substringBefore(' ') !in verbs) return null
        return x to y
    }

    private fun unquote(s: String) = s.trim().removeSurrounding("«", "»").removeSurrounding("\"")
        .removeSurrounding("“", "”").removeSurrounding("'").trim()

    private fun lesson(x: String, y: String): Lesson? {
        val phrase = unquote(x.trimEnd('،', ',', ' '))
        val action = unquote(y)
        return if (phrase.length in 1..60 && action.isNotEmpty()) Lesson(phrase, action) else null
    }
}
