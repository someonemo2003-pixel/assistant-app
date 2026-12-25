package com.myassistant.app.ui.universe

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Relative screen normal in the initial device frame. No compass, location or Euler-angle wrap.
 * Past [REACH] the initial frame is pulled along, so sitting up or lying down never leaves the sky stuck at its limit.
 */
internal class TiltReference {
    private val initial = FloatArray(9)
    private var ready = false
    var horizontal = 0f
        private set
    var vertical = 0f
        private set

    fun sample(matrix: FloatArray) {
        if (!ready) {
            matrix.copyInto(initial)
            ready = true
        }
        follow(matrix)
        val x = initial[0] * matrix[2] + initial[3] * matrix[5] + initial[6] * matrix[8]
        val y = initial[1] * matrix[2] + initial[4] * matrix[5] + initial[7] * matrix[8]
        val z = initial[2] * matrix[2] + initial[5] * matrix[5] + initial[8] * matrix[8]
        horizontal = atan2(x, z) / SkyCamera.RAD
        vertical = -atan2(y, sqrt(x * x + z * z)) / SkyCamera.RAD
    }

    /** Turns the initial frame by the shortest way until the present normal is no further than [REACH] from its own. */
    private fun follow(m: FloatArray) {
        val a = initial[2]; val b = initial[5]; val c = initial[8]
        var kx = b * m[8] - c * m[5]
        var ky = c * m[2] - a * m[8]
        var kz = a * m[5] - b * m[2]
        val s = sqrt(kx * kx + ky * ky + kz * kz)
        val angle = atan2(s, a * m[2] + b * m[5] + c * m[8])
        val excess = angle - REACH * SkyCamera.RAD
        if (excess <= 0f || s < 1e-4f) return
        kx /= s; ky /= s; kz /= s
        val sn = sin(excess); val cs = cos(excess)
        for (i in 0 until 3) {
            val x = initial[i]; val y = initial[3 + i]; val z = initial[6 + i]
            val d = (kx * x + ky * y + kz * z) * (1f - cs)
            initial[i] = x * cs + (ky * z - kz * y) * sn + kx * d
            initial[3 + i] = y * cs + (kz * x - kx * z) * sn + ky * d
            initial[6 + i] = z * cs + (kx * y - ky * x) * sn + kz * d
        }
    }

    private companion object { const val REACH = 12f }
}

/** Only a change in these two values invalidates the visual sky. The glass has its own still source. */
internal object SkyTilt {
    var x by mutableFloatStateOf(0f)
        private set
    var y by mutableFloatStateOf(0f)
        private set
    private var targetX = 0f
    private var targetY = 0f

    fun set(horizontal: Float, vertical: Float) {
        if (!horizontal.isFinite() || !vertical.isFinite()) return
        if (abs(horizontal - targetX) > 0.055f) targetX = horizontal.coerceIn(-12f, 12f)
        if (abs(vertical - targetY) > 0.055f) targetY = vertical.coerceIn(-10f, 10f)
    }

    fun step(dt: Float, gain: Float) {
        val fraction = 1f - exp(-dt / 0.078f)
        x = glide(x, targetX * gain, fraction)
        y = glide(y, targetY * gain, fraction)
    }

    private fun glide(current: Float, target: Float, fraction: Float) =
        if (abs(current - target) < 0.004f) target else current + (target - current) * fraction

    fun reset() {
        targetX = 0f
        targetY = 0f
        x = 0f
        y = 0f
    }
}
