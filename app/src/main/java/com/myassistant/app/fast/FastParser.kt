package com.myassistant.app.fast

/**
 * Understands short, common requests (mostly Egyptian Arabic) instantly, without any AI call.
 * Pure Kotlin (no Android) so it's unit-tested in CI.
 * An alarm, a timer or a "what time is it" is answered here only when every word of the request is understood.
 * Anything left over (a day, a reason, "الغي") means the big brain must see it, never a guess.
 * To teach it a new command: add a branch in [parse] that returns a new [LocalIntent].
 */
sealed interface LocalIntent {
    data class Alarm(val hour: Int, val minute: Int) : LocalIntent
    data class Timer(val seconds: Int) : LocalIntent
    data class OpenApp(val names: List<String>) : LocalIntent
    data class Remember(val fact: String) : LocalIntent
    /** Where the user went on a day (places log). */
    data class Places(val day: String) : LocalIntent
    /** "صليت العصر" — prayer may be null (= the current one). */
    data class Prayed(val prayer: String?) : LocalIntent
    /** "العصر امتى؟" / "فاضل قد ايه على المغرب" / "مواعيد الصلاة". */
    data class PrayerTime(val prayer: String?, val remaining: Boolean) : LocalIntent
    /** "قريت 5 صفحات" / "ذاكرت ساعة" / "شربت كوبايتين" / "نمت 6 ساعات". */
    data class Habit(val habit: String, val amount: Double, val unit: String) : LocalIntent
    /** "الستريكات" / "الستريك بتاعي كام؟". */
    data object Streaks : LocalIntent
    /** "سجل المكان ده باسم الجامعة". */
    data class SavePlace(val name: String) : LocalIntent
    data object Battery : LocalIntent
    data object CheckUpdate : LocalIntent
    data object AskTime : LocalIntent
    data object AskDate : LocalIntent
    /** "تعرف ايه عني؟" — answered straight from memory, no AI call. */
    data object AboutMe : LocalIntent
    /** "خلّي OpenCode يعمل …" — sent straight to OpenCode, no AI model in between. */
    data class OpenCodeTask(val task: String) : LocalIntent
    /** "نفّذ" right after an OpenCode plan. */
    data object OpenCodeGo : LocalIntent
}

object FastParser {

