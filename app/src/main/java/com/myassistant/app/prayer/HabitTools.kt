package com.myassistant.app.prayer

import com.myassistant.app.places.PlaceTracker
import com.myassistant.app.streaks.StreakMath
import com.myassistant.app.streaks.Streaks
import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private fun periodRange(period: String): Pair<Long, Long> {
    val now = System.currentTimeMillis()
    val start = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    when (period.trim().lowercase()) {
        "yesterday", "امبارح" -> { start.add(Calendar.DAY_OF_MONTH, -1); return start.timeInMillis to start.timeInMillis + 86_400_000L }
        "week", "الأسبوع", "الاسبوع" -> start.add(Calendar.DAY_OF_MONTH, -6)
        "month", "الشهر" -> start.add(Calendar.DAY_OF_MONTH, -29)
    }
    return start.timeInMillis to now
}

class PrayedTool : Tool {
    override val name = "prayed"
    override val title = "صليت"
    override val description =
        "The user says they prayed (\"صليت العصر\"). Records it as on time if its time hasn't ended, else late. " +
            "If they don't name the prayer, use the current/last one."
    override val parameters = Schema.obj("prayer" to Schema.string("fajr | dhuhr | asr | maghrib | isha (Arabic names OK)"))
    override val learnable = true

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val p = Prayer.of(args.str("prayer")) ?: Prayers.current(ctx.app)?.first
            ?: return@withContext "Which prayer?"
        "${p.ar}: " + Prayers.confirm(ctx.app, p)
    }
}

class PrayerReportTool : Tool {
    override val name = "prayer_report"
    override val title = "الصلاة"
    override val description =
        "Today's prayer times and which prayers the user prayed (on time / in the mosque / late / unsure / not yet), " +
            "for today and yesterday also when they reached the mosque and how long they stayed (approximate), " +
            "or a summary for the week or month."
    override val parameters = Schema.obj("period" to Schema.string("today | yesterday | week | month"))

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val period = args.str("period").ifBlank { "today" }
        if (period == "today") return@withContext Prayers.contextLine(ctx.app) + mosqueLines(ctx.app, System.currentTimeMillis())
        val (from, to) = periodRange(period)
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val rows = HabitStore.get(ctx.app).prayers(df.format(Date(from)), df.format(Date(to)))
        val days = ((to - from) / 86_400_000L + 1).toInt()
        val total = days * 5
        val by = rows.groupingBy { it.third }.eachCount()
        val missedFajr = days - rows.count { it.second == Prayer.FAJR }
        buildString {
            append("$period: ${rows.size}/$total prayers recorded. ")
            append(by.entries.joinToString(", ") { "${PrayerStatus.ar(it.key)}: ${it.value}" })
            append(". Not recorded: ${total - rows.size} (Fajr not recorded: $missedFajr).")
            if (days <= 2) append(mosqueLines(ctx.app, from))
        }
    }

    /** "\nالعصر في الجامع: وصل بعد الأذان بـ3 دقيقة، وقعد 20 دقيقة": from location readings, so roughly. No mosque name: the answer goes to the AI provider. */
    private fun mosqueLines(app: android.content.Context, day: Long): String =
        MosqueStore.get(app).visits(Prayers.dayKey(day)).joinToString("") { v ->
            val late = ((v.arrive - v.adhan) / 60_000L).toInt()
            val whenCame = when { late < 0 -> "قبل الأذان بـ${-late} دقيقة"; late == 0 -> "مع الأذان"; else -> "بعد الأذان بـ$late دقيقة" }
            "\n${v.prayer.ar} في الجامع: وصل $whenCame، وقعد ${if (v.left) "" else "على الأقل "}${(v.last - v.arrive) / 60_000L} دقيقة (تقريبًا)"
        }
}

