package com.myassistant.app.cycles

import android.content.Context
import com.myassistant.app.fast.FastParser
import com.myassistant.app.memory.ArabicText
import com.myassistant.app.streaks.StreakMath
import com.myassistant.app.tools.int
import com.myassistant.app.tools.str
import com.myassistant.app.ui.cycles.CycleDraft
import com.myassistant.app.ui.cycles.CycleUnit
import com.myassistant.app.ui.cycles.CyclesRules
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate

/** What a "record this" from the chat comes to. */
sealed interface CyclePlan {
    /** Nothing to change, or something to ask first. */
    data class Say(val text: String) : CyclePlan
    class Do(val said: String, val act: (Context) -> CycleOutcome) : CyclePlan
}

/** How the chat understands and words Streaks. Pure (no store, no Android), so it's unit-tested. */
object CycleTalk {
    // ---------- what a message is about ----------

    private const val DAY_WORDS = "سبت|حد|اتنين|تلات|اربع|خميس|جمعه"
    /** A repeat: "كل 3 أيام", "كل يومين", "كل سبت", "يوم ويوم". */
    private val every = Regex("(?<!\\p{L})(?:كل (?:\\d+|يومين|اسبوعين|شهرين|(?:ال)?(?:$DAY_WORDS)|خمس|ست|سبع|تمن|تسع|عشر)|يوم ويوم|every (?:\\d+|other|two|three))")

    /** Whether [text] says "ستريك", or a repeat an ordinary reminder may not have. */
    fun mentions(text: String): Boolean = FastParser.mentionsStreak(text) || every.containsMatchIn(FastParser.normalize(text))

    private val habit = Regex("(?<!\\p{L})(?:[وبل]?(?:ال)?|لل)(?:عاده|عادات|عادتي|عاداتي)(?!\\p{L})|(?<!\\p{L})habits?(?!\\p{L})")
    /** Whether [text] says "عادة": the daily goals, not Streaks. */
    fun mentionsHabit(text: String): Boolean = habit.containsMatchIn(ArabicText.fold(text).lowercase())

    /** Too common in both titles and messages to tell anything. */
    private val common = Regex("(?:ساع|دقيق|دقايق|يوم|ايام|اسبوع|اسابيع|شهر|شهور|مره|مرات|صفح|كل|بعد|قبل|انا|عايز|عاوز|نهارد|امبارح|بكر).*|\\d+")
    private fun telling(text: String) = ArabicText.terms(FastParser.normalize(text)).filter { it.length >= 3 && !common.matches(it) }

    /** The same word said differently: "سقيت" and "أسقي", "مشيت" and "المشي". */
    private fun alike(a: String, b: String): Boolean {
        if (a == b) return true
        val need = maxOf(3, minOf(a.length, b.length) - 1)
        return (0..a.length - need).any { a.substring(it, it + need) in b }
    }

    /** Whether [text] may be about one of the streaks called [titles]. Only decides what the model gets to see, so a wrong yes costs little. */
    fun named(text: String, titles: List<String>): Boolean {
        val said = telling(text)
        return said.isNotEmpty() && titles.any { t -> telling(t).any { w -> said.any { alike(it, w) } } }
    }

    /** Whether one of [titles] is the daily habit [habit] (log_habit's name for it), so "مشيت ساعة" may be meant for it too. */
    fun sameHabit(habit: String, titles: List<String>): Boolean =
        titles.any { t -> StreakMath.key(t) == habit || ArabicText.words(t).any { StreakMath.key(it) == habit } }

    // ---------- which streak ----------

    private fun flat(s: String) = FastParser.normalize(s)