    fun parse(raw: String): LocalIntent? {
        val original = raw.trim()
        // OpenCode requests can be long: check them before the length limit.
        openCodeRegex.find(original)?.takeIf { m ->
            m.groupValues[1].contains("code", true) || Regex("""^\s*\S+(?:\s+(?:من|ل|لـ))?\s+open\s?code\b""", RegexOption.IGNORE_CASE).containsMatchIn(original)
        }?.let { m ->
            val task = m.groupValues[2].trim().trimStart(',', '،', ':', '-').trim()
            if (task.length >= 3) return LocalIntent.OpenCodeTask(task)
        }
        if (original.isEmpty() || original.length > 80) return null
        if (normalize(original).trimEnd('.', '!', '؟', '?') in goWords) return LocalIntent.OpenCodeGo
        val t = normalize(original)
        val words = t.split(' ').filter { it.isNotEmpty() }

        // "سجل المكان ده باسم X" (before "سجل/افتكر" = remember).
        savePlaceRegex.find(original)?.let { m ->
            val name = m.groupValues[1].trim().trimEnd('.', '!', '؟', '?')
            if (name.isNotEmpty() && name.length <= 30) return LocalIntent.SavePlace(name)
        }

        // Streaks: a bare question is answered here; anything else about them (start, change, stop) goes to the big brain,
        // and never to the rules below ("احفظ ستريك المشي" isn't a fact to remember).
        if (mentionsStreak(t)) {
            return LocalIntent.Streaks.takeIf { words.all { streakRegex.matches(it) || it in streakQuestionWords } }
        }

        // Prayers
        val prayerWord = words.firstNotNullOfOrNull { w -> prayerNames.entries.firstOrNull { w == it.key || w == "ال" + it.key }?.value }
        if (words.firstOrNull() in setOf("صليت", "صلّيت") || (words.firstOrNull() == "انا" && words.getOrNull(1) == "صليت")) {
            if (words.size <= 4) return LocalIntent.Prayed(prayerWord)
        }
        if (hasAny(t, "مواعيد الصلاه", "مواقيت الصلاه", "الصلاه امتي", "الصلاه الجايه")) return LocalIntent.PrayerTime(null, "فاضل" in words)
        val aboutAlarm = alarmWords.any { w -> words.any { it.startsWith(w) } }
        if (prayerWord != null && !aboutAlarm && (hasAny(t, "امتي", "امتى", "الساعه كام", "الساعه كم", "بيأذن", "بيدن", "هيأذن") || "فاضل" in words)) {
            return LocalIntent.PrayerTime(prayerWord, "فاضل" in words)
        }

        // Habits
        val timed = numberWords(t)
        val amounts = if (timed == t) words else timed.split(' ')
        habit(timed, amounts)?.let { return it }

        // Phone basics
        if (hasAny(t, "البطاريه كام", "كام البطاريه", "الشحن كام", "كام الشحن", "البطاريه فيها كام", "battery")) return LocalIntent.Battery
        if (hasAny(t, "فيه تحديث", "في تحديث", "حدث نفسك", "اخر نسخه", "شوف التحديث", "دور علي تحديث", "check update")) return LocalIntent.CheckUpdate

        // "What do you know about me?" (before remember, which also matches "فاكر").
        if ((words.any { it == "عني" || it == "عنى" } && words.any { it in aboutMeVerbs }) ||
            hasAny(t, "about me", "اعرفه عني", "تعرفه عني")
        ) return LocalIntent.AboutMe

        // Remember: keep the user's own wording for the fact.
        rememberRegex.find(original)?.let { m ->
            val fact = m.groupValues[3].trim().trimEnd('.', '!', '؟', '?')
            // "سجل خروج" / "احفظ الصورة دي" aren't facts: these two verbs need "إن".
            val saysFact = normalize(m.groupValues[1]) !in setOf("احفظ", "سجل") || m.groupValues[2].isNotEmpty() ||
                normalize(fact).substringBefore(' ') in setOf("اني", "انه", "انها", "اننا")
            if (saysFact && fact.length >= 3) return LocalIntent.Remember(fact)
        }

        // Health & places
        val day = if ("امبارح" in words || "امس" in words) "yesterday" else "today"
        val startsWithOpen = words.firstOrNull()?.let { it in openWords } == true
        if ("مشيت فين" in t || "رحت فين" in t || "روحت فين" in t || "كنت فين" in t || t == "انا فين" || "انا فين دلوقتي" in t ||
            (!startsWithOpen && words.any { it == "خريطه" || it == "الخريطه" || it == "خريطتي" })
        ) {
            return LocalIntent.Places(day)
        }

        val wantsAlarm = alarmWords.any { w -> words.any { it.startsWith(w) } } || "alarm" in words
        val wantsTimer = timerWords.any { it in words }
        val wantsOpen = words.firstOrNull()?.let { it in openWords } == true
        val mentionsOpen = words.any { w -> openWords.any { o -> w == o || w == "و$o" } }
        // Two different commands in one message → let the big brain handle it.
        if (listOf(wantsAlarm, wantsTimer, mentionsOpen).count { it } > 1) return null

        // A bare duration, e.g. "خمسة وعشرين دقيقة", must occupy the entire request.
        val durationOnly = amounts.size == 2 && amounts.first().toIntOrNull() != null && unitSeconds(amounts[1]) != null
        if (wantsTimer || durationOnly) {
            return exactDuration(tokens(timed).filterNot { it in timerWords || it in timerFillers || it in politeWords })?.let { LocalIntent.Timer(it) }
        }
        if (wantsAlarm) {
            val said = tokens(timed).filterNot { it in politeWords }
            // "نبهني بعد 10 دقايق" / "صحيني كمان ساعة" is really a timer ("بعد بكرة" isn't).
            val after = said.indexOfFirst { it == "بعد" || it == "كمان" }
            if (after >= 0) {
                if (said.take(after).any { it !in alarmVerbs && it !in alarmFillers }) return null
                return exactDuration(said.drop(after + 1).filterNot { it in timerFillers })?.let { LocalIntent.Timer(it) }
            }
            return clock(said.filterNot { it in alarmVerbs || it in alarmFillers })?.let { (h, m) -> LocalIntent.Alarm(h, m) }
        }

        if (wantsOpen) {
            val verb = words.first()
            val named = words.drop(1).filterNot { it in fillerWords || it in politeWords }
            val rest = named.joinToString(" ")
            if (rest.isEmpty()) return null
            val known = appAliases[rest] ?: appAliases[rest.removePrefix("ال")]
            // "شغّل" is also used for music/videos, so only accept it for known apps.
            if (verb != "افتح" && verb != "open" && known == null) return null
            // "افتح WhatsApp وابعت لأحمد": more than an app name, so opening it alone would drop the rest.
            if (known == null && named.drop(1).any { it in notInAppName || (it.length > 1 && it.startsWith("و")) }) return null
            val originalName = original.split(Regex("\\s+")).drop(1)
                .filterNot { normalize(it) in fillerWords || normalize(it) in politeWords }
                .joinToString(" ").trim().trimEnd('.', '!', '؟', '?')
            return LocalIntent.OpenApp(listOfNotNull(known, originalName).distinct())
        }

        // "ماتش الأهلي الساعة كام" and "مواعيدي النهارده ايه" ask about something else.
        val asked = words.filterNot { it in politeWords || it in questionFillers }
        if (timeQuestions.any { it in t } && asked.all { it in timeQuestionWords }) return LocalIntent.AskTime
        if (dateQuestions.any { it in t } && asked.all { it in dateQuestionWords }) return LocalIntent.AskDate
        return null
    }

