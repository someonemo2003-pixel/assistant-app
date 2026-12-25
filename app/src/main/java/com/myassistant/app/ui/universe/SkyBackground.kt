package com.myassistant.app.ui.universe

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/** Independent of CelestialBody. The two views use the same J2000 data, in degrees. */
enum class SkyBackground(
    val id: String,
    val label: String,
    val ra: Float,
    val dec: Float,
    val field: Float,
) {
    Classic("classic", "الأصلية", 0f, 0f, 27f),
    Orion("orion", "الجبّار", 87.2f, 0.35f, 27f),
    Dipper("dipper", "الدب الأكبر", 188f, 55f, 32f);

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: Classic
    }
}

/** Right, up, forward columns. The shader uses this basis in reverse to look up diffuse light. */
internal class SkyCamera {
    val axes = FloatArray(9)
    var focal = 0f
        private set

    fun aim(view: SkyBackground, width: Float, height: Float, x: Float, y: Float) {
        // A very tall display must not turn the poles inside out. A wide preview keeps the belt visible.
        val span = max(width, height / 2.3f)
        focal = span * 0.5f / tan(view.field * RAD * 0.5f)
        val a = (view.ra + x / max(0.45f, cos(view.dec * RAD))) * RAD
        val b = (view.dec + y) * RAD
        val s = sin(a)
        val c = cos(a)
        val h = cos(b)
        val k = sin(b)
        axes[0] = s; axes[1] = -c; axes[2] = 0f
        axes[3] = -c * k; axes[4] = -s * k; axes[5] = h
        axes[6] = c * h; axes[7] = s * h; axes[8] = k
    }

    companion object {
        const val RAD = 0.01745329252f
    }
}
