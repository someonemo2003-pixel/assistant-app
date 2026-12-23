package com.myassistant.app.fast

/**
 * Understands short, common requests (mostly Egyptian Arabic) instantly, without any AI call.
 * Pure Kotlin (no Android) so it's unit-tested in CI.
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
            val fact = m.groupValues[2].trim().trimEnd('.', '!', '؟', '?')
            if (fact.length >= 3) return LocalIntent.Remember(fact)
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
        if (wantsTimer || durationOnly) return parseDuration(amounts)?.let { LocalIntent.Timer(it) }
        if (wantsAlarm) {
            // "نبهني بعد 10 دقايق" is really a timer.
            if ("بعد" in words) return parseDuration(amounts.dropWhile { it != "بعد" }.drop(1))?.let { LocalIntent.Timer(it) }
            return parseClock(timed, amounts)?.let { (h, m) -> LocalIntent.Alarm(h, m) }
        }

        if (wantsOpen) {
            val verb = words.first()
            val rest = words.drop(1).filterNot { it in fillerWords }.joinToString(" ")
            if (rest.isEmpty()) return null
            val known = appAliases[rest] ?: appAliases[rest.removePrefix("ال")]
            // "شغّل" is also used for music/videos, so only accept it for known apps.
            if (verb != "افتح" && verb != "open" && known == null) return null
            val originalName = original.split(Regex("\\s+")).drop(1)
                .filterNot { normalize(it) in fillerWords }
                .joinToString(" ").trim().trimEnd('.', '!', '؟', '?')
            return LocalIntent.OpenApp(listOfNotNull(known, originalName).distinct())
        }

        if (timeQuestions.any { it in t }) return LocalIntent.AskTime
        if (dateQuestions.any { it in t }) return LocalIntent.AskDate
        return null
    }

    // ---------- time of day ----------

    /** Returns (hour 0-23, minute) or null if no time was found. */
    fun parseClock(t: String, words: List<String>): Pair<Int, Int>? {
        var hour: Int? = null
        var minute = 0

        Regex("(\\d{1,2})\\s*[:.]\\s*(\\d{2})").find(t)?.let {
            hour = it.groupValues[1].toInt()
            minute = it.groupValues[2].toInt()
        }
        if (hour == null) {
            Regex("(?<![\\d])(\\d{1,2})(?![\\d])(?:\\s*و\\s*(\\d{1,2})(?![\\d])(?!\\s*(?:دقيق|دقاي)))?").find(t)?.let {
                hour = it.groupValues[1].toInt()
                it.groupValues[2].takeIf { s -> s.isNotEmpty() }?.let { m -> minute = m.toInt() }
            }
        }
        if (hour == null) {
            for (i in words.indices) {
                val w = words[i]
                val n = hourWords[w] ?: hourWords[w.removePrefix("ال")]
                if (n != null && !(w == "الثانيه" && words.getOrNull(i + 1) != "عشر")) {
                    hour = if ((w.startsWith("ال") && words.getOrNull(i + 1) == "عشر")) n + 10 else n
                    break
                }
            }
        }
        var h = hour ?: return null

        when {
            hasAny(t, "الا ربع") -> { h -= 1; minute = 45 }
            hasAny(t, "الا تلت", "الا ثلث") -> { h -= 1; minute = 40 }
            hasAny(t, "ونص", "و نص") -> minute = 30
            hasAny(t, "وربع", "و ربع") -> minute = 15
            hasAny(t, "وتلت", "وثلث", "و تلت") -> minute = 20
        }
        if (h < 0) h = 23

        val pm = hasAny(t, "بالليل", "بليل", "مساء", "المسا", "العصر", "المغرب", "العشا", "pm")
        val noon = hasAny(t, "الضهر", "الظهر")
        val am = hasAny(t, "الصبح", "صباحا", "الفجر", "صباح", "am")
        if (h in 1..11 && (pm || (noon && h <= 5))) h += 12
        if (h == 12 && am) h = 0
        if (h !in 0..23 || minute !in 0..59) return null
        return h to minute
    }

    // ---------- durations ----------

    fun parseDuration(words: List<String>): Int? {
        val text = words.joinToString(" ")
        var total = 0
        if (hasAny(text, "نص ساعه")) total += 1800
        if (hasAny(text, "ربع ساعه")) total += 900
        if (hasAny(text, "ساعه ونص")) total += 1800
        for (i in words.indices) {
            val unit = unitSeconds(words[i]) ?: continue
            val (secs, explicit) = unit
            if (explicit) { total += secs; continue }
            val prev = words.getOrNull(i - 1)
            val n = prev?.toIntOrNull() ?: prev?.let { valuesByWord[it] }
            when {
                n != null -> total += n * secs
                prev == "نص" || prev == "ربع" -> Unit // handled above
                else -> total += secs
            }
        }
        if (total == 0) {
            // "تايمر 10" → minutes
            words.firstNotNullOfOrNull { it.toIntOrNull() }?.let { total = it * 60 }
        }
        return total.takeIf { it in 1..86_400 }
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
        // Another day's entry: the big brain records it on its own day (log_habit "day").
        if ("امبارح" in words || "امس" in words) return null
        fun minutes(): Double? {
            if ("نص ساعه" in t) return 30.0
            if ("ربع ساعه" in t) return 15.0
            if ("ساعتين" in words) return 120.0
            for (i in words.indices) {
                when (words[i]) {
                    "ساعه", "ساعات" -> return (count(words, i) ?: 1.0) * 60 + if ("ونص" in words) 30 else 0
                    "دقيقه", "دقايق", "دقائق" -> return count(words, i)
                    "دقيقتين" -> return 2.0
                }
            }
            return null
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

    private val streakRegex = Regex("""(?:ال|لل|ل|ب|بال)?(?:ستريك(?:ات)?(?:ي)?|streaks?)""")
    private val streakQuestionWords = setOf(
        "وريني", "هات", "كام", "كم", "ايه", "عندي", "بتاعي", "بتاعتي", "بتوعي", "اخبار", "وصل", "وصلت", "لكام", "بقي", "انا", "my", "show",
    )

    /** Whether the message is about streaks ("ستريك" / "streak"). */
    fun mentionsStreak(text: String) = normalize(text).split(' ').any { streakRegex.matches(it) }

    private val rememberRegex = Regex("^\\s*(افتكر|افتكري|احفظ|سجل|سجّل|remember)\\s+(?:ان|أن|إن|انّ|that\\s+)?\\s*(.+)$")

    private val alarmWords = listOf("صحيني", "صحّيني", "منبه", "نبهني", "فوقني", "اصحيني", "صحيه")
    private val timerWords = setOf("تايمر", "مؤقت", "موقت", "timer", "عداد")
    private val openWords = setOf("افتح", "افتحلي", "شغل", "شغلي", "open")
    private val fillerWords = setOf("لي", "ليا", "تطبيق", "برنامج", "ابلكيشن", "app")

    private val timeQuestions = listOf("الساعه كام", "الساعه كم", "كام الساعه", "الوقت كام", "الوقت كم", "what time")
    private val dateQuestions = listOf(
        "النهارده ايه", "النهارده كام", "تاريخ النهارده", "التاريخ ايه", "التاريخ كام",
        "احنا يوم ايه", "احنا في يوم", "انهي يوم", "اليوم ايه", "what day", "today's date",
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
        // ordinal forms after removing "ال": السابعه → سابعه
        "حاديه" to 1, "ثانيه" to 2, "تانيه" to 2, "ثالثه" to 3, "تالته" to 3, "رابعه" to 4, "خامسه" to 5,
        "سادسه" to 6, "سابعه" to 7, "ثامنه" to 8, "تامنه" to 8, "تاسعه" to 9, "عاشره" to 10,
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