class LogHabitTool : Tool {
    override val name = "log_habit"
    override val title = "عادة"
    override val description =
        "Record a habit the user did: e.g. quran (pages), study (minutes), sleep (hours), water (cups), exercise or walking (minutes), " +
            "or any other habit. Keep habit names short and consistent in English (quran, study, sleep, water, exercise, walking…). " +
            "It also moves the habit's daily goal, if there is one: tell the user where it stands from the result. " +
            "Something the user follows as a ستريك is recorded with streak_mark instead."
    override val parameters = Schema.obj(
        "habit" to Schema.string("quran | study | sleep | water | exercise | walking | … "),
        "amount" to Schema.number("How much. Leave out if the user only said they did it: a daily goal then counts as reached. Negative corrects a wrong entry"),
        "unit" to Schema.string("pages | minutes | hours | cups | …"),
        "note" to Schema.string("Optional, e.g. the subject studied"),
        "day" to Schema.string("today (default) | yesterday, for something they forgot to record"),
        required = listOf("habit"),
    )
    override val learnable = true

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val asked = args.str("habit").ifBlank { return@withContext "Missing habit" }
        val streak = Streaks.find(ctx.app, asked)
        val h = streak?.habit ?: StreakMath.key(asked)
        if (h == StreakMath.PRAYERS) return@withContext "Error: prayers are recorded with the prayed tool, one by one"
        val given = args.optDouble("amount").takeIf { it.isFinite() }
        val amount = given ?: streak?.goal ?: 1.0
        val unit = args.str("unit").ifBlank { null }.takeIf { given != null } ?: streak?.unit
        val yesterday = args.str("day").lowercase() in setOf("yesterday", "امبارح")
        val now = System.currentTimeMillis()
        val at = if (yesterday) StreakMath.yesterday(now) else now
        HabitStore.get(ctx.app).log(h, amount, unit, args.str("note").ifBlank { null }, at)
        val (from, to) = if (yesterday) PlaceTracker.dayStart(daysAgo = 1) to PlaceTracker.dayStart() else periodRange("today")
        val t = HabitStore.get(ctx.app).totals(from, to, h).firstOrNull()
        "Logged. ${if (yesterday) "Yesterday" else "Today"} $h: ${t?.second?.let { "%.1f".format(Locale.US, it) }} ${t?.third ?: ""}" +
            Streaks.onLogged(ctx.app, h, amount, at)?.let { "\n$STREAK_MARK${StreakMath.line(it)}" }.orEmpty()
    }
}

/** Starts the line of a log_habit result that says where the streak is (Arabic, ready to show). */
const val STREAK_MARK = "Streak: "

class HabitReportTool : Tool {
    override val name = "habit_report"
    override val title = "العادات"
    override val description =
        "Totals of the user's habits (quran, study, sleep, water, exercise…) for today, yesterday, the week or the month. Use it to answer 'how much did I study this week' etc."
    override val parameters = Schema.obj(
        "period" to Schema.string("today | yesterday | week | month"),
        "habit" to Schema.string("Optional: one habit"),
    )

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val (from, to) = periodRange(args.str("period").ifBlank { "today" })
        val habit = args.str("habit").ifBlank { null }?.let(StreakMath::key)
        val rows = HabitStore.get(ctx.app).totals(from, to).filter { habit == null || StreakMath.key(it.first) == habit }
        buildString {
            if (rows.isEmpty()) append("No habits logged. ")
            rows.forEach { append("${it.first}: ${"%.1f".format(Locale.US, it.second)} ${it.third ?: ""}\n") }
        }
    }
}

class PrayerLockPlacesTool : Tool {
    override val name = "prayer_lock_places"
    override val title = "أماكن قفل الصلاة"
    override val description =
        "Choose where the prayer lock works. 'set' with saved place names (e.g. البيت) = lock only there; elsewhere " +
            "(travel, outside) only an adhan notification. 'clear' = lock everywhere again. 'show' = current setting. " +
            "Names must be saved places (save one first if missing)."
    override val parameters = Schema.obj(
        "action" to Schema.string("set | clear | show"),
        "places" to Schema.string("Comma-separated saved place names, for set"),
    )
    override val learnable = true

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val saved = com.myassistant.app.reminders.ReminderStore.get(ctx.app).places().map { it.name }
        when (args.str("action").lowercase()) {
            "clear" -> { Prayers.setLockPlaces(ctx.app, emptySet()); "Prayer lock works everywhere again." }
            "set" -> {
                val asked = args.str("places").split(',', '،').map { it.trim() }.filter { it.isNotEmpty() }
                if (asked.isEmpty()) return@withContext "Which places? Saved places: ${saved.joinToString("، ").ifEmpty { "none" }}"
                val found = asked.mapNotNull { a -> saved.firstOrNull { it.equals(a, true) } ?: saved.firstOrNull { it.contains(a, true) || a.contains(it, true) } }
                val missing = asked.filter { a -> found.none { it.equals(a, true) || it.contains(a, true) || a.contains(it, true) } }
                if (found.isEmpty()) return@withContext "None of these are saved places. Saved: ${saved.joinToString("، ").ifEmpty { "none" }}. Save the place first (when the user is there)."
                Prayers.setLockPlaces(ctx.app, found.toSet())
                "Prayer lock now only at: ${found.joinToString("، ")}. Elsewhere: adhan notification only." +
                    if (missing.isNotEmpty()) " Not saved (ignored): ${missing.joinToString("، ")}." else ""
            }
            else -> Prayers.lockPlaces(ctx.app).let {
                if (it.isEmpty()) "Prayer lock: everywhere." else "Prayer lock only at: ${it.joinToString("، ")}."
            } + " Saved places: ${saved.joinToString("، ").ifEmpty { "none" }}"
        }
    }
}
