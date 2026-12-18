package com.myassistant.app.health

import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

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