    // ---------- time of day ----------

    private val hourMinute = Regex("""(\d{1,2})[:.](\d{2})""")

    /** (hour 0-23, minute) when [said] is a time and nothing else: "7 ونص", "7 الا خمسه الصبح", "22:30". Otherwise null. */
    private fun clock(said: List<String>): Pair<Int, Int>? {
        val part = said.mapNotNull { dayParts[it] }.distinct().let { if (it.size > 1) return null else it.firstOrNull() }
        val rest = said.filterNot { it in dayParts }
        val first = rest.firstOrNull() ?: return null
        val exact = hourMinute.matchEntire(first)
        var i = 1
        var h: Int
        var minutes = 0
        if (exact != null) {
            h = exact.groupValues[1].toInt()
            minutes = exact.groupValues[2].toInt()
            if (minutes > 59) return null
        } else {
            h = first.toIntOrNull() ?: hourWords[first] ?: return null
            if (first.startsWith("ال") && rest.getOrNull(1) == "عشر") { h += 10; i = 2 } else if (first == "الثانيه") return null // "the second"
        }
        if (h !in 0..23) return null
        when (part) {
            DayPart.NIGHT -> if (h == 12) h = 0 else if (h in 5..11) h += 12 // "2 بالليل" is after midnight
            DayPart.EVENING -> if (h in 1..11) h += 12
            DayPart.NOON -> if (h in 1..5) h += 12
            DayPart.MORNING -> if (h == 12) h = 0
            null -> Unit
        }
        while (i < rest.size) {
            if (exact != null) return null
            val sign = when (rest[i]) { "و" -> 1; "الا" -> -1; else -> return null }
            val fraction = rest.getOrNull(i + 1)?.let { fractions[it] }
            if (fraction != null) { minutes += sign * fraction; i += 2; continue }
            val (n, next) = number(rest, i + 1) ?: return null
            if (n !in 1..59) return null
            minutes += sign * n
            i = if (rest.getOrNull(next) in minuteWords) next + 1 else next
        }
        val total = Math.floorMod(h * 60 + minutes, 24 * 60)
        return total / 60 to total % 60
    }

    // ---------- durations ----------

    /** Words with "و", "ل" and "ال" split from the number, fraction or unit they're stuck to: "ونص" → و + نص, "ل7" → ل + 7. */
    private fun tokens(t: String): List<String> = t.replace("من فضلك", " ")
        .replace(Regex("""(\d)\s*:\s*(\d)"""), "$1:$2")
        .replace(Regex("""(^|\s)(ال|ل|ع)(\d)"""), "$1$2 $3")
        .replace(Regex("""(\d)([ء-يa-z])"""), "$1 $2")
        .split(' ').map { it.trimEnd('.', '!', '؟', '?', '،', ',', '؛') }.filter { it.isNotEmpty() }
        .flatMap { w ->
            val rest = w.drop(1)
            val splits = w.startsWith("و") && (rest.firstOrNull()?.isDigit() == true || rest in valuesByWord || rest in fractions || unitSeconds(rest) != null)
            if (splits) listOf("و", rest) else listOf(w)
        }

