package com.myassistant.app.cycles

import com.myassistant.app.streaks.StreakMath
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class CycleKind(val key: String) {
    DAYS("days"), MONTHS("months"), WEEKDAYS("weekdays");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: DAYS }
}

/**
 * How often a streak comes, and from when ([from], an epoch day) that holds. A changed schedule is a new rule, so the
 * past keeps the one it was lived under. [start] is the first date it asks for.
 * [fixed]: the dates stand still however late the user is; otherwise the next one counts from the last time it was done.
 */
data class CycleRule(
    val kind: CycleKind,
    val every: Int = 1,
    val weekdays: Set<DayOfWeek> = emptySet(),
    val fixed: Boolean = false,
    val start: Long,
    val grace: Int = 0,
    val from: Long = start,
    val at: Long = 0,
    val id: Long = 0,
    /**
     * Days it must also be done on, whatever the count says ("every 3 days, and always on Friday"): done the day before
     * doesn't cover one, and one that passes ends the run with no grace. Only when dates count from the last time.
     */
    val must: Set<DayOfWeek> = emptySet(),
) {
    /** Chosen weekdays are fixed dates by nature. */
    val stands: Boolean get() = fixed || kind == CycleKind.WEEKDAYS
}

enum class CycleEventKind(val key: String) {
    DONE("done"), /** No longer offered; kept so streaks that have one still read right. */ SKIP("skip"), PAUSE("pause"), RESUME("resume");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

/**
 * Something that happened on [day]. [due]: the date it was done or skipped for (null: an extra time that counts for no
 * date), or for RESUME the first date to ask for again. [at] orders what happened on one day.
 */
data class CycleEvent(val id: Long, val day: Long, val kind: CycleEventKind, val due: Long? = null, val at: Long = id)

enum class MarkResult { DONE, SKIPPED, MISSED }

/** What became of one date. */
data class CycleMark(val due: Long, val result: MarkResult, val day: Long? = null)

enum class CycleStatus { GRACE, DUE, BROKEN, UPCOMING, DONE_TODAY, PAUSED }

/** Where a streak stands on [today]. Always worked out from its rules and events, never stored. */
data class CycleState(
    val today: Long,
    val rule: CycleRule,
    /** The date now open: the only one that can be done or skipped. */
    val due: Long,
    /** Times in a row, the longest run, and every time it was done. */
    val count: Int,
    val best: Int,
    val total: Int,
    val lastDone: Long?,
    val doneToday: Boolean,
    val paused: Boolean,
    /** Dates already settled, oldest first. */
    val marks: List<CycleMark>,
    /** The date the count alone asks for; [due] comes before it when a [CycleRule.must] day does. */
    val plain: Long = due,
) {
    val graceEnd: Long get() = CycleMath.graceEnd(rule, due)
    /** Today is a day it must be done on, and it wasn't yet. */
    val mustToday: Boolean get() = !paused && !doneToday && due <= today && CycleMath.isMust(rule, today)
    /** The last date was missed: the next time starts a new run. */
    val restart: Boolean get() = count == 0 && marks.lastOrNull()?.result == MarkResult.MISSED
    val lastChance: Boolean get() = status == CycleStatus.GRACE && today == graceEnd

    val status: CycleStatus get() = when {
        paused -> CycleStatus.PAUSED
        due < today -> CycleStatus.GRACE
        due == today -> CycleStatus.DUE
        doneToday -> CycleStatus.DONE_TODAY
        restart -> CycleStatus.BROKEN
        else -> CycleStatus.UPCOMING
    }

    /** Once a day; and with standing dates, one that was already settled ahead of time must pass first. */
    val canDo: Boolean get() = !paused && !doneToday && !settledAhead(rule, marks.lastOrNull(), due, today)
}

/** With standing dates, [day] is still before one already settled ahead of time (and the schedule wasn't changed since). */
private fun settledAhead(rule: CycleRule, last: CycleMark?, due: Long, day: Long) = rule.stands && last != null && day <= last.due && last.due < due

/** Dates, counting, reminder times and wording of "Streaks". Pure Kotlin (no Android), so it's unit-tested. */
object CycleMath {
    const val MAX_EVERY = 365
    const val MAX_GRACE = 7
    private const val MARKS_KEPT = 60
    /** Nova's day starts at 3 AM ([StreakMath.day]): a reminder before that belongs to the night of the day before. */
    private const val DAY_STARTS = 3 * 60