    /** The streak called [name] ("#3" also works), or what to tell the model when it isn't clear. */
    fun find(all: List<CycleInfo>, name: String): Pair<CycleInfo?, String> {
        if (name.isBlank()) return null to "Missing streak name"
        val asked = flat(name)
        Regex("#?(\\d+)").matchEntire(asked)?.let { m -> all.firstOrNull { it.cycle.id == m.groupValues[1].toLongOrNull() }?.let { return it to "" } }
        val exact = all.filter { flat(it.cycle.title) == asked }
        // Whole words only: "مشي" is not "أمشي الكلب".
        val said = ArabicText.words(asked).toSet()
        val near = exact.ifEmpty { all.filter { ArabicText.words(flat(it.cycle.title)).toSet().let { t -> t.isNotEmpty() && said.isNotEmpty() && (t.containsAll(said) || said.containsAll(t)) } } }
        if (near.size == 1) return near.first() to ""
        // Words in common are a guess: never enough to change something.
        val maybe = near.ifEmpty { all.filter { named(name, listOf(it.cycle.title)) } }
        return null to if (maybe.isNotEmpty()) "Which one does the user mean? ${which(maybe)}. Ask only if the chat doesn't tell, then use its #number."
        else "No such streak: $name. " + if (all.isEmpty()) "There are none yet." else "There are: ${which(all)}."
    }

    /** The one with exactly this name; the first when two share it. */
    fun same(all: List<CycleInfo>, title: String): CycleInfo? = all.firstOrNull { flat(it.cycle.title) == flat(title) }

    fun which(all: List<CycleInfo>) = all.take(20).joinToString("; ") { "#${it.cycle.id} ${it.cycle.title} (${CycleMath.repeatText(it.state.rule)})" }

    // ---------- reading what the model sent ----------

    private val english = mapOf(
        "sat" to DayOfWeek.SATURDAY, "sun" to DayOfWeek.SUNDAY, "mon" to DayOfWeek.MONDAY, "tue" to DayOfWeek.TUESDAY,
        "wed" to DayOfWeek.WEDNESDAY, "thu" to DayOfWeek.THURSDAY, "fri" to DayOfWeek.FRIDAY,
    )
    private val arabic = mapOf(
        "سبت" to DayOfWeek.SATURDAY, "احد" to DayOfWeek.SUNDAY, "حد" to DayOfWeek.SUNDAY, "اتنين" to DayOfWeek.MONDAY, "اثنين" to DayOfWeek.MONDAY,
        "تلات" to DayOfWeek.TUESDAY, "ثلاثاء" to DayOfWeek.TUESDAY, "اربع" to DayOfWeek.WEDNESDAY, "اربعاء" to DayOfWeek.WEDNESDAY,
        "خميس" to DayOfWeek.THURSDAY, "جمعه" to DayOfWeek.FRIDAY,
    )