    /** The number at [i] and the index after it; "خمسه و عشرين" is one number. */
    private fun number(words: List<String>, i: Int): Pair<Int, Int>? {
        val w = words.getOrNull(i) ?: return null
        val n = w.takeIf { it.length <= 4 }?.toIntOrNull() ?: valuesByWord[w] ?: return null
        val tens = if (n in 1..9 && words.getOrNull(i + 1) == "و") words.getOrNull(i + 2)?.let { valuesByWord[it] } else null
        return if (tens != null && tens >= 20) n + tens to i + 3 else n to i + 1
    }

    private class Span(val seconds: Int, val unit: Int, val next: Int)

    private val decimal = Regex("""(\d{1,4})[.,،٫](\d{1,2})""")

    /** One amount with its unit: "10 دقايق", "1.5 ساعه", "ساعتين", "نص ساعه", "ساعه". */
    private fun amount(words: List<String>, i: Int): Span? {
        val w = words.getOrNull(i) ?: return null
        val oneUnit = words.getOrNull(i + 1)?.takeIf { it in singleUnits }?.let { unitSeconds(it)?.first }
        fractions[w]?.let { f -> return oneUnit?.let { Span(it * f / 60, it, i + 2) } }
        unitSeconds(w)?.let { (secs, dual) ->
            return if (dual) Span(secs, secs / 2, i + 1) else if (w in singleUnits) Span(secs, secs, i + 1) else null
        }
        decimal.matchEntire(w)?.let { m ->
            val (secs, dual) = words.getOrNull(i + 1)?.let { unitSeconds(it) } ?: return null
            val n = "${m.groupValues[1]}.${m.groupValues[2]}".toDouble()
            return if (dual) null else Span(Math.round(n * secs).toInt(), secs, i + 2)
        }
        val (n, next) = number(words, i) ?: return null
        val (secs, dual) = words.getOrNull(next)?.let { unitSeconds(it) } ?: return null
        return if (dual) null else Span(n * secs, secs, next + 1)
    }

    /** The whole duration that starts at [from] ("ساعتين ونص", "ساعه الا ربع", "5 دقايق و 30 ثانيه"), or null. */
    private fun durationAt(words: List<String>, from: Int): Span? {
        val first = amount(words, from) ?: return null
        var total = first.seconds
        var unit = first.unit
        var i = first.next
        while (i < words.size) {
            val sign = when (words[i]) { "و" -> 1; "الا" -> -1; else -> break }
            val more = amount(words, i + 1)
            val fraction = words.getOrNull(i + 1)?.let { fractions[it] }
            val bare = number(words, i + 1)
            when {
                more != null && more.unit < unit -> { total += sign * more.seconds; unit = more.unit; i = more.next }
                more != null -> break
                fraction != null -> { total += sign * unit * fraction / 60; i += 2 }
                bare != null && unit == 3600 -> { total += sign * bare.first * 60; unit = 60; i = bare.second } // "ساعه و10"
                else -> break
            }
        }
        return Span(total, unit, i)
    }

    /** Seconds when [words] are a duration and nothing else; a number alone means minutes ("تايمر 10"). */
    private fun exactDuration(words: List<String>): Int? {
        val bare = number(words, 0)?.takeIf { it.second == words.size }?.let { it.first * 60 }
        return (bare ?: durationAt(words, 0)?.takeIf { it.next == words.size }?.seconds)?.takeIf { it in 1..86_400 }
    }

    /** Returns (seconds per unit, true if the word already includes its count like "دقيقتين"). */
    private fun unitSeconds(w: String): Pair<Int, Boolean>? = when (w) {
        "ثانيه", "ثواني", "ثوان", "sec", "secs", "seconds" -> 1 to false
        "دقيقه", "دقايق", "دقائق", "min", "mins", "minutes" -> 60 to false
        "دقيقتين" -> 120 to true
        "ساعه", "ساعات", "hour", "hours" -> 3600 to false
        "ساعتين" -> 7200 to true
        else -> null
    }

    // ---------- learned phrases ----------

    internal val politeWords = setOf("لو", "سمحت", "فضلك", "please", "pls", "بقي", "يا", "مساعدي", "nova", "نوفا", "ممكن", "عايزك", "عاوزك")

