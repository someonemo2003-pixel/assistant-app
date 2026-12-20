package com.myassistant.app.ui.universe

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Original single-stroke drawings on Nova's 24-unit grid. Build only icons that are shown. */
enum class SpaceMark(val description: String, private val line: String) {
    Comet("تحديث", "M3 15L12 6M4 20L9 15M10 20L14 16M19 4a5 5 0 1 1-7 7 5 5 0 0 1 7-7M15 6l-1 1"),
    Satellite("إشعار", "M9 10l5-5 5 5-5 5zM8 9L3 4l-2 3 5 5M16 16l4 5 3-3-5-5M12 12l-2 2M5 14a5 5 0 0 0 5 5M2 15a8 8 0 0 0 7 7"),
    Planet("تذكير", "M5 12a7 7 0 1 1 14 0 7 7 0 1 1-14 0M6 11Q-3 19 8 16Q25 10 21 7Q20 6 18 7"),
    Shield("حماية", "M12 2Q7 5 4 5v6q0 6 8 11 8-5 8-11V5Q17 5 12 2ZM12 7q0 4 4 4-4 0-4 4 0-4-4-4 4 0 4-4Z"),
    Call("مكالمة", "M4 3l4 1 1 5-2 2q2 4 6 6l2-2 5 1 1 4q-1 3-7 1Q3 17 2 6Z M13 7q4 0 4 4M13 3q8 0 8 8"),
    Chart("تقرير", "M4 19v-4M10 19v-7M16 19v-4M3 11l7-6 6 5 5-6M18 4h3v3"),
    Burst("عطل", "M12 2l2 6 6-3-3 6 5 3-7 1-1 7-4-6-7 3 4-7-5-4 7 1ZM12 11v1"),
    Console("أمر", "M3 6q9-5 18 0v12q-9 4-18 0zM7 9l3 3-3 3M13 15h4"),
    Flash("اختصار سريع", "M14 2L5 13h6l-1 9 9-12h-6zM3 6l3-3M18 21l3-3"),
    Audio("سماعات", "M3 15V12a9 9 0 0 1 18 0v3M3 13h4v7H5q-2 0-2-3zM21 13h-4v7h2q2 0 2-3zM10 9h4"),
    Bank("بنك", "M2 9l10-6 10 6zM6 12v5M12 12v5M18 12v5M3 20h18M12 6v.2"),
    Film("فيديو", "M3 10h18v10H3zM3 10L2 6l18-4 1 4zM7 5l3 3M13 4l3 3M10 13l5 2-5 2z"),
    Lock("قفل", "M7 10V7a5 5 0 0 1 10 0v3M4 10h16v9q-8 5-16 0zM12 13v4M10 15h4"),
    Speaker("صوت", "M3 9h4l5-5v16l-5-5H3zM16 9q3 3 0 6M19 5q6 7 0 14"),
    Check("تم", "M20 12a8 8 0 1 1-5-7.4M8 11l4 4 9-10"),
    Cross("فشل", "M20 12a8 8 0 1 1-5-7.4M9 9l6 6M15 9l-6 6"),
    Download("تنزيل", "M12 3v12M7 10l5 5 5-5M6 14Q-4 20 12 20Q28 20 18 14"),
    Pulse("الصحة", "M3 10C1 4 9 2 12 7 15 2 23 4 21 10M5 15l7 6 7-6M2 12h6l2-3 3 6 2-3h7"),
    Alert("تنبيه", "M3 18L11 4q1-2 2 0l8 14q1 2-1 2H4q-2 0-1-2ZM12 9v4M12 16v.3"),
    Play("تشغيل", "M4 12a8 8 0 1 1 16 0 8 8 0 0 1-16 0M10 8l6 4-6 4z"),
    Pause("إيقاف مؤقت", "M4 12a8 8 0 1 1 16 0 8 8 0 0 1-16 0M10 9v6M14 9v6"),
    Stop("إيقاف", "M4 12a8 8 0 1 1 16 0 8 8 0 0 1-16 0M9 9h6v6H9z"),
    Previous("السابق", "M5 5v14M19 5L8 12l11 7z"),
    Next("التالي", "M19 5v14M5 5l11 7-11 7z"),
    Learn("تعليم", "M2 9l10-5 10 5-10 5zM6 12v5q6 5 12 0v-5M22 9v7"),
    Sun("صباح", "M7 12a5 5 0 1 1 10 0 5 5 0 1 1-10 0M12 2v2M12 20v2M2 12h2M20 12h2M5 5l1 1M18 18l1 1M5 19l1-1M18 6l1-1");

    val vector by lazy {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(addPathNodes(line), fill = null, stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.55f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }.build()
    }
}

/** Offsets let the renderer retain rich spans on either side. No chat data is rewritten. */
object UniverseGlyphs {
    data class Match(val icon: SpaceMark, val start: Int, val end: Int)
    private val symbols = mapOf(
        "⬆" to SpaceMark.Comet, "🔔" to SpaceMark.Satellite, "🛡" to SpaceMark.Shield,
        "📞" to SpaceMark.Call, "📊" to SpaceMark.Chart, "💥" to SpaceMark.Burst,
        "⚙" to SpaceMark.Console, "⚡" to SpaceMark.Flash, "🎧" to SpaceMark.Audio,
        "🏦" to SpaceMark.Bank, "🎬" to SpaceMark.Film, "🔒" to SpaceMark.Lock,
        "🔊" to SpaceMark.Speaker, "✅" to SpaceMark.Check, "✓" to SpaceMark.Check,
        "✗" to SpaceMark.Cross, "⬇" to SpaceMark.Download, "💚" to SpaceMark.Pulse,
        "⚠" to SpaceMark.Alert, "▶" to SpaceMark.Play, "⏸" to SpaceMark.Pause,
        "⏹" to SpaceMark.Stop, "⏮" to SpaceMark.Previous, "⏭" to SpaceMark.Next,
        "🎓" to SpaceMark.Learn, "☀" to SpaceMark.Sun,
    ).mapKeys { it.key.codePointAt(0) }

    fun match(label: String): Match? {
        if (label.isEmpty()) return null
        val start = when {
            label.codePointAt(0) in symbols -> 0
            label.endsWith(" ✓") || label.endsWith(" ✗") || label.endsWith(" ✅") -> label.lastIndex
            label.startsWith("شغال ✓ ") || label.startsWith("تقبل الله ✓ ") -> label.indexOf('✓')
            label.startsWith("نوفا لسه شغال") -> label.indexOf('⏹').takeIf { it >= 0 } ?: return null
            else -> return null
        }
        val cp = label.codePointAt(start)
        val icon = symbols[cp] ?: return null
        var end = start + Character.charCount(cp)
        if (label.getOrNull(end) == '\uFE0F') end++
        if (end < label.length && !label[end].isWhitespace()) return null
        val reminder = icon == SpaceMark.Satellite && label.startsWith(" تذكير", end)
        return Match(if (reminder) SpaceMark.Planet else icon, start, end)
    }
}
