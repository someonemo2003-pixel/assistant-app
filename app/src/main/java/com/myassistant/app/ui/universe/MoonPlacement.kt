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
 * keeps a good spot until more room opens up. A completely covered sky hides the moon.
 */
object MoonPlacement {

    class Spot(val x: Float, val y: Float, val radius: Float, val tucked: Boolean)

    fun clearance(usable: Area, occupied: List<Area>, x: Float, y: Float): Float {
        var r = min(min(x - usable.left, usable.right - x), min(y - usable.top, usable.bottom - y))
        for (i in occupied.indices) {
            r = min(r, occupied[i].distanceTo(x, y))
            if (r <= 0f) return 0f
        }
        return max(0f, r)
    }

    /** Keep the current centre if its available radius is nearly as good. */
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
        if (usable.isEmpty()) return Spot(usable.left, usable.top, 0f, tucked = true)
        val px = usable.left + usable.width * preferX
        val py = usable.top + usable.height * preferY
        val diag = hypot(usable.width, usable.height)

        fun room(x: Float, y: Float) = min(want, clearance(usable, occupied, x, y) - margin)
        var bestX = px
        var bestY = py
        var bestR = 0f
        var bestScore = Float.NEGATIVE_INFINITY
        fun consider(x: Float, y: Float) {
            val r = room(x, y)
            if (r <= 0f) return
            // Prefer the anchor only among similarly sized gaps.
            val score = r * (1f - 0.05f * hypot(x - px, y - py) / diag)
            if (score > bestScore) {
                bestScore = score; bestX = x; bestY = y; bestR = r
            }
        }

        consider(px, py)
        val step = max(4f, min(usable.width, usable.height) / 32f)
        var y = usable.top + step / 2
        while (y < usable.bottom) {
            var x = usable.left + step / 2
            while (x < usable.right) {
                consider(x, y)
                x += step
            }
            y += step
        }
        // Refine around the best cell so narrow gaps don't lose a grid step of usable diameter.
        var delta = step / 2
        repeat(4) {
            val cx = bestX; val cy = bestY
            for (i in -1..1) for (j in -1..1) consider(cx + i * delta, cy + j * delta)
            delta *= 0.5f
        }
        if (current != null && !current.tucked) {
            val r = room(current.x, current.y)
            if (r >= least && r >= bestR * (1f - HYSTERESIS)) return Spot(current.x, current.y, r, false)
        }
        // Keep a hidden moon in place so a momentary obstruction cannot send it to a corner.
        if (bestR < least && current != null) return Spot(current.x, current.y, 0f, tucked = true)
        return Spot(bestX, bestY, bestR, tucked = bestR < least)
    }
}