    /** Stable key for a learned phrase: normalised, without polite filler words. */
    fun phraseKey(text: String): String =
        normalize(text).split(' ').filter { it.isNotEmpty() && it !in politeWords }.joinToString(" ")
            .replace(" من ", " ").trim()

    /** All numbers in a phrase (used so "صحيني 7" never replays a learned "صحيني 8"). */
    fun numbers(text: String): List<String> = Regex("\\d+").findAll(numberWords(normalize(text))).map { it.value }.toList()

    private val beforeNumber = setOf("الساعه", "علي", "لحد", "بعد", "صحيني", "نبهني", "منبه", "تايمر", "مؤقت", "موقت")
    private val afterNumber = setOf(
        "دقيقه", "دقايق", "دقائق", "ساعه", "ساعات", "ثانيه", "ثواني", "صفحه", "صفحات", "كوبايه", "كوبايات", "مره", "مرات",
    )
    private val quoted = Regex("""«[^»]*»|"[^"]*"|'[^']*'|“[^”]*”|‘[^’]*’""")

    /** Match normalized words only next to a time cue or unit. Preserve quoted spans verbatim. */
    fun numberWords(text: String): String = buildString {
        var start = 0
        for (quote in quoted.findAll(text)) {
            append(convertOutsideQuotes(text.substring(start, quote.range.first)))
            append(quote.value)
            start = quote.range.last + 1
        }
        append(convertOutsideQuotes(text.substring(start)))
    }

    private val token = Regex("""\S+""")

    private fun convertOutsideQuotes(text: String): String {
        val tokens = token.findAll(text).toList()
        val words = tokens.map { normalize(it.value) }
        var start = 0
        return buildString {
            for ((i, word) in words.withIndex()) {
                val from = tokens[i].range.first
                if (from < start || word == "ست") continue
                var number = valuesByWord[word] ?: continue
                var end = i
                val next = words.getOrNull(i + 1)
                if (number in 1..9 && next != null && next.startsWith("و")) {
                    val j = if (next == "و") i + 2 else i + 1
                    val tens = words.getOrNull(j)?.removePrefix("و")?.let { valuesByWord[it] }
                    if (tens != null && tens >= 20) {
                        number += tens
                        end = j
                    }
                }
                if (words.getOrNull(i - 1).orEmpty() !in beforeNumber && words.getOrNull(end + 1).orEmpty() !in afterNumber) continue
                append(text, start, from)
                append(number)
                start = tokens[end].range.last + 1
            }
            append(text, start, text.length)
        }
    }

    // ---------- text helpers ----------

    private val whitespace = Regex("""\s+""")

    fun normalize(s: String): String {
        val sb = StringBuilder()
        for (c in s.lowercase()) {
            when (c) {
                'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
                'ة' -> sb.append('ه')
                'ى' -> sb.append('ي')
                in '٠'..'٩' -> sb.append('0' + (c - '٠'))
                in '۰'..'۹' -> sb.append('0' + (c - '۰'))
                in 'ً'..'ْ', 'ـ' -> Unit
                '؟', '?', '!', '،', ',', '.', '؛' -> if (sb.isNotEmpty() && sb.last().isDigit()) sb.append(c) else sb.append(' ')
                else -> sb.append(c)
            }
        }
        return sb.toString().replace(whitespace, " ").trim().trimEnd('.')
    }