    /** "sat, wednesday" or "السبت والأربع"; null when a word in it is no day. */
    fun weekdays(text: String): Set<DayOfWeek>? = flat(text).split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() && it != "و" && it != "and" }.map { w ->
        english[w.take(3)]?.takeIf { d -> d.name.lowercase().startsWith(w.removeSuffix("s")) }
            ?: arabic[w.removePrefix("و").removePrefix("ال").removeSuffix("ء")] ?: arabic[w.removePrefix("و").removePrefix("ال")] ?: return null
    }.toSet().ifEmpty { null }

    /** "today", "yesterday" or yyyy-MM-dd; null when it's none of them. */
    fun day(text: String, today: Long): Long? = when (val t = flat(text)) {
        "", "today", "النهارده" -> today
        "yesterday", "امبارح" -> today - 1
        "tomorrow", "بكره" -> today + 1
        else -> runCatching { LocalDate.parse(t).toEpochDay() }.getOrNull()
    }

    fun date(day: Long): String = LocalDate.ofEpochDay(day).toString()

    /** [base] with what [a] changes in it, or what is wrong with [a]. [base] of a new streak has no id. */
    fun draft(base: CycleDraft, a: JSONObject, today: Long): Pair<CycleDraft?, String> {
        fun has(key: String) = a.has(key) && !a.isNull(key) && a.str(key).isNotEmpty()
        var d = base
        if (has("title")) d = d.copy(title = a.str("title"))
        if (has("notes")) d = d.copy(notes = a.str("notes"))

        val every = a.int("every")
        if (has("every") && every == null) return null to "Invalid every: a whole number is needed"
        val unit = when (a.str("unit").lowercase()) {
            "" -> null
            "day", "days" -> CycleUnit.DAY
            "week", "weeks" -> CycleUnit.WEEK
            "month", "months" -> CycleUnit.MONTH
            else -> return null to "Invalid unit: day, week or month"
        }
        when {
            has("weekdays") -> d = d.copy(unit = CycleUnit.WEEKDAYS, weekdays = weekdays(a.str("weekdays")) ?: return null to "Invalid weekdays: use sat, sun, mon, tue, wed, thu, fri")
            every != null || unit != null -> {
                val now = unit ?: base.unit.takeIf { base.id != null && it != CycleUnit.WEEKDAYS } ?: CycleUnit.DAY
                d = d.copy(unit = now, every = (every ?: 1).toString())
            }
            base.id == null -> return null to "Missing how often: 'every' with 'unit', or 'weekdays'. Ask the user"
        }
        when (a.str("dates").lowercase()) {
            "" -> Unit
            "fixed" -> d = d.copy(fixed = true)
            "from_last" -> d = d.copy(fixed = false)
            else -> return null to "Invalid dates: from_last or fixed"
        }
        if (has("must_days")) {
            val asked = a.str("must_days")
            val days = if (asked.lowercase() in setOf("none", "off", "no")) emptySet() else weekdays(asked) ?: return null to "Invalid must_days: use sat, sun, mon, tue, wed, thu, fri, or none"
            if (days.isNotEmpty() && !d.canMust) return null to "Invalid must_days: only with 'every' and 'unit', and dates=from_last"
            d = d.copy(must = days)
        }
        if (has("start")) {
            val start = day(a.str("start"), today) ?: return null to "Invalid start: yyyy-MM-dd"
            if (start < today) return null to "Invalid start: it has passed. Leave it out, and record a time already done with streak_mark and its day"
            d = d.copy(start = start)
        }
        fun clock(text: String): Int? = Regex("(\\d{1,2}):(\\d{2})").matchEntire(FastParser.normalize(text))?.let { m ->
            (m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()).takeIf { it < 24 * 60 && m.groupValues[2].toInt() < 60 }
        }
        when (val r = a.str("remind_at").lowercase()) {
            "" -> Unit
            "off" -> d = d.copy(remindOn = false)
            else -> d = d.copy(remindOn = true, remindAt = clock(r) ?: return null to "Invalid remind_at: HH:mm or off")
        }
        when (val r = a.str("must_remind_at").lowercase()) {
            "" -> Unit
            "same" -> d = d.copy(mustAt = null)
            else -> {
                if (d.must.isEmpty() || !d.canMust) return null to "Invalid must_remind_at: it has no must_days"
                if (!d.remindOn) return null to "Invalid must_remind_at: its reminder is off. It needs remind_at too: ask the user for the usual time"
                d = d.copy(mustAt = clock(r) ?: return null to "Invalid must_remind_at: HH:mm or same")
            }
        }
        a.int("grace")?.let { if (it < 0) return null to "Invalid grace: 0 or more days"; d = d.copy(grace = it) }
        a.int("target")?.let { d = d.copy(target = if (it == 0) "" else it.toString()) }
        return d to ""
    }

    /** What is wrong with a draft, in the page's own words. */
    fun problem(d: CycleDraft): String = "Invalid: " + listOfNotNull(d.titleError, d.everyError, d.targetError).joinToString("; ")

    /** Whether [rule] would break a run that is still alive. */
    fun endsRun(info: CycleInfo, rule: CycleRule): Boolean =
        CycleMath.state(info.rules + rule.copy(from = info.state.today, at = Long.MAX_VALUE), info.events, info.state.today).count < info.state.count

    // ---------- recording ----------

    /** What [action] on [day] comes to. [dayGiven]: the user named a day. [aheadOf]: they agreed to record it before this date. */
    fun plan(info: CycleInfo, action: String, day: Long, dayGiven: Boolean, aheadOf: String): CyclePlan {
        val s = info.state
        val id = info.cycle.id
        fun on(d: Long) = CycleMath.dayText(d, s.today)
        /** Settling a date that hasn't come moves the ones after it, so the user hears that first. */
        fun ahead() = if (s.due <= s.today || aheadOf == date(s.due)) null else CyclePlan.Say(
            "Which does the user want? Nothing recorded: it isn't due until ${on(s.due)}. ${CyclesRules.earlyEffect(info)} Ask whether to record it now; if they agree call again with ahead_of=${date(s.due)}",
        )
        return when (action) {
            "done" -> when {
                day > s.today -> CyclePlan.Say("Invalid day: it hasn't come yet")
                day < s.today -> {
                    val edit = CycleEdit.Add(day)
                    val effect = CyclesRules.effect(info, edit) ?: return CyclePlan.Say("Already recorded for ${on(day)}, nothing added.\n${line(info)}")
                    CyclePlan.Do("Recorded for ${on(day)}. $effect") { Cycles.correct(it, id, edit) }
                }
                s.doneToday -> CyclePlan.Say("Already recorded today, nothing added.\n${line(info)}")
                s.paused -> CyclePlan.Say("Not possible: it is paused. Ask the user whether to go on with it first (resume)")
                !s.canDo -> CyclePlan.Say("Not possible: this date was already recorded ahead of time.\n${line(info)}")
                else -> ahead() ?: CyclePlan.Do(
                    "Recorded." + if (s.total + 1 == info.cycle.target) " وصل لهدفه: ${info.cycle.target}!" else "",
                ) { Cycles.done(it, info.token) }
            }
            "skip" -> CyclePlan.Say("Not possible: a streak can't be skipped. If they can't do it for a while, offer to pause it")
            "undo" -> {
                val entries = info.events.filter { it.kind == CycleEventKind.DONE || it.kind == CycleEventKind.SKIP }
                val last = entries.lastOrNull { it.day == day }
                if (last != null) CyclePlan.Do("Took back what was recorded for ${on(day)}.") { Cycles.correct(it, id, CycleEdit.Remove(last.id)) }
                else CyclePlan.Say("Which day? Nothing is recorded for ${on(day)}. " + (entries.lastOrNull()?.let { "The last record is on ${date(it.day)}: ask before taking that back" } ?: "There is no record at all"))
            }
            "pause" -> if (s.paused) CyclePlan.Say("Already paused.\n${line(info)}") else CyclePlan.Do("Paused.") { Cycles.pause(it, id) }
            "resume" -> if (!s.paused) CyclePlan.Say("Already going on.\n${line(info)}") else {
                val earliest = CycleMath.earliest(s)
                val due = CycleMath.first(s.rule, if (dayGiven) maxOf(day, earliest) else earliest)
                CyclePlan.Do("Going on again.") { Cycles.resume(it, id, due) }
            }
            else -> CyclePlan.Say("Invalid action: done, undo, pause or resume")
        }
    }

    // ---------- wording ----------

    private fun standing(info: CycleInfo): String = CyclesRules.item(info, 0).let { c ->
        when (c.status) {
            CycleStatus.GRACE -> if (c.lastChance && !c.restart) "آخر فرصة النهارده" else "كان ميعادها ${c.dueText}، والسماح لحد ${c.graceEndText}"
            CycleStatus.DUE -> if (c.mustToday) "لازم النهارده" else "ميعادها النهارده"
            CycleStatus.BROKEN -> "السلسلة وقفت، والجاية ${c.dueText}"
            CycleStatus.UPCOMING -> "الجاية ${c.dueText}"
            CycleStatus.DONE_TODAY -> "اتعملت النهارده، والجاية ${c.dueText}"
            CycleStatus.PAUSED -> "واقفة مؤقتًا"
        }
    }

    /** "أسقي الزرع (كل 3 أيام): ميعادها النهارده · مرتين ورا بعض · آخر مرة الأحد 20/12 · التذكير 8:00 م". Ready to show. */
    fun line(info: CycleInfo): String = buildString {
        val s = info.state
        append(info.cycle.title).append(" (").append(CycleMath.repeatText(s.rule)).append("): ").append(standing(info))
        append(" · ").append(CycleMath.countText(s.count))
        info.cycle.target?.let { append(" · الإجمالي ").append(s.total).append(" من ").append(it) }
        s.lastDone?.let { append(" · آخر مرة ").append(CycleMath.dayText(it, s.today)) }
        if (!s.paused) append(" · ").append(info.cycle.remindAt?.let { "التذكير " + CycleMath.clock(it) } ?: "من غير تذكير")
        info.cycle.mustAt?.let { append("، و").append(CycleMath.daysText(s.rule.must)).append(" ").append(CycleMath.clock(it)) }
    }

    private fun ordered(all: List<CycleInfo>): List<CycleInfo> {
        val byId = all.associateBy { it.cycle.id }
        return CyclesRules.order(all.map { CyclesRules.item(it, 0) }).mapNotNull { byId[it.id] }
    }

    fun report(all: List<CycleInfo>, oldHabits: Boolean): String =
        if (all.isEmpty()) "مفيش ستريكات لسه. قولّي مثلًا: ستريك أسقي الزرع كل 3 أيام." +
            (if (oldHabits) "\nعاداتك اليومية القديمة موجودة في «العادات والمهام»." else "")
        else ordered(all).joinToString("\n") { line(it) }

    /** One streak with its record. */
    fun details(info: CycleInfo): String = buildString {
        val c = CyclesRules.item(info, 0)
        appendLine(line(info))
        appendLine("أحسن رقم ${c.best} · الإجمالي ${c.total} · " + (if (c.fixed) "مواعيد ثابتة" else "بيتحسب من آخر مرة") + " · السماح ${info.state.rule.grace} يوم")
        if (c.notes.isNotBlank()) appendLine("ملاحظات: ${c.notes}")
        append(if (c.history.isEmpty()) "لسه مفيش حاجة متسجلة." else "السجل:")
        for (r in c.history.take(HISTORY)) append("\n").append(r.dayText).append(": ").append(when (r.kind.name) {
            "DONE" -> "اتعملت"; "SKIP" -> "اتعدّت"; "PAUSE" -> "وقفت مؤقتًا"; "RESUME" -> "كمّلت"; else -> "فاتت"
        }).append(r.dueText?.let { " (الميعاد $it)" }.orEmpty())
        if (c.history.size > HISTORY) append("\nوفيه ${c.history.size - HISTORY} أقدم في صفحة Streaks.")
    }

    /** For Nova's context: what waits for the user, and the names of the rest. Never the notes. Null when there are none. */
    fun contextLine(all: List<CycleInfo>): String? {
        if (all.isEmpty()) return null
        val (now, rest) = ordered(all).partition { it.state.status == CycleStatus.GRACE || it.state.status == CycleStatus.DUE }
        fun name(i: CycleInfo) = i.cycle.title.replace('\n', ' ').take(60)
        return (if (now.isEmpty()) "nothing due today" else "due: " + now.take(8).joinToString("; ") { "${name(it)} (${standing(it)}, ${CycleMath.countText(it.state.count)})" }) +
            (if (rest.isEmpty()) "" else ". Others: " + rest.take(15).joinToString("، ") { name(it) } + if (rest.size > 15) " …" else "")
    }

    private const val HISTORY = 15
}
