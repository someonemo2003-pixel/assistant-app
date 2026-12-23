package com.myassistant.app.ui.universe

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.atan2

/** Used when a device rejects the sphere shader. Draw in a 200-unit disc, with sunlight from the right. */
internal class CanvasMoon {
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF24262C.toInt() }
    private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(44f, -10f, 145f, 0xFFF5F1E9.toInt(), 0xFF838896.toInt(), Shader.TileMode.CLAMP)
    }
    private val day = Path()

    fun draw(canvas: Canvas, x: Float, y: Float, radius: Float, sun: FloatArray, alpha: Float, brightness: Float) {
        val saved = canvas.save()
        canvas.translate(x, y)
        canvas.scale(radius / 100f, radius / 100f)
        canvas.rotate(Math.toDegrees(atan2(-sun[1], sun[0]).toDouble()).toFloat())
        shadow.alpha = (255 * alpha).toInt()
        canvas.drawCircle(0f, 0f, 100f, shadow)

        // The projected terminator is a half ellipse. Its signed width varies from
        // +100 (full, left limb) through 0 (quarter) to -100 (new, right limb).
        val z = sun[2].coerceIn(-1f, 1f)
        val half = abs(z) * 100f
        day.rewind()
        day.arcTo(-100f, -100f, 100f, 100f, -90f, 180f, true)
        if (half < 0.01f) day.lineTo(0f, -100f)
        else day.arcTo(-half, -100f, half, 100f, 90f, if (z > 0f) 180f else -180f, false)
        day.close()
        light.alpha = (255 * alpha * brightness).toInt().coerceIn(0, 255)
        canvas.drawPath(day, light)
        canvas.restoreToCount(saved)
    }
}
