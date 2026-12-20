package com.myassistant.app.ui.lunar

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What Nova is doing, as its orb shows it. */
enum class OrbState { Idle, Listening, Thinking, Speaking }

/**
 * Nova's own mark: a small lit moon with a tilted ring and a tiny companion moon.
 *
 * - Idle: it floats gently while its light drifts slowly through the phases.
 * - Listening: its light swells and softens with [level] (the microphone level, 0..1).
 * - Thinking: the ring brightens and the companion orbits steadily.
 * - Speaking: each change of [beat] (one per spoken word) sends a soft pulse of light through it.
 *
 * Glow and ring draw outside [size], so leave a little room around it. With [animated] false it is a still
 * moon, for places that repeat (beside every answer). It also holds still when the phone's animations are off.
 */
@Composable
fun NovaOrb(
    modifier: Modifier = Modifier,
    state: OrbState = OrbState.Idle,
    size: Dp = 34.dp,
    level: () -> Float = { 0f },
    beat: Int = 0,
    ring: Boolean = true,
    animated: Boolean = true,
    dim: Boolean = false,
) {
    val context = LocalContext.current
    val motion = animated && remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }

    // Everything that moves lives in plain float states read only while drawing, so a frame redraws the orb and
    // recomposes nothing.
    var clock by remember { mutableFloatStateOf(0f) }        // seconds since shown
    var angle by remember { mutableFloatStateOf(PI.toFloat() * 0.15f) } // companion's place on the ring

    val ringSpeed by animateFloatAsState(
        when (state) { OrbState.Thinking -> 1.05f; OrbState.Listening -> 0.35f; else -> 0.16f },
        tween(900, easing = FastOutSlowInEasing), label = "ringSpeed",
    )
    val ringAlpha by animateFloatAsState(if (state == OrbState.Thinking) 1f else 0.55f, tween(600), label = "ringAlpha")
    val floatAmp by animateFloatAsState(if (state == OrbState.Idle) 1f else 0.25f, tween(800), label = "float")
    val listen by animateFloatAsState(if (state == OrbState.Listening) 1f else 0f, tween(500), label = "listen")
    val currentLevel by rememberUpdatedState(level)
    val voice = remember { Animatable(0f) }
    val pulse = remember { Animatable(0f) }

    if (motion) {
        LaunchedEffect(Unit) {
            var last = 0L
            while (true) {
                withInfiniteAnimationFrameNanos { now ->
                    if (last != 0L) {
                        val dt = ((now - last) / 1e9f).coerceAtMost(0.05f)
                        clock += dt
                        angle += dt * ringSpeed
                    }
                    last = now
                }
            }
        }
        // The mic level arrives in steps; a soft spring turns it into a glow that rises and settles.
        LaunchedEffect(state) {
            if (state != OrbState.Listening) { voice.animateTo(0f, tween(400)); return@LaunchedEffect }
            while (true) {
                withInfiniteAnimationFrameNanos { }
                val target = currentLevel().coerceIn(0f, 1f)
                voice.snapTo(voice.value + (target - voice.value) * 0.12f)
            }
        }
        LaunchedEffect(beat, state) {
            if (state == OrbState.Speaking && beat != 0) {
                pulse.snapTo(maxOf(pulse.value, 0.75f))
                pulse.animateTo(0f, tween(420, easing = FastOutSlowInEasing))
            } else if (state != OrbState.Speaking) pulse.animateTo(0f, tween(300))
        }
    }

    Box(
        modifier
            .size(size)
            .graphicsLayer {
                if (motion) {
                    translationY = sin(clock * 2f * PI.toFloat() / 6f) * this.size.height * 0.05f * floatAmp
                    val s = 1f + pulse.value * 0.045f + voice.value * 0.03f
                    scaleX = s; scaleY = s
                }
            }
            .drawWithCache {
                val r = this.size.minDimension / 2f
                val c = Offset(this.size.width / 2f, this.size.height / 2f)
                val sphere = Path().apply { addOval(Rect(c, r)) }
                val harbor = Themes.harbor
                val body = Brush.radialGradient(
                    *(if (harbor) arrayOf(0f to Color(0xFFFFF7DE), 0.28f to Color(0xFFFFDBA0), 0.62f to Color(0xFFF2B574), 1f to Color(0xFFCA7948))
                    else arrayOf(0f to Color(0xFFF5F7FA), 0.28f to Color(0xFFC9D2DD), 0.62f to Color(0xFF8999AD), 1f to Color(0xFF2E3D52))),
                    center = c + Offset(-0.32f * r, -0.40f * r), radius = r * 1.55f,
                )
                val limb = Brush.radialGradient(
                    0f to Color.Transparent, 0.72f to Color.Transparent, 1f to Lunar.colors.obsidian.copy(alpha = 0.5f),
                    center = c + Offset(-0.18f * r, -0.22f * r), radius = r * 1.22f,
                )
                val craters = listOf(
                    Triple(Offset(0.24f, 0.12f), 0.26f, 0.34f), Triple(Offset(-0.20f, 0.40f), 0.16f, 0.26f),
                    Triple(Offset(0.10f, -0.44f), 0.12f, 0.22f), Triple(Offset(-0.44f, -0.08f), 0.10f, 0.16f),
                    Triple(Offset(0.46f, 0.52f), 0.13f, 0.2f),
                )
                val crater = if (harbor) Lunar.colors.veil else Lunar.colors.dusk
                // Lunar Soul: a flat tilted ring. Harbor: a wide halo round the lantern moon.
                val rx = r * (if (harbor) 1.32f else 1.5f)
                val ringRect = if (harbor) Rect(c - Offset(rx, rx * 0.92f), Size(rx * 2, rx * 1.84f))
                else Rect(c - Offset(rx, rx * 0.3f), Size(rx * 2, rx * 0.6f))
                val satR = (r * 0.075f).coerceIn(1.5.dp.toPx(), 3.5.dp.toPx())

                onDrawBehind {
                    val t = clock
                    val glowA = (if (dim) 0.10f else 0.20f) + 0.06f * sin(t * 2f * PI.toFloat() / 5f) * (1f - listen) +
                        listen * (0.10f + voice.value * 0.28f) + pulse.value * 0.26f
                    drawCircle(
                        Brush.radialGradient(
                            0f to Lunar.colors.nova.copy(alpha = glowA.coerceIn(0f, 0.6f)), 1f to Color.Transparent,
                            center = c, radius = r * 2.3f,
                        ),
                        radius = r * 2.3f, center = c,
                    )
                    val sx = cos(angle * 2f * PI.toFloat() / 6f)
                    val sy = sin(angle * 2f * PI.toFloat() / 6f)
                    if (ring) ringHalf(ringRect, c, back = true, alpha = ringAlpha, sat = if (sy < 0) Offset(sx, sy) else null, satR = satR)

                    drawPath(sphere, body)
                    clipPath(sphere) {
                        craters.forEach { (o, s, a) -> drawCircle(crater.copy(alpha = a), r * s, c + o * r) }
                        // The night side: a soft shadow that drifts across, so the moon waxes and wanes.
                        val phase = sin(t * 2f * PI.toFloat() / 24f)
                        val lit = listen * (0.25f + voice.value * 0.5f) + pulse.value * 0.6f
                        val sc = c + Offset(-r * (1.16f + 0.26f * phase + lit), -r * 0.05f)
                        drawCircle(
                            Brush.radialGradient(
                                0f to Lunar.colors.obsidian.copy(alpha = 0.88f), 0.6f to Lunar.colors.obsidian.copy(alpha = 0.82f),
                                0.85f to Lunar.colors.obsidian.copy(alpha = 0.35f), 1f to Color.Transparent, center = sc, radius = r * 1.25f,
                            ),
                            radius = r * 1.25f, center = sc,
                        )
                        drawCircle(limb, r, c)
                        if (pulse.value > 0f || voice.value > 0f) drawCircle(
                            Color.White.copy(alpha = (pulse.value * 0.16f + voice.value * 0.10f)), r, c,
                        )
                    }
                    drawCircle(Color.White.copy(alpha = 0.10f), r - 0.5f, c, style = Stroke(1f))
                    if (ring) ringHalf(ringRect, c, back = false, alpha = ringAlpha, sat = if (sy >= 0) Offset(sx, sy) else null, satR = satR)
                }
            },
    )
}

/** One half of the tilted ring (back half behind the moon, front half over it), and the companion if it is on this half. */
private fun DrawScope.ringHalf(rect: Rect, c: Offset, back: Boolean, alpha: Float, sat: Offset?, satR: Float) {
    rotate(-20f, c) {
        drawArc(
            Lunar.colors.silver.copy(alpha = (if (back) 0.16f else 0.30f) * alpha),
            startAngle = if (back) 180f else 0f, sweepAngle = 180f, useCenter = false,
            topLeft = rect.topLeft, size = rect.size, style = Stroke(1.dp.toPx()),
        )
        if (sat != null) {
            val p = Offset(rect.center.x + sat.x * rect.width / 2f, rect.center.y + sat.y * rect.height / 2f)
            drawCircle(Lunar.colors.silver.copy(alpha = 0.22f * alpha), satR * 2f, p)
            drawCircle((if (Themes.harbor) Color(0xFFFFF1D3) else Color(0xFFEEF2F7)).copy(alpha = 0.5f + 0.5f * alpha), satR, p)
        }
    }
}
