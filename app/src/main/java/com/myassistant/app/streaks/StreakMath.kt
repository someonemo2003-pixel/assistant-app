package com.myassistant.app.streaks

import com.myassistant.app.fast.FastParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A daily goal the user wants to keep up: [goal] of [unit] of [habit] every day. [title] is the user's own name for it. */
data class Streak(val habit: String, val title: String, val goal: Double, val unit: String)

/** One logged habit entry. */
data class HabitRow(val habit: String, val amount: Double, val unit: String?, val at: Long)

/** How a streak stands: days in a row, the longest run ever, and today's progress. */
data class StreakState(val streak: Streak, val current: Int, val best: Int, val today: Double) {
    val doneToday get() = StreakMath.reached(today, streak.goal)
}

/** One past day of a streak. A day reached under an older goal stays reached. */
data class StreakDay(val day: Long, val amount: Double, val reached: Boolean)

/** The counting and wording of streaks. Pure Kotlin (no Android) so it's unit-tested in CI. */
object StreakMath {
    /** Counted from the prayer log (the "prayed" records), not from habit entries. */
    const val PRAYERS = "prayers"
    const val TIMES = "times"
    private const val DAY_STARTS_AT = 3L // like the places log: 1 AM still belongs to the day before

    private val names = mapOf(
        "walking" to setOf("walk", "walking", "مشي", "سير", "تمشيه"),
        "exercise" to setOf("exercise", "workout", "gym", "sport", "sports", "تمرين", "رياضه", "جيم"),
        "quran" to setOf("quran", "قران", "ورد", "ورد القران"),
        "reading" to setOf("reading", "read", "قرايه", "قراءه"),
        "study" to setOf("study", "studying", "مذاكره"),
        "sleep" to setOf("sleep", "sleeping", "نوم"),
        "water" to setOf("water", "drinking water", "مياه", "مايه", "ميه", "شرب مياه", "شرب الميه"),
        PRAYERS to setOf("prayers", "prayer", "praying", "salah", "صلاه", "صلوات"),
    )

    /** One key per habit, whatever it's called: "walk", "المشي" and "السير" are all "walking". */
    fun key(name: String): String {
        val n = FastParser.normalize(name).trim()
        val bare = n.removePrefix("ال")
        return names.entries.firstOrNull { n in it.value || bare in it.value }?.key ?: n
    }

    fun unit(u: String?): String? = when (val n = FastParser.normalize(u.orEmpty()).trim()) {
        "" -> null
        "minute", "minutes", "min", "mins", "دقيقه", "دقايق", "دقائق" -> "minutes"
        "hour", "hours", "h", "ساعه", "ساعات" -> "hours"
        "page", "pages", "صفحه", "صفحات" -> "pages"
        "cup", "cups", "كوبايه", "كوبايات" -> "cups"
        "time", "times", "مره", "مرات" -> TIMES
        else -> n
    }

    /** The day [at] belongs to, as an epoch day. */
    fun day(at: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime().minusHours(DAY_STARTS_AT).toLocalDate().toEpochDay()

    /** A time on the day before [now]'s (its noon, so clock changes can't move it to another day). */
    fun yesterday(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        LocalDate.ofEpochDay(day(now, zone) - 1).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    /** What an entry adds towards a goal in [goalUnit]; 0 when the units can't be compared (pages vs minutes). */
    fun counts(amount: Double, unit: String?, goalUnit: String): Double {
        val from = unit(unit) ?: return amount
        return when {
            from == goalUnit -> amount
            goalUnit == TIMES -> if (amount < 0) -1.0 else 1.0
            from == "hours" && goalUnit == "minutes" -> amount * 60
            from == "minutes" && goalUnit == "hours" -> amount / 60
            else -> 0.0
        }
    }

    fun progress(s: Streak, rows: List<HabitRow>, day: Long, zone: ZoneId = ZoneId.systemDefault()): Double =
        rows.filter { key(it.habit) == s.habit && day(it.at, zone) == day }
            .sumOf { counts(it.amount, it.unit, s.unit) }.coerceAtLeast(0.0)

    fun reached(progress: Double, goal: Double) = progress >= goal - 0.001

    /** Days in a row up to today. Today only adds to it: until it's over, a goal not reached yet breaks nothing. */
    fun current(done: Set<Long>, today: Long): Int {
        var d = if (today in done) today else today - 1
        var n = 0
        while (d in done) { n++; d-- }
        return n
    }

    fun best(done: Set<Long>): Int =
        done.filter { it - 1 !in done }.maxOfOrNull { start -> generateSequence(start) { it + 1 }.takeWhile { it in done }.count() } ?: 0

    // ---------- wording ----------

    fun daysText(n: Int) = when (n) {
        0 -> "لسه مبدأش"
        1 -> "يوم واحد"
        2 -> "يومين ورا بعض"
        in 3..10 -> "$n أيام ورا بعض"
        else -> "$n يوم ورا بعض"
    }

    fun number(v: Double): String = if (v == Math.rint(v)) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)

    fun unitText(unit: String, n: Double): String {
        val few = n in 3.0..10.0 && n == Math.rint(n)
        return when (unit) {
            "minutes" -> if (few) "دقايق" else "دقيقة"
            "hours" -> if (few) "ساعات" else "ساعة"
            "pages" -> if (few) "صفحات" else "صفحة"
            "cups" -> if (few) "كوبايات" else "كوباية"
            TIMES -> if (few) "مرات" else "مرة"
            PRAYERS -> if (few) "صلوات" else "صلاة"
            else -> unit
        }
    }

    fun amountText(n: Double, unit: String) = "${number(n)} ${unitText(unit, n)}"

    /** "المشي: 5 أيام ورا بعض · النهارده 30 من 60 دقيقة · أحسن رقم 12". */
    fun line(s: StreakState): String = buildString {
        append(s.streak.title).append(": ").append(daysText(s.current)).append(" · النهارده ")
        if (s.doneToday) append("تم ✓") else append(number(s.today)).append(" من ").append(amountText(s.streak.goal, s.streak.unit))
        if (s.best > s.current) append(" · أحسن رقم ").append(s.best)
    }
}
