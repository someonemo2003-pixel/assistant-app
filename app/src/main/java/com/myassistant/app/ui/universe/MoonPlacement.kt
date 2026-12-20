package com.myassistant.app.ui.universe

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A plain rectangle in screen pixels (kept free of Android and Compose types so the placement is testable). */
data class Area(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    fun isEmpty() = width <= 0f || height <= 0f

    /** Distance from a point to this rectangle (0 inside). */
    fun distanceTo(x: Float, y: Float): Float {
        val dx = max(max(left - x, 0f), x - right)
        val dy = max(max(top - y, 0f), y - bottom)
        return sqrt(dx * dx + dy * dy)
    }
}

/**
 * Where the moon (with its orbit) can float: the free sky left between what is on screen. It samples the usable
 * area, measures at each point how large a circle fits clear of every occupied rectangle and of the edges, and
 * scores each spot by size and by closeness to where the screen would like it ([preferX], [preferY]). Hysteresis
 * keeps the moon where it is unless a clearly better spot appears; with no free sky it tucks into a corner, small.
 */
object MoonPlacement {

    class Spot(val x: Float, val y: Float, val radius: Float, val tucked: Boolean)

    /** How much better (as a share of the best score) a new spot must be before the moon leaves the current one. */
    const val HYSTERESIS = 0.12f

    /**
     * [usable] is the screen minus safe areas; [occupied] the bounds of text, cards, composer, keyboard and bars.
     * [want] is the radius the moon and its orbit would like, [least] the smallest it may shrink to before tucking.
     * [preferX]/[preferY] are 0..1 within [usable]. [current] is where it is now, for hysteresis.
     */
    fun place(
        usable: Area,
        occupied: List<Area>,
        want: Float,
        least: Float,
        preferX: Float,
        preferY: Float,
        current: Spot? = null,
        margin: Float = 0f,
    ): Spot {
        if (usable.isEmpty()) return Spot(usable.left, usable.top, least, tucked = true)
        val px = usable.left + usable.width * preferX
        val py = usable.top + usable.height * preferY
        val diag = hypot(usable.width, usable.height)

        fun room(x: Float, y: Float): Float {
            var r = min(min(x - usable.left, usable.right - x), min(y - usable.top, usable.bottom - y))
            for (o in occupied) {
                r = min(r, o.distanceTo(x, y))
                if (r <= 0f) return 0f
            }
            return r - margin
        }

        fun score(x: Float, y: Float, r: Float): Float =
            (r / want) * 2f - (hypot(x - px, y - py) / diag) * 1.2f

        var bestX = 0f
        var bestY = 0f
        var bestR = -1f
        var bestScore = Float.NEGATIVE_INFINITY
        val step = max(6f, min(usable.width, usable.height) / 28f)
        var y = usable.top + step / 2
        while (y < usable.bottom) {
            var x = usable.left + step / 2
            while (x < usable.right) {
                val room = room(x, y)
                if (room >= least) {
                    val r = min(room, want)
                    val s = score(x, y, r)
                    if (s > bestScore) { bestScore = s; bestX = x; bestY = y; bestR = r }
                }
                x += step
            }
            y += step
        }

        // Stay put while the current spot is still clear and nothing clearly better has opened up.
        if (current != null && !current.tucked) {
            val room = room(current.x, current.y)
            if (room >= least) {
                val r = min(room, want)
                val s = score(current.x, current.y, r)
                if (bestR < 0f || s >= bestScore - HYSTERESIS * max(1f, kotlin.math.abs(bestScore))) {
                    return Spot(current.x, current.y, r, tucked = false)
                }
            }
        }
        if (bestR > 0f) return Spot(bestX, bestY, bestR, tucked = false)

        // No free sky: tuck small into the preferred top or bottom corner, half over the edge.
        val small = least * 0.8f
        val cx = if (preferX >= 0.5f) usable.right - small * 0.55f else usable.left + small * 0.55f
        val cy = if (preferY <= 0.5f) usable.top + small * 0.55f else usable.bottom - small * 0.55f
        return Spot(cx, cy, small, tucked = true)
    }
}
