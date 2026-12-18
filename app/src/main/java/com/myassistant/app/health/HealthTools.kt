package com.myassistant.app.health

import android.Manifest
import android.os.Build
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

private fun dayStart(offsetDays: Int): Long = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    add(Calendar.DAY_OF_MONTH, -offsetDays)
}.timeInMillis

/** "today" | "yesterday" | "yyyy-MM-dd" → [start, end) */
internal fun dayRange(day: String): Pair<Long, Long>? = when (day.trim().lowercase()) {
    "", "today", "النهارده" -> dayStart(0) to System.currentTimeMillis()
    "yesterday", "امبارح" -> dayStart(1) to dayStart(0)
    else -> runCatching {
        val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(day.trim())!!.time
        d to d + 86_400_000L
    }.getOrNull()
}

class PlacesTool : Tool {
    override val name = "places_visited"
    override val title = "الأماكن"
    override val description =
        "Where the user went on a day and when: saved places by name (البيت، الشغل…) and other spots where they stayed " +
            "15+ minutes. A day runs from 3 AM to 3 AM."
    override val parameters = Schema.obj("day" to Schema.string("today | yesterday | number of days ago (0-30)"))

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String = withContext(Dispatchers.IO) {
        val d = when (val v = args.str("day").lowercase()) {
            "", "today", "النهارده" -> 0
            "yesterday", "امبارح" -> 1
            else -> v.toIntOrNull()?.coerceIn(0, 30) ?: 0
        }
        com.myassistant.app.places.PlaceTracker.timeline(ctx.app, d).ifEmpty { "No places logged for that day" }
    }
}