    /** "خلّي OpenCode …" / "اطلب من OpenCode …" / "OpenCode: …" — group 2 is the task. */
    private val openCodeRegex = Regex(
        """^\s*(خل[ّ]?[يى]|خلل[يى]|اطلب من|قول ل|قول لـ|ابعت ل|ابعت لـ|ask|let|have|open\s?code\s*:)\s*(?:open\s?code\b)?[\s:،,]*(.+)$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private val goWords = setOf(
        "نفذ", "نفذها", "نفذ الخطه", "نفذ الخطه دي", "اه نفذ", "ايوه نفذ", "تمام نفذ", "كمل", "كمل ونفذ", "ابدا", "يلا نفذ",
        "go", "go ahead", "do it",
    )

    private val aboutMeVerbs = setOf(
        "تعرف", "عارف", "تعرفه", "تعرفي", "فاكر", "فاكره", "مسجل", "حافظ", "متسجل", "عندك", "تفتكر",
    )

    private fun hasAny(t: String, vararg parts: String) = parts.any { t.contains(it) }

    private val prayerNames = mapOf(
        "فجر" to "fajr", "صبح" to "fajr", "ظهر" to "dhuhr", "ضهر" to "dhuhr", "جمعه" to "dhuhr",
        "عصر" to "asr", "مغرب" to "maghrib", "عشا" to "isha", "عشاء" to "isha",
    )

    private val savePlaceRegex = Regex(
        "^\\s*(?:سجل|سجّل|احفظ|احفظلي|سجلي)\\s+(?:لي\\s+)?(?:المكان|مكاني|الموقع|موقعي|المكان اللي انا فيه)\\s*(?:ده|دا|دة|هنا|الحالي)?\\s+(?:باسم|بإسم|بأسم|بسم|اسمه|إسمه|ب)\\s*(.+)$",
    )

    private fun count(words: List<String>, i: Int): Double? {
        val prev = words.getOrNull(i - 1) ?: return null
        return prev.toDoubleOrNull() ?: valuesByWord[prev]?.toDouble()
    }

    /** "قريت 5 صفحات", "ذاكرت ساعتين", "شربت 3 كوبايات", "نمت 6 ساعات", "اتمرنت نص ساعة". */
    private fun habit(t: String, words: List<String>): LocalIntent.Habit? {
        val verb = words.firstOrNull() ?: return null
        if (words.any { it in askingWords }) return null // "ذاكرت كام ساعة؟" asks, it doesn't log
        // Another day's entry: the big brain records it on its own day (log_habit "day").
        if ("امبارح" in words || "امس" in words) return null
        fun minutes(): Double? {
            val said = tokens(t)
            val at = said.indices.firstOrNull { durationAt(said, it) != null } ?: return null
            // A quantity we couldn't read ("1/2 ساعه") must not turn into one whole unit.
            if (said.getOrNull(at - 1)?.any { it.isDigit() } == true) return null
            return durationAt(said, at)?.let { it.seconds / 60.0 }
        }
        return when (verb) {
            "قريت", "قرات", "خلصت" -> {
                val i = words.indexOfFirst { it.startsWith("صفح") }
                val pages: Double? = when {
                    i < 0 -> null
                    words[i] == "صفحتين" -> 2.0
                    else -> count(words, i) ?: 1.0
                }
                val quran = words.any { it.contains("قران") || it == "ورد" || it == "وردي" || it == "جزء" }
                when {
                    pages != null -> LocalIntent.Habit(if (quran) "quran" else "reading", pages, "pages")
                    quran && "جزء" in words -> LocalIntent.Habit("quran", 20.0, "pages")
                    else -> minutes()?.let { LocalIntent.Habit(if (quran) "quran" else "reading", it, "minutes") }
                }
            }
            "ذاكرت", "ذكرت", "زاكرت" -> minutes()?.let { LocalIntent.Habit("study", it, "minutes") }
            "نمت" -> minutes()?.let { LocalIntent.Habit("sleep", it / 60.0, "hours") }
            "اتمرنت", "لعبت", "جريت" -> minutes()?.let { LocalIntent.Habit("exercise", it, "minutes") }
            // "مشيت من ساعة" = left an hour ago, not an hour of walking.
            "مشيت", "اتمشيت", "تمشيت" -> if (words.any { it in setOf("من", "بعد", "قبل") }) null
                else minutes()?.let { LocalIntent.Habit("walking", it, "minutes") }
            "شربت" -> {
                if (words.none { it.startsWith("مي") || it.startsWith("ماي") || it.startsWith("كوباي") || it.startsWith("كباي") }) return null
                val i = words.indexOfFirst { it.startsWith("كوباي") || it.startsWith("كباي") }
                val cups = when {
                    i < 0 -> 1.0
                    words[i].endsWith("تين") -> 2.0
                    else -> count(words, i) ?: 1.0
                }
                LocalIntent.Habit("water", cups, "cups")
            }
            else -> null
        }
    }

    private val streakRegex = Regex("""(?:ال|لل|ل|ب|بال)?(?:ستريك(?:ات|س)?(?:ي)?|streaks?)""")
    private val streakQuestionWords = setOf(
        "وريني", "هات", "كام", "كم", "ايه", "عندي", "بتاعي", "بتاعتي", "بتوعي", "اخبار", "وصل", "وصلت", "لكام", "بقي", "انا", "my", "show",
    )

    /** Whether the message is about streaks ("ستريك" / "streak"). */
    fun mentionsStreak(text: String) = normalize(text).split(' ').any { streakRegex.matches(it) }

    private val rememberRegex = Regex("^\\s*(افتكر|افتكري|احفظ|سجل|سجّل|remember)\\s+(?:((?:ان|أن|إن)ّ?|that)\\s+)?(.+)$")

    private val alarmWords = listOf("صحيني", "صحّيني", "منبه", "نبهني", "فوقني", "اصحيني", "صحيه")
    private val timerWords = setOf("تايمر", "مؤقت", "موقت", "timer", "عداد")
    /** Words an alarm or timer request may carry without changing what it asks for. Any other word goes to the big brain. */
    private val setFillers = setOf(
        "اعمل", "اعملي", "اعمللي", "حط", "حطلي", "حطيلي", "اظبط", "اظبطلي", "ظبط", "ظبطلي", "اضبط", "اضبطلي",
        "انا", "عايز", "عايزه", "عاوز", "عاوزه", "علي", "ع", "ل", "set", "an", "a", "for",
    )
    private val alarmVerbs = alarmWords.map { normalize(it) }.toSet() + "alarm"
    private val alarmFillers = setFillers + setOf("الساعه", "ال", "في", "بكره", "بكرا", "النهارده", "انهارده", "at")
    private val timerFillers = setFillers + setOf("لمده", "من", "دلوقتي")

    private enum class DayPart { MORNING, NOON, EVENING, NIGHT }
    private val dayParts = mapOf(
        "الصبح" to DayPart.MORNING, "صباحا" to DayPart.MORNING, "صباح" to DayPart.MORNING, "الصباح" to DayPart.MORNING,
        "الفجر" to DayPart.MORNING, "فجرا" to DayPart.MORNING, "am" to DayPart.MORNING,
        "الضهر" to DayPart.NOON, "الظهر" to DayPart.NOON, "ظهرا" to DayPart.NOON,
        "العصر" to DayPart.EVENING, "عصرا" to DayPart.EVENING, "المغرب" to DayPart.EVENING, "العشا" to DayPart.EVENING, "العشاء" to DayPart.EVENING,
        "مساء" to DayPart.EVENING, "المسا" to DayPart.EVENING, "المساء" to DayPart.EVENING, "pm" to DayPart.EVENING,
        "بالليل" to DayPart.NIGHT, "بليل" to DayPart.NIGHT, "الليل" to DayPart.NIGHT, "ليلا" to DayPart.NIGHT,
    )
    /** Minutes of an hour (or seconds of a minute). */
    private val fractions = mapOf("نص" to 30, "نصف" to 30, "ربع" to 15, "تلت" to 20, "ثلث" to 20)
    private val minuteWords = setOf("دقيقه", "دقايق", "دقائق")
    private val singleUnits = setOf("ثانيه", "دقيقه", "ساعه", "sec", "min", "hour")
    private val askingWords = setOf("كام", "كم", "ليه", "امتي")

    private val openWords = setOf("افتح", "افتحلي", "شغل", "شغلي", "open")
    private val fillerWords = setOf("لي", "ليا", "تطبيق", "برنامج", "ابلكيشن", "app")
    /** After the first word of an app's name these start something else to do ("… على اغنية", "… ابعت لأحمد"). */
    private val notInAppName = setOf(
        "و", "علي", "في", "من", "اللي", "عشان", "بعدين", "ثم", "and", "then",
        "ابعت", "اكتب", "شغل", "دور", "ابحث", "قول", "رد", "كلم", "اتصل", "هات", "شوف", "اعمل", "صور", "امسح", "نزل",
    )

    private val timeQuestions = listOf("الساعه كام", "الساعه كم", "كام الساعه", "الوقت كام", "الوقت كم", "what time")
    private val dateQuestions = listOf(
        "النهارده ايه", "النهارده كام", "تاريخ النهارده", "التاريخ ايه", "التاريخ كام",
        "احنا يوم ايه", "احنا في يوم", "انهي يوم", "اليوم ايه", "what day", "today's date",
    )

    private val questionFillers = setOf("هو", "هي", "طب", "طيب", "قولي", "قوللي", "دلوقتي", "فضلك", "من", "is", "it", "the", "now")
    private val timeQuestionWords = setOf("الساعه", "كام", "كم", "الوقت", "بقت", "what", "time")
    private val dateQuestionWords = setOf(
        "النهارده", "ايه", "كام", "تاريخ", "التاريخ", "احنا", "يوم", "في", "انهي", "اليوم", "الشهر", "what", "what's", "day", "date", "today", "today's",
    )

    private val valuesByWord = mapOf(
        "واحد" to 1, "واحده" to 1, "اتنين" to 2, "اثنين" to 2, "تلاته" to 3, "ثلاثه" to 3, "تلات" to 3,
        "اربعه" to 4, "اربع" to 4, "خمسه" to 5, "خمس" to 5, "سته" to 6, "ست" to 6, "سبعه" to 7, "سبع" to 7,
        "تمانيه" to 8, "ثمانيه" to 8, "تمن" to 8, "تسعه" to 9, "تسع" to 9, "عشره" to 10, "عشر" to 10,
        "حداشر" to 11, "اتناشر" to 12, "تلتاشر" to 13, "اربعتاشر" to 14, "خمستاشر" to 15,
        "ستاشر" to 16, "سبعتاشر" to 17, "تمنتاشر" to 18, "تسعتاشر" to 19, "عشرين" to 20, "تلاتين" to 30, "اربعين" to 40,
        "خمسين" to 50, "ستين" to 60,
    )

    private val hourWords = mapOf(
        "واحده" to 1, "اتنين" to 2, "تلاته" to 3, "اربعه" to 4, "خمسه" to 5, "سته" to 6,
        "سبعه" to 7, "تمانيه" to 8, "تسعه" to 9, "عشره" to 10, "حداشر" to 11, "اتناشر" to 12,
    ).flatMap { (w, n) -> listOf(w to n, "ال$w" to n) }.toMap() + mapOf(
        "الحاديه" to 1, "الثانيه" to 2, "التانيه" to 2, "الثالثه" to 3, "التالته" to 3, "الرابعه" to 4, "الخامسه" to 5,
        "السادسه" to 6, "السابعه" to 7, "الثامنه" to 8, "التامنه" to 8, "التاسعه" to 9, "العاشره" to 10,
    )

    /** Arabic / slang names → the English name usually shown on the phone. */
    private val appAliases = mapOf(
        "واتساب" to "WhatsApp", "واتس" to "WhatsApp", "الواتس" to "WhatsApp", "whatsapp" to "WhatsApp",
        "يوتيوب" to "YouTube", "اليوتيوب" to "YouTube", "youtube" to "YouTube",
        "فيسبوك" to "Facebook", "فيس" to "Facebook", "الفيس" to "Facebook", "فيس بوك" to "Facebook",
        "انستجرام" to "Instagram", "انستا" to "Instagram", "انستاجرام" to "Instagram",
        "تيك توك" to "TikTok", "تيكتوك" to "TikTok",
        "كاميرا" to "Camera", "الكاميرا" to "Camera",
        "اعدادات" to "Settings", "الاعدادات" to "Settings", "الضبط" to "Settings",
        "كروم" to "Chrome", "جوجل" to "Google", "خرايط" to "Maps", "الخرايط" to "Maps", "خرائط" to "Maps",
        "جيميل" to "Gmail", "الجيميل" to "Gmail", "الايميل" to "Gmail",
        "تليجرام" to "Telegram", "التليجرام" to "Telegram", "ماسنجر" to "Messenger", "الماسنجر" to "Messenger",
        "سناب" to "Snapchat", "سناب شات" to "Snapchat", "تويتر" to "X", "اكس" to "X",
        "الاستوديو" to "Gallery", "المعرض" to "Gallery", "الصور" to "Photos",
        "الساعه" to "Clock", "المنبه" to "Clock", "الاله الحاسبه" to "Calculator", "الحاسبه" to "Calculator",
        "سبوتيفاي" to "Spotify", "نتفليكس" to "Netflix", "التقويم" to "Calendar", "الكالندر" to "Calendar",
        "الرسايل" to "Messages", "الرسائل" to "Messages", "التليفون" to "Phone", "الاتصال" to "Phone",
        "الملفات" to "Files", "المتجر" to "Play Store", "بلاي ستور" to "Play Store", "البلاي ستور" to "Play Store",
        "انغامي" to "Anghami", "الانغامي" to "Anghami", "شات جي بي تي" to "ChatGPT",
    )
}