    fun today(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()) = StreakMath.day(now, zone)

    private fun date(day: Long) = LocalDate.ofEpochDay(day)

    // ---------- dates ----------

    /** Only from the day the rule holds: one added on Saturday doesn't look back at Friday. */
    fun isMust(r: CycleRule, day: Long) = !r.stands && day >= r.from && date(day).dayOfWeek in r.must

    /** The first [CycleRule.must] day that isn't before [day]; null when it has none. */
    private fun must(r: CycleRule, day: Long): Long? = if (r.stands || r.must.isEmpty()) null else maxOf(day, r.from).let { d -> (d..d + 6).first { isMust(r, it) } }

    /** The last day [due] can still be done: a must day is never put off, not even by the grace of a date before it. */
    fun graceEnd(r: CycleRule, due: Long): Long = (due + r.grace).let { end -> must(r, due)?.let { minOf(it, end) } ?: end }

    /** The date after [day]: what the count asks for, or a must day that comes before it. */
    fun next(r: CycleRule, day: Long): Long = counted(r, day).let { c -> must(r, day + 1)?.let { minOf(it, c) } ?: c }

    /** The date after [day] by the count. For standing dates that is the first one later than it, never before the rule's start. */
    private fun counted(r: CycleRule, day: Long): Long {
        val every = r.every.coerceAtLeast(1)
        return when {
            r.kind == CycleKind.WEEKDAYS -> {
                val days = r.weekdays.ifEmpty { setOf(date(r.start).dayOfWeek) }
                generateSequence(maxOf(day + 1, r.start)) { it + 1 }.first { date(it).dayOfWeek in days }
            }
            !r.fixed -> if (r.kind == CycleKind.MONTHS) date(day).plusMonths(every.toLong()).toEpochDay() else day + every
            day < r.start -> r.start
            r.kind == CycleKind.MONTHS -> {
                // Always counted from the start, so the 31st comes back after a short month.
                var k = ChronoUnit.MONTHS.between(date(r.start), date(day)) / every
                while (date(r.start).plusMonths(k * every).toEpochDay() <= day) k++
                date(r.start).plusMonths(k * every).toEpochDay()
            }
            else -> r.start + (Math.floorDiv(day - r.start, every.toLong()) + 1) * every
        }
    }

    /** The first date of [r] that isn't before [day]. */
    fun first(r: CycleRule, day: Long = r.start): Long = if (r.stands) next(r, day - 1) else day

    /** The next [n] dates, not before [day], if each is done on its day. */
    fun preview(r: CycleRule, n: Int = 3, day: Long = r.start): List<Long> = generateSequence(first(r, day)) { next(r, it) }.take(n).toList()

    /** The first day a new date may fall on, from today: see [free]. */
    fun earliest(s: CycleState): Long = free(s.rule, s.marks.lastOrNull(), s.due, s.lastDone, s.today)

    /** Not a day already recorded, since a day counts once, nor a standing date already settled ahead of time. */
    private fun free(rule: CycleRule, last: CycleMark?, due: Long, lastDone: Long?, day: Long): Long {
        val open = if (lastDone == day) day + 1 else day
        return if (last != null && settledAhead(rule, last, due, day)) maxOf(open, last.due + 1) else open
    }

    /** Days of grace a schedule can have: always over before the next date. */
    fun maxGrace(kind: CycleKind, every: Int, weekdays: Set<DayOfWeek>): Int = when (kind) {
        CycleKind.DAYS -> every - 1
        CycleKind.MONTHS -> MAX_GRACE
        CycleKind.WEEKDAYS -> weekdays.map { it.value }.sorted().let { d ->
            if (d.size < 2) 6 else (d.zipWithNext { a, b -> b - a } + (d.first() + 7 - d.last())).min() - 1
        }
    }.coerceIn(0, MAX_GRACE)

    // ---------- where it stands ----------

    /** [dues]: the date each done or skipped event turned out to be for. */
    class Result(val state: CycleState, val dues: Map<Long, Long?>)

    fun state(rules: List<CycleRule>, events: List<CycleEvent>, today: Long): CycleState = run(rules, events, today).state

