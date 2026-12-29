package com.myassistant.app.ui.lunar

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Nova's own icon set: thin 1.6 dp lines with round ends on a 24 grid, slightly open shapes,
 * and a crescent in the few brand icons. Direction icons mirror in right-to-left.
 */
object NovaIcons {
    private val ink = SolidColor(Color.Black)

    private fun icon(name: String, mirror: Boolean = false, vararg lines: String, dots: String? = null, fill: String? = null): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirror)
        fill?.let { b.addPath(addPathNodes(it), fill = ink) }
        lines.forEach {
            b.addPath(addPathNodes(it), fill = null, stroke = ink, strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
        dots?.let {
            b.addPath(addPathNodes(it), fill = null, stroke = ink, strokeLineWidth = 2.6f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
        return b.build()
    }

    val Bell = icon("bell", false, "M5 16l1.5-3V9a5.5 5.5 0 0 1 11 0v4l1.5 3v1H5zM10 20q2 2 4 0")
    val Compass = icon("compass", false, "M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 1 0 0-19", "M16.5 7.5L13.6 13.6 7.5 16.5 10.4 10.4Z")
    val Streaks = icon(
        "streaks", false,
        "M10 13a4.6 4.6 0 0 0 6.5 0l3.2-3.2a4.6 4.6 0 0 0-6.5-6.5l-2 2",
        "M14 11a4.6 4.6 0 0 0-6.5 0l-3.2 3.2a4.6 4.6 0 0 0 6.5 6.5l2-2",
    )
    val Journal = icon("journal", false, "M5 3.5H17a2 2 0 0 1 2 2v15H7a2 2 0 0 1-2-2zM5 18.5a2 2 0 0 1 2-2h12M9 3.5v8l2.5-2 2.5 2v-8")
    val Dawn = icon("dawn", false, "M2 15h20M6 15a6 6 0 0 1 12 0M6 18h12M10 21h4M12 3v2M4 6l1.5 1.5M20 6l-1.5 1.5")
    val Back = icon("back", true, "M19 12H5.5", "M11 6l-6 6 6 6")
    val Close = icon("close", false, "M6.5 6.5l11 11M17.5 6.5l-11 11")
    val Minus = icon("minus", false, "M5 12h14")
    val Calendar = icon("calendar", false, "M6 5h12q3 0 3 3v10q0 3-3 3H6q-3 0-3-3V8q0-3 3-3M8 3v4m8-4v4M3 10h18M7 15h3m3 0h3")
    val Add = icon("add", false, "M12 5v14M5 12h14")
    val Check = icon("check", false, "M5 12.5l4.5 4.5L19 7.5")
    val CheckCircle = icon("check_circle", false, "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z", "M8 12.3l2.8 2.8L16 9.6")
    val Search = icon("search", false, "M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0-13z", "M15.5 15.5L20 20")
    val Refresh = icon("refresh", false, "M19 12a7 7 0 1 1-2.05-4.95", "M19 4.5V8h-3.5")
    val ChevronDown = icon("chevron_down", false, "M6.5 9.5L12 15l5.5-5.5")
    val ChevronUp = icon("chevron_up", false, "M6.5 14.5L12 9l5.5 5.5")
    val Share = icon(
        "share", false,
        "M17 3.2a2.3 2.3 0 1 0 0 4.6a2.3 2.3 0 1 0 0-4.6z",
        "M6.5 9.7a2.3 2.3 0 1 0 0 4.6a2.3 2.3 0 1 0 0-4.6z",
        "M17 16.2a2.3 2.3 0 1 0 0 4.6a2.3 2.3 0 1 0 0-4.6z",
        "M8.6 10.8l6.3-3.9M8.6 13.2l6.3 3.9",
    )
    val Edit = icon("edit", false, "M4.5 19.5l1-4L15.8 5.2a2 2 0 0 1 2.8 0l0.2 0.2a2 2 0 0 1 0 2.8L8.5 18.5z", "M14 7l3 3")
    val Delete = icon("delete", false, "M5 7h14", "M9.5 7V5h5v2", "M7 7l0.8 12h8.4L17 7", "M10.5 10.5v5M13.5 10.5v5")
    val Reply = icon("reply", true, "M10 6L4.5 11.5 10 17", "M5 11.5h8.5a6 6 0 0 1 6 6v1")
    val Warning = icon("warning", false, "M12 4L21 19.5H3z", "M12 10v4", dots = "M12 16.9h0.01")
    val Shield = icon("shield", false, "M12 3.5l7 2.8v5.2c0 4.3-3 7.6-7 9-4-1.4-7-4.7-7-9V6.3z")
    val ShieldCheck = icon("shield_check", false, "M12 3.5l7 2.8v5.2c0 4.3-3 7.6-7 9-4-1.4-7-4.7-7-9V6.3z", "M9 12l2.2 2.2L15.2 10")
    val Globe = icon(
        "globe", false,
        "M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17z",
        "M3.5 12h17",
        "M12 3.5c2.4 2.4 3.4 5.3 3.4 8.5s-1 6.1-3.4 8.5c-2.4-2.4-3.4-5.3-3.4-8.5s1-6.1 3.4-8.5z",
    )
    val Copy = icon(
        "copy", false,
        "M10.5 8.5h7a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2z",
        "M15.5 5.5V5a1.5 1.5 0 0 0-1.5-1.5H6A1.5 1.5 0 0 0 4.5 5v9A1.5 1.5 0 0 0 6 15.5h0.5",
    )
    /** A dial of light, not a gear. */
    val Settings = icon(
        "settings", false,
        "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z",
        "M12 3.5v2M12 18.5v2M3.5 12h2M18.5 12h2M6 6l1.4 1.4M16.6 16.6L18 18M6 18l1.4-1.4M16.6 7.4L18 6",
    )
    val Document = icon(
        "document", false,
        "M7 3.5h7l4.5 4.5v11a1.5 1.5 0 0 1-1.5 1.5H7a1.5 1.5 0 0 1-1.5-1.5v-14A1.5 1.5 0 0 1 7 3.5z",
        "M13.5 3.5v5h5", "M8.5 13h7M8.5 16.5h5",
    )
    val Pdf = icon(
        "pdf", false,
        "M7 3.5h7l4.5 4.5v11a1.5 1.5 0 0 1-1.5 1.5H7a1.5 1.5 0 0 1-1.5-1.5v-14A1.5 1.5 0 0 1 7 3.5z",
        "M13.5 3.5v5h5", "M8.5 17.5v-4h1.6a1.2 1.2 0 0 1 0 2.4H8.5M13 13.5v4M13 13.5h2.5M13 15.5h2",
    )
    val More = icon("more", false, dots = "M12 6h0.01M12 12h0.01M12 18h0.01")
    val Mic = icon("mic", false, "M12 3.5a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0v-5a3 3 0 0 1 3-3z", "M6 11a6 6 0 0 0 12 0", "M12 17v3.5")
    val Image = icon(
        "image", false,
        "M5.5 4.5h13A1.5 1.5 0 0 1 20 6v12a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18V6a1.5 1.5 0 0 1 1.5-1.5z",
        "M4.5 16.5L9 12l4 4 2.5-2.5 4 4",
        "M15.5 7.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3z",
    )
    /** Voice: a few bars of different heights. */
    val Voice = icon("voice", false, "M7.5 9v6M11 5.5v13M14.5 8v8M18 10.5v3", dots = "M4 12h0.01M20.8 12h0.01")
    /** Modules: a small world on its orbit. */
    val Orbit = icon(
        "orbit", false,
        "M12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z",
        "M4 12c0-2.2 3.6-4 8-4s8 1.8 8 4-3.6 4-8 4-8-1.8-8-4z",
        dots = "M19.2 7.2h0.01",
    )
    /** Quick actions: a four-point star. */
    val Spark = icon(
        "spark", false,
        "M11 4c0.6 4.2 2.3 5.9 6.5 6.5-4.2 0.6-5.9 2.3-6.5 6.5-0.6-4.2-2.3-5.9-6.5-6.5 4.2-0.6 5.9-2.3 6.5-6.5z",
        "M18.5 15.5v4M16.5 17.5h4",
    )
    val Attach = icon("attach", false, "M15.5 7.5l-6.4 6.4a1.8 1.8 0 0 0 2.5 2.5l6.6-6.6a3.6 3.6 0 0 0-5.1-5.1L6.4 11.4a5.4 5.4 0 0 0 7.6 7.6l5-5")
    /** Send rises like the moon: an arrow up, the same in both directions. */
    val Send = icon("send", false, "M12 19V5.5", "M6 11l6-6 6 6")
    val OpenOut = icon(
        "open_out", true,
        "M13.5 4.5h6v6", "M19.5 4.5L11 13",
        "M17.5 14v4a1.5 1.5 0 0 1-1.5 1.5H6A1.5 1.5 0 0 1 4.5 18V8A1.5 1.5 0 0 1 6 6.5h4",
    )
    val Lock = icon(
        "lock", false,
        "M7 10.5h10a1.5 1.5 0 0 1 1.5 1.5v6.5A1.5 1.5 0 0 1 17 20H7a1.5 1.5 0 0 1-1.5-1.5V12A1.5 1.5 0 0 1 7 10.5z",
        "M8.5 10.5V8a3.5 3.5 0 0 1 7 0v2.5", "M12 14.5v2",
    )
    /** Nova itself: a crescent. */
    val Moon = icon("moon", false, "M15.5 4.2A8.5 8.5 0 1 0 19.8 15a7 7 0 0 1-4.3-10.8z", fill = "M15.5 4.2A8.5 8.5 0 1 0 19.8 15a7 7 0 0 1-4.3-10.8z")
    val Stop = icon("stop", false, fill = "M9 8h6a1 1 0 0 1 1 1v6a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1z")

    val Folder = icon("folder", false, "M2.5 7V5.5A2 2 0 0 1 4.5 3.5H10l2.5 3h7a2 2 0 0 1 2 2V18a2 2 0 0 1-2 2h-15a2 2 0 0 1-2-2zM3 9.5h14")
    val Book = icon("book", false, "M12 6Q8 3 2.5 4.5V19q5-1.5 9.5 1 4.5-2.5 9.5-1V4.5Q16 3 12 6V20")
    val Shelf = icon("shelf", false, "M3 4h4v16H3zM7 7h5v13H7zM14 5l4-1 4 15-4 1zM3 16h4")
    val Pinned = icon("pinned", false, "M6 3h12M8 3v7l-3 4v1h14v-1l-3-4V3M12 15v6")
    val Star = icon("star", false, "M12 2.8l2.9 6 6.6.9-4.8 4.6 1.2 6.6-5.9-3.2-5.9 3.2 1.2-6.6-4.8-4.6 6.6-.9z")
    val Bookmark = icon("bookmark", false, "M5.5 21V5q0-2 2-2h9q2 0 2 2v16L12 16.5z")
    val Tags = icon("tags", false, "M3 4h9l9 9-8 8-10-10z", dots = "M7.5 8h.1")
    val Tiles = icon("tiles", false, "M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z")
    val Contents = icon("contents", true, "M8 5h13M8 12h13M8 19h13", dots = "M3 5h.1M3 12h.1M3 19h.1")
    val Filters = icon("filters", false, "M3 6h4m4 0h10M3 17h10m4 0h4M9 4a2 2 0 1 0 0 4 2 2 0 0 0 0-4M15 15a2 2 0 1 0 0 4 2 2 0 0 0 0-4")
    val Focus = icon("focus", false, "M3 9V4h5m8 0h5v5m0 6v5h-5m-8 0H3v-5M8 10h8m-8 4h6")
    val Undo = icon("undo", true, "M8 4 3 9l5 5M3 9h11a6 6 0 0 1 0 12h-3")
    val Redo = icon("redo", true, "M16 4l5 5-5 5m5-5H10a6 6 0 0 0 0 12h3")
}