    /** Goes through everything that happened, day by day, up to [today]. */
    fun run(rules: List<CycleRule>, events: List<CycleEvent>, today: Long): Result {
        val ruled = rules.sortedWith(compareBy({ it.from }, { it.at }, { it.id }))
        var rule = ruled.first()
        var due = first(rule)
        var plain = due
        /** The first date the user chose, for a new streak or after a pause: nothing is asked for before it. */
        var chosen: Long? = due
        var count = 0
        var best = 0
        var paused = false
        var lastDone: Long? = null
        val marks = ArrayDeque<CycleMark>()
        val dues = HashMap<Long, Long?>()

        fun settle(mark: CycleMark) { marks.addLast(mark); if (marks.size > MARKS_KEPT) marks.removeFirst() }

        fun after(day: Long) { due = next(rule, day); plain = counted(rule, day); chosen = null }

        /** Dates whose grace ended before [day] were missed. */
        fun passTo(day: Long) {
            while (!paused && graceEnd(rule, due) < day) {
                settle(CycleMark(due, MarkResult.MISSED))
                count = 0
                after(due)
            }
        }

        class Step(val day: Long, val at: Long, val act: () -> Unit)
        val steps = ruled.drop(1).map { r -> Step(r.from, r.at) {
            val open = free(rule, marks.lastOrNull(), due, lastDone, r.from)
            val waiting = chosen?.let { it > r.from } == true
            plain = when {
                // Counted from further back: only the grace changed, so the standing dates go on from the one now open.
                r.stands && r.start < minOf(due, r.from) -> first(r, due)
                r.start < r.from -> r.start // the open date, still in its grace
                else -> first(r, maxOf(r.start, open))
            }
            due = when {
                r.must.isEmpty() || waiting -> plain
                // From today, or tomorrow when it was done today: a date settled ahead of time doesn't cover a must day.
                else -> minOf(plain, must(r, if (lastDone == r.from) r.from + 1 else r.from) ?: plain)
            }
            chosen = if (waiting) due else null
            rule = r
        } } + events.map { e ->
            Step(e.day, e.at) {
                when (e.kind) {
                    CycleEventKind.DONE -> {
                        if (paused || settledAhead(rule, marks.lastOrNull(), due, e.day)) {
                            dues[e.id] = null
                        } else {
                            // Ahead of a must day it is for its own day: that one is still to come.
                            val date = if (e.day < due && isMust(rule, due)) e.day else due
                            dues[e.id] = date
                            settle(CycleMark(date, MarkResult.DONE, e.day))
                            count++
                            best = maxOf(best, count)
                            after(if (rule.stands) maxOf(due, e.day) else e.day)
                        }
                        lastDone = e.day
                    }
                    CycleEventKind.SKIP -> if (paused || isMust(rule, due)) dues[e.id] = null else {
                        dues[e.id] = due
                        settle(CycleMark(due, MarkResult.SKIPPED, e.day))
                        after(due)
                    }
                    CycleEventKind.PAUSE -> paused = true
                    CycleEventKind.RESUME -> { paused = false; due = first(rule, maxOf(e.due ?: e.day, free(rule, marks.lastOrNull(), due, lastDone, e.day))); plain = due; chosen = due }
                }
            }
        }
        for (s in steps.filter { it.day <= today }.sortedWith(compareBy({ it.day }, { it.at }))) { passTo(s.day); s.act() }
        passTo(today)

        val done = events.filter { it.kind == CycleEventKind.DONE && it.day <= today }
        return Result(
            CycleState(today, rule, due, count, best, done.size, done.maxOfOrNull { it.day }, done.any { it.day == today }, paused, marks.toList(), plain),
            dues,
        )
    }

    // ---------- reminders ----------

    /** When [minutes] after midnight comes for Nova's day [day]. */
    fun time(day: Long, minutes: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
        date(if (minutes < DAY_STARTS) day + 1 else day).atTime(minutes / 60, minutes % 60).atZone(zone).toInstant().toEpochMilli()

    /** The reminder's time on [day]: a must day may have its own ([mustAt]). */
    fun minutesOn(r: CycleRule, day: Long, minutes: Int, mustAt: Int?): Int = if (mustAt != null && isMust(r, day)) mustAt else minutes

    /** The first reminder after [now]: on the open date and each day of its grace, then on the date after it. */
    fun nextReminder(s: CycleState, minutes: Int, now: Long, zone: ZoneId = ZoneId.systemDefault(), mustAt: Int? = null): Long? {
        if (s.paused) return null
        return generateSequence(s.due) { next(s.rule, it) }.take(3)
            .flatMap { due -> (due..graceEnd(s.rule, due)).asSequence() }.map { time(it, minutesOn(s.rule, it, minutes, mustAt), zone) }.firstOrNull { it > now }
    }

    /** The time of today's reminder if it has come and the streak still waits; null otherwise. */
    fun reminderDue(s: CycleState, minutes: Int, now: Long, zone: ZoneId = ZoneId.systemDefault(), mustAt: Int? = null): Long? =
        time(s.today, minutesOn(s.rule, s.today, minutes, mustAt), zone).takeIf { it <= now && (s.status == CycleStatus.DUE || s.status == CycleStatus.GRACE) }

    /** What a notification says about today. */
    fun reminderText(s: CycleState): String = when {
        s.mustToday && s.count > 0 -> "لازم تتعمل النهارده ${dayName(date(s.today).dayOfWeek)}، وإلا السلسلة هتقف (${countText(s.count)})"
        s.lastChance && s.count > 0 -> "آخر فرصة النهارده عشان السلسلة تكمّل (${countText(s.count)})"
        s.status == CycleStatus.GRACE -> "كان ميعادها ${dayText(s.due, s.today)}، ولسه في السماح"
        s.count > 0 -> "ميعادها النهارده · ${countText(s.count)}"
        else -> "ميعادها النهارده"
    }

    // ---------- wording ----------

    private val dayNames = mapOf(
        DayOfWeek.SATURDAY to "السبت", DayOfWeek.SUNDAY to "الأحد", DayOfWeek.MONDAY to "الاتنين", DayOfWeek.TUESDAY to "التلات",
        DayOfWeek.WEDNESDAY to "الأربع", DayOfWeek.THURSDAY to "الخميس", DayOfWeek.FRIDAY to "الجمعة",
    )
    /** In the order an Egyptian week is read. */
    val week: List<DayOfWeek> = dayNames.keys.toList()
    fun dayName(d: DayOfWeek) = dayNames.getValue(d)

    private fun spell(n: Int, one: String, two: String, few: String, many: String) = when (n) {
        1 -> one; 2 -> two; in 3..10 -> "$n $few"; else -> "$n $many"
    }

    fun daysText(days: Set<DayOfWeek>) = week.filter { it in days }.joinToString(" و") { dayName(it) }

    /** "كل 3 أيام، ولازم الجمعة". */
    fun repeatText(r: CycleRule): String = countedText(r) + if (r.stands || r.must.isEmpty()) "" else "، ولازم ${daysText(r.must)}"

    private fun countedText(r: CycleRule): String = when (r.kind) {
        CycleKind.DAYS -> if (r.every % 7 == 0) "كل " + spell(r.every / 7, "أسبوع", "أسبوعين", "أسابيع", "أسبوع")
            else "كل " + spell(r.every, "يوم", "يومين", "أيام", "يوم")
        CycleKind.MONTHS -> "كل " + spell(r.every, "شهر", "شهرين", "شهور", "شهر")
        CycleKind.WEEKDAYS -> r.weekdays.ifEmpty { setOf(date(r.start).dayOfWeek) }.let { days ->
            if (days.size == 7) "كل يوم" else "كل " + daysText(days)
        }
    }

    fun countText(n: Int): String = if (n == 0) "لسه مبدأتش" else spell(n, "مرة واحدة", "مرتين ورا بعض", "مرات ورا بعض", "مرة ورا بعض")

    /** "الخميس 24/12", with how far it is when that is short. */
    fun dayText(day: Long, today: Long): String {
        val d = date(day)
        val on = "${dayName(d.dayOfWeek)} ${d.dayOfMonth}/${d.monthValue}" + if (d.year == date(today).year) "" else "/${d.year}"
        return when (day - today) { 0L -> "النهارده"; 1L -> "بكرة، $on"; -1L -> "امبارح، $on"; else -> on }
    }

    fun clock(minutes: Int): String = "%d:%02d %s".format(java.util.Locale.US, (minutes / 60 + 11) % 12 + 1, minutes % 60, if (minutes < 720) "ص" else "م")

    /** A moment, with its real calendar date. */
    fun momentText(at: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = Instant.ofEpochMilli(at).atZone(zone)
        return dayText(t.toLocalDate().toEpochDay(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()) +
            " · " + clock(t.hour * 60 + t.minute)
    }
}
