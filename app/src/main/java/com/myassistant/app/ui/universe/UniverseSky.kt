package com.myassistant.app.ui.universe

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import android.view.Surface
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.myassistant.app.ui.AppViewModel
import com.myassistant.app.ui.Screen
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The glass samples a static layer. The optional catalog redraws on tilt, independently
 * of the moon clock. Battery saver and disabled motion stop the clock entirely.
 */
@Composable
fun UniverseSky(vm: AppViewModel, haze: HazeState) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val r = remember { SkyRenderer() }
    val atlas = remember { AtlasRenderer(ctx) { UniverseScene.frame.longValue++ } }

    // The controller: what Nova is doing → the scene's targets. Collected here, so nothing recomposes for it.
    LaunchedEffect(vm) {
        launch {
            combine(
                vm.listener.state, vm.speaker.speaking, com.myassistant.app.agent.AgentStatus.now,
                snapshotFlow { vm.busy to (vm.error != null) },
            ) { l, speaking, now, (busy, err) ->
                UniverseScene.setActivity(l.listening, speaking, busy, now != null && now != "بيفكّر…", err)
                l.level
            }.collect { UniverseScene.setLevel(it) }
        }
        launch { var first = true; vm.speaker.beat.collect { if (!first) UniverseScene.beat(); first = false } }
        launch { snapshotFlow { vm.screen }.collect { UniverseScene.setPage(it != Screen.Chat) } }
    }

    DisposableEffect(ctx) {
        val scale = ValueAnimator.DurationScaleChangeListener { UniverseSettings.refreshSystem(ctx) }
        val saver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = UniverseSettings.refreshSystem(context)
        }
        ValueAnimator.registerDurationScaleChangeListener(scale)
        ctx.registerReceiver(saver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), Context.RECEIVER_NOT_EXPORTED)
        onDispose {
            ValueAnimator.unregisterDurationScaleChangeListener(scale)
            ctx.unregisterReceiver(saver)
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { UniverseSettings.moonSize to UniverseSettings.pinMoon }.collect { UniverseScene.invalidatePlacement() }
    }

    // The frame loop: only while the app is visible; resumes the same scene instead of restarting it.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            UniverseSettings.refreshSystem(ctx)
            snapshotFlow { UniverseSettings.still }.collectLatest { still ->
                if (still) kotlinx.coroutines.coroutineScope {
                    launch {
                        while (true) {
                            kotlinx.coroutines.delay(60_000L)
                            UniverseScene.refreshPhase()
                        }
                    }
                    snapshotFlow { UniverseScene.layoutVersion }.collect { UniverseScene.settleStill() }
                } else {
                    // Reset the frame origin on resume. Throttling skips draws, never elapsed time.
                    var last = withFrameNanos { it }
                    while (true) {
                        val now = withFrameNanos { it }
                        val elapsed = now - last
                        val limited = UniverseSettings.reducedMotion
                        if (limited && elapsed < 33_000_000L) continue
                        UniverseScene.tick(elapsed / 1e9f)
                        last = now
                    }
                }
            }
        }
    }

    // Atlas holds its GPU maps only while it is chosen and Nova is on screen.
    LaunchedEffect(lifecycle) {
        try {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                snapshotFlow { (UniverseSettings.body == CelestialBody.Atlas) to AtlasStatus.attempt }.collectLatest { (on, _) ->
                    AtlasStatus.failed = false
                    if (!on) { atlas.stop(); return@collectLatest }
                    loadAtlasMap(ctx)
                    atlas.start()
                    UniverseScene.frame.longValue++
                    try {
                        // One more try by itself: a GPU that was busy for a moment usually answers the second time.
                        snapshotFlow { AtlasStatus.failed }.first { it }
                        delay(3_000L)
                        atlas.stop(keepPicture = true)
                        AtlasStatus.failed = false
                        atlas.start()
                        UniverseScene.frame.longValue++
                        // Twice is enough: free its thread too. The light moon and "try again" stay.
                        snapshotFlow { AtlasStatus.failed }.first { it }
                        atlas.stop()
                        awaitCancellation()
                    } finally { atlas.stop(keepPicture = true) }
                }
            }
        } finally { atlas.stop() }
    }

    val catalog = UniverseSettings.background != SkyBackground.Classic
    LaunchedEffect(catalog, lifecycle) {
        if (!catalog) {
            SkyResources.sky = null
            SkyResources.failed = false
            return@LaunchedEffect
        }
        // Kept while it is chosen, even if Android rebuilds the screen, so the sky never blinks. A failed load is retried.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (SkyResources.sky != null) return@repeatOnLifecycle
            SkyResources.failed = false
            val sky = withContext(Dispatchers.IO) {
                try {
                    CatalogSky.load(ctx.assets)
                } catch (e: Exception) {
                    android.util.Log.w("NovaUniverse", "Sky map unavailable", e)
                    null
                } catch (_: OutOfMemoryError) {
                    null
                }
            }
            SkyResources.sky = sky
            SkyResources.failed = sky == null
        }
    }
    OrbitVehicleRenderer.LoadSelection()
    GyroParallax()

    val insets = WindowInsets.safeDrawing
    Box(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics { }
            .layout { m, c ->
                val p = m.measure(c)
                // The usable area: the screen minus bars, cut-outs and the keyboard (read here, in layout, so the
                // keyboard's animation relayouts this node only).
                UniverseScene.setViewport(
                    p.width.toFloat(), p.height.toFloat(), density,
                    Area(
                        insets.getLeft(this, layoutDirection).toFloat(), insets.getTop(this).toFloat(),
                        (p.width - insets.getRight(this, layoutDirection)).toFloat(), (p.height - insets.getBottom(this)).toFloat(),
                    ),
                )
                layout(p.width, p.height) { p.place(0, 0) }
            },
    ) {
        // Only this still layer is sampled by the floating glass.
        val map = if (catalog) SkyResources.sky else null
        Box(Modifier.fillMaxSize().hazeSource(haze).drawBehind {
            // Plain until the map is read, and always plain under the glass.
            if (catalog && !SkyResources.failed) drawRect(SkyResources.base) else r.drawBackdrop(this)
        })
        if (map != null) {
            Box(Modifier.fillMaxSize().graphicsLayer { }.drawBehind { drawCatalog(map) })
        }
        Box(Modifier.fillMaxSize().graphicsLayer { }.drawBehind {
            UniverseScene.frame.longValue
            r.draw(this, atlas = atlas)
        })
    }
}

/**
 * The moon's own touch target, above the screens: a box that follows the moon and takes touches only there (never
 * when the moon is tucked away or on other pages), so scrolls and taps elsewhere reach the content underneath.
 * Drag after a short hold moves it (with a light haptic tick); a plain drag turns its surface; pinch scales it;
 * a tap sends the Voyager on a gentle loop. Decorative for TalkBack.
 */
@Composable
fun UniverseMoonTouch() {
    val haptics = LocalHapticFeedback.current
    // The layer follows the body without measuring the layout on every frame. Freeze its
    // transform for the duration of a gesture and convert local deltas back to screen pixels.
    val frozen = remember { FloatArray(3) }
    // AbsoluteAlignment: in the forced-RTL app a plain Box would start its child at the right edge.
    Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.AbsoluteAlignment.TopLeft) { Box(
        Modifier
            .clearAndSetSemantics { }
            .size(48.dp)
            .graphicsLayer {
                val s = UniverseScene
                s.frame.longValue
                if (!s.touching || s.mood == MoonMood.Page) {
                    val r = if (s.tucked || s.mood == MoonMood.Page) 0f else s.visibleRadius()
                    frozen[0] = if (r > 0f) s.moonX + s.driftX - size.width / 2 else -size.width * 2
                    frozen[1] = s.moonY + s.driftY - size.height / 2
                    frozen[2] = max(1f, 2.5f * r / size.width)
                }
                translationX = frozen[0]
                translationY = frozen[1]
                scaleX = frozen[2]
                scaleY = frozen[2]
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    down.consume()
                    val s = UniverseScene
                    s.touchStart()
                    val feel = UniverseSettings.haptics
                    if (feel) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val scale = frozen[2]
                    val slop = viewConfiguration.touchSlop
                    var mode = 0 // 0 undecided, 1 rotate surface, 2 move, 3 pinch
                    var last = down.position
                    var lastTime = down.uptimeMillis
                    var travelled = 0f
                    var lastEvent = down.uptimeMillis
                    val vt = VelocityTracker()
                    vt.addPosition(down.uptimeMillis, down.position)
                    try {
                        while (true) {
                            val ev = if (mode == 0) {
                                withTimeoutOrNull((260L - (lastEvent - down.uptimeMillis)).coerceAtLeast(1L)) { awaitPointerEvent() } ?: run {
                                    if (travelled < slop) {
                                        mode = 2
                                        if (feel) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                    null
                                }
                            } else awaitPointerEvent()
                            if (ev == null) continue
                            lastEvent = ev.changes.first().uptimeMillis
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                when (mode) {
                                    0 -> if (travelled < slop) s.tap()
                                    2 -> { val v = vt.calculateVelocity(); s.dragEnd(v.x * scale, v.y * scale) }
                                    else -> s.rotateEnd()
                                }
                                break
                            }
                            if (pressed.size >= 2) {
                                mode = 3
                                val z = ev.calculateZoom()
                                if (abs(z - 1f) > 0.001f) s.pinch(z)
                                ev.changes.forEach { it.consume() }
                                continue
                            }
                            val ch = pressed.first()
                            val delta = (ch.position - last) * scale
                            val dt = ((ch.uptimeMillis - lastTime).coerceAtLeast(1L)) / 1000f
                            last = ch.position; lastTime = ch.uptimeMillis
                            travelled += delta.getDistance()
                            vt.addPosition(ch.uptimeMillis, ch.position)
                            if (mode == 0 && travelled > slop) mode = 1
                            when (mode) {
                                1 -> s.rotateBy(delta.x, delta.y, dt)
                                2 -> s.dragBy(delta.x, delta.y)
                            }
                            ch.consume()
                        }
                    } finally {
                        s.touchEnd()
                    }
                }
            },
    ) }
}

/** Optional gyroscope parallax (off by default): the game-rotation sensor, which needs no permission. */
@Composable
private fun GyroParallax() {
    if (!UniverseSettings.gyroscope || UniverseSettings.calm) return
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val background = UniverseSettings.background
    LaunchedEffect(lifecycle, view, background) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val sensor = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            val m = FloatArray(9)
            val o = FloatArray(3)
            val reference = TiltReference()
            val screen = FloatArray(9)
            val rotation = view.display?.rotation
            var p0 = Float.NaN
            var r0 = 0f
            val l = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    SensorManager.getRotationMatrixFromVector(m, e.values)
                    if (background != SkyBackground.Classic) {
                        when (rotation) {
                            Surface.ROTATION_90 -> SensorManager.remapCoordinateSystem(m, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, screen)
                            Surface.ROTATION_180 -> SensorManager.remapCoordinateSystem(m, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, screen)
                            Surface.ROTATION_270 -> SensorManager.remapCoordinateSystem(m, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, screen)
                            else -> m.copyInto(screen)
                        }
                        reference.sample(screen)
                        SkyTilt.set(reference.horizontal, reference.vertical)
                        return
                    }
                    SensorManager.getOrientation(m, o)
                    if (p0.isNaN()) { p0 = o[1]; r0 = o[2] }
                    // Slowly follow the way the phone is held, so only small tilts register.
                    p0 += (o[1] - p0) * 0.01f; r0 += (o[2] - r0) * 0.01f
                    UniverseScene.gyro((o[2] - r0) * 3f, (o[1] - p0) * 3f)
                }
                override fun onAccuracyChanged(s: Sensor?, a: Int) {}
            }
            if (sensor != null) sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_GAME)
            try {
                awaitCancellation()
            } finally {
                sm?.unregisterListener(l)
                SkyTilt.reset()
                UniverseScene.gyro(0f, 0f)
            }
        }
    }
}

/** Atlas' small map, once per process. Small places never open its big maps or a GPU context. */
private suspend fun loadAtlasMap(ctx: Context) {
    if (UniverseShaders.atlas != null) return
    withContext(Dispatchers.IO) { UniverseShaders.loadAtlas(ctx.assets) }
    UniverseScene.frame.longValue++
}

/** The settings cards cover most of the sky. Reuse its clock and renderer next to the sliders. */
@Composable
internal fun LiveSkyPreview(
    modifier: Modifier,
    body: CelestialBody = UniverseSettings.body,
    miniature: Boolean = false,
) {
    val renderer = remember { SkyRenderer() }
    if (body == CelestialBody.Atlas) {
        val ctx = LocalContext.current
        LaunchedEffect(Unit) { loadAtlasMap(ctx) }
    }
    Box(modifier) {
        if (!miniature) {
            Box(Modifier.fillMaxSize().graphicsLayer { }.drawBehind {
                val map = SkyResources.sky
                if (UniverseSettings.background == SkyBackground.Classic || SkyResources.failed) renderer.drawBackdrop(this)
                else if (map != null) drawCatalog(map)
                else drawRect(SkyResources.base)
            })
        }
        Box(Modifier.fillMaxSize().graphicsLayer { }.drawBehind {
            UniverseScene.frame.longValue
            renderer.draw(this, preview = true, body = body, miniature = miniature)
        })
    }
}

private fun DrawScope.drawCatalog(map: CatalogSky) {
    val move = UniverseSettings.gyroscope && !UniverseSettings.calm
    val dx = if (move) SkyTilt.x else 0f
    val dy = if (move) SkyTilt.y else 0f
    drawIntoCanvas { map.draw(it.nativeCanvas, size.width, size.height, UniverseSettings.background, dx, dy) }
}

/** Holds every paint, shader and path the sky needs, made once; [draw] allocates nothing per frame. */
private class SkyRenderer {
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val basePaint = Paint()
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val moonPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rocketPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val flamePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fallback by lazy { CanvasMoon() }
    private val halo = Paint().apply {
        shader = RadialGradient(0f, 0f, 2f,
            intArrayOf(0x00E4E2DE, 0x88D7D6EC.toInt(), 0x00D7D6EC),
            floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP)
    }
    private val back = android.graphics.Path()
    private val front = android.graphics.Path()
    private val toLocal = FloatArray(9)
    private val light = FloatArray(3)

    init {
        basePaint.color = 0xFF101216.toInt()
        rocketPaint.shader = UniverseShaders.rocket
        flamePaint.shader = UniverseShaders.flame
    }

    fun draw(
        scope: DrawScope,
        preview: Boolean = false,
        body: CelestialBody = UniverseSettings.body,
        miniature: Boolean = false,
        atlas: AtlasRenderer? = null,
    ) = scope.drawIntoCanvas { c ->
        val s = UniverseScene
        val nc = c.nativeCanvas
        val w = scope.size.width
        val h = scope.size.height
        if (w <= 0f || s.width <= 0f) return@drawIntoCanvas
        val d = s.density
        val bright = UniverseSettings.brightness
        val intro = s.intro
        val ease = intro * intro * (3 - 2 * intro)

        val cx = if (preview) w / 2f else s.moonX + s.driftX
        val cy = if (preview) h / 2f else s.moonY + s.driftY
        val R = when {
            miniature -> minOf(w, h) * 0.48f / body.extent(s.orbitK)
            preview -> h * 0.23f * UniverseSettings.moonSize
            else -> s.visibleRadius() * (0.86f + 0.14f * ease)
        }
        if (R <= 0f) return@drawIntoCanvas
        val groupAlpha = ease

        // The glow follows speech without moving the terminator or relighting the sky.
        val saved = nc.save()
        nc.translate(cx, cy)
        nc.scale(R, R)
        halo.alpha = (255 * ease * bright * s.glow).toInt().coerceIn(0, 255)
        nc.drawCircle(0f, 0f, 2f, halo)
        nc.restoreToCount(saved)

        // Voice ripples: soft rings that follow speech.
        if (s.ripple > 0.01f) {
            ringPaint.strokeWidth = 1.2f * d
            for (i in 0 until 3) {
                val ph = (s.ripplePhase + i / 3f) % 1f
                ringPaint.color = 0xFFE4E2DE.toInt()
                ringPaint.alpha = (255 * s.ripple * 0.22f * (1f - ph) * groupAlpha).toInt()
                nc.drawCircle(cx, cy, R * (1.08f + ph * 0.9f), ringPaint)
            }
        }

        // The orbit, split into the half behind the moon and the half in front.
        buildOrbit(s, cx, cy, R)
        orbitPaint.strokeWidth = 0.9f * d
        orbitPaint.color = 0xFFD6D4D0.toInt()
        orbitPaint.alpha = (255 * s.orbitAlpha * 0.6f * groupAlpha).toInt()
        nc.drawPath(back, orbitPaint)

        val behind = s.rocket[2] < 0f
        if (behind) drawRocket(nc, s, cx, cy, R, groupAlpha, bright, preview)

        // The sphere.
        val real = atlas != null && body == CelestialBody.Atlas && atlas.running && !atlas.failed && run {
            atlas.submit(s.rotation, s.sun, cx, cy, R, bright, UniverseSettings.still)
            atlas.draw(nc, cx, cy, R, groupAlpha)
        }
        val moon = if (real) null else UniverseShaders.sphere(body)
        if (real) {
            // Already on the canvas.
        } else if (moon == null) {
            fallback.draw(nc, cx, cy, R, s.sun, groupAlpha, bright)
        } else {
            moon.setFloatUniform("center", cx, cy)
            moon.setFloatUniform("radius", R)
            moon.setFloatUniform("viewToBody", s.rotation)
            moon.setFloatUniform("sun", s.sun[0], s.sun[1], s.sun[2])
            moon.setFloatUniform("bright", bright)
            moon.setFloatUniform("rimGlow", (s.glow - 0.12f).coerceIn(0f, 1f) + s.done * 0.4f)
            moon.setFloatUniform("alpha", groupAlpha)
            moonPaint.shader = moon
            nc.drawRect(cx - R - 2f, cy - R - 2f, cx + R + 2f, cy + R + 2f, moonPaint)
        }

        orbitPaint.alpha = (255 * s.orbitAlpha * groupAlpha).toInt()
        nc.drawPath(front, orbitPaint)
        if (!behind) drawRocket(nc, s, cx, cy, R, groupAlpha, bright, preview)
    }

    fun drawBackdrop(scope: DrawScope) = scope.drawIntoCanvas { c ->
        val nc = c.nativeCanvas
        val w = scope.size.width
        val h = scope.size.height
        if (w <= 0f || h <= 0f) return@drawIntoCanvas
        val s = UniverseScene
        val bright = UniverseSettings.brightness
        val sky = UniverseShaders.sky
        if (sky != null) {
            s.backdropUniforms { name, value -> sky.setFloatUniform(name, value) }
            sky.setFloatUniform("resolution", w, h)
            basePaint.shader = sky
        }
        nc.drawRect(0f, 0f, w, h, basePaint)
        for (b in s.starsFor().batches) {
            starPaint.color = if (b.tint == 1) 0xFFDCE0EA.toInt() else 0xFFF1EEE8.toInt()
            starPaint.alpha = (b.alpha * bright * 255).toInt().coerceIn(0, 255)
            starPaint.strokeWidth = b.size
            nc.drawPoints(b.points, 0, b.count, starPaint)
        }
    }

    private fun buildOrbit(s: UniverseScene, cx: Float, cy: Float, R: Float) {
        back.rewind(); front.rewind()
        val n = 96
        var prevFront: Boolean? = null
        val inc = UniverseScene.ORBIT_INCLINATION
        val roll = UniverseScene.ORBIT_ROLL
        val cr = kotlin.math.cos(roll); val sr = kotlin.math.sin(roll)
        val si = kotlin.math.sin(inc); val ci = kotlin.math.cos(inc)
        for (i in 0..n) {
            val a = i * 6.2831855f / n
            val c = kotlin.math.cos(a); val sn = kotlin.math.sin(a)
            val y0 = -sn * si
            val x = (c * cr - y0 * sr) * s.orbitK
            val y = (c * sr + y0 * cr) * s.orbitK
            val z = sn * ci
            val px = cx + x * R
            val py = cy - y * R
            val isFront = z >= 0f
            val path = if (isFront) front else back
            if (prevFront != isFront) path.moveTo(px, py) else path.lineTo(px, py)
            // Hidden behind the sphere: the back half is cut where the disc covers it (the moon is drawn over it).
            prevFront = isFront
        }
    }

    private fun drawRocket(nc: android.graphics.Canvas, s: UniverseScene, cx: Float, cy: Float, R: Float, groupAlpha: Float, bright: Float, preview: Boolean) {
        val d = s.density
        val f = s.forward
        val px = cx + s.rocket[0] * R
        val py = cy - s.rocket[1] * R
        // The Voyager stays a recognisable little vehicle whatever the moon's size.
        val length = if (preview) R * 0.55f else (R * 0.5f).coerceIn(18f * d, max(18f * d, R * 0.9f))
        val unit = length / 1.6f
        // The craft can leave the orbit on a side trip. Fade it before it reaches a message.
        val clearance = if (preview) Float.MAX_VALUE else s.rocketClearance(px, py)
        val vehicle = UniverseSettings.vehicle
        val mesh = if (vehicle.mesh && !OrbitVehicleRenderer.degraded) OrbitVehicleRenderer.mesh ?: return else null
        if (vehicle != OrbitVehicle.Rocket && mesh == null) {
            // Keep the same orbital point, occlusion order and message clearance as the rocket.
            val diameter = length * 1.48f
            val alpha = groupAlpha * ((clearance - diameter * 0.52f) / (4f * d)).coerceIn(0f, 1f)
            if (alpha <= 0f || OrbitVehicleRenderer.draw(nc, s, px, py, diameter, alpha, bright)) return
        }
        val opacity = groupAlpha * ((clearance - unit * 1.2f) / (4f * d)).coerceIn(0f, 1f)
        if (opacity == 0f && mesh == null) return
        aim(s)
        // Every place shares one picture, so it keeps flying even where a message hides it.
        mesh?.submit(toLocal, light, unit, s.thrust, bright, UniverseSettings.still, s.frame.longValue)
        if (opacity == 0f) return

        if (mesh != null) {
            val nozzle = mesh.nozzle ?: return
            val exhaust = vehicle.exhaust ?: return
            val axes = mesh.pick(nc, s.frame.longValue) ?: return
            val behindCraft = axes[7] > 0f
            if (behindCraft) drawFlames(nc, s, axes, px, py, unit, nozzle, exhaust, opacity)
            mesh.draw(nc, px, py, unit, opacity)
            if (!behindCraft) drawFlames(nc, s, axes, px, py, unit, nozzle, exhaust, opacity)
            return
        }
        val flameFirst = f[2] > 0f // moving toward you: the flame is behind the craft
        val rocket = UniverseShaders.rocket ?: return
        rocket.setFloatUniform("center", px, py)
        rocket.setFloatUniform("unit", unit)
        rocket.setFloatUniform("toLocal", toLocal)
        rocket.setFloatUniform("light", light[0], light[1], light[2])
        rocket.setFloatUniform("thrust", s.thrust)
        rocket.setFloatUniform("bright", bright)
        rocket.setFloatUniform("alpha", opacity)
        rocketPaint.shader = rocket
        val box = unit * 1.2f

        if (flameFirst) drawFlames(nc, s, toLocal, px, py, unit, ROCKET_NOZZLE, ROCKET_EXHAUST, opacity)
        nc.drawRect(px - box, py - box, px + box, py + box, rocketPaint)
        if (!flameFirst) drawFlames(nc, s, toLocal, px, py, unit, ROCKET_NOZZLE, ROCKET_EXHAUST, opacity)
    }

    /** The craft's attitude and light this frame, into [toLocal] and [light]. */
    private fun aim(s: UniverseScene) {
        val f = s.forward
        // Local axes: y = nose (direction of travel); z = toward the viewer as far as possible (porthole side).
        var zx = -f[2] * f[0]; var zy = -f[2] * f[1]; var zz = 1f - f[2] * f[2]
        var zl = sqrt(zx * zx + zy * zy + zz * zz)
        if (zl < 0.2f) { zx = 0f; zy = 1f; zz = 0f; val k = f[1]; zx -= k * f[0]; zy -= k * f[1]; zz -= k * f[2]; zl = sqrt(zx * zx + zy * zy + zz * zz) }
        zx /= zl; zy /= zl; zz /= zl
        // A gentle bank, so it feels flown rather than slid along a rail.
        val bank = 0.18f * sin(s.time * 0.7f)
        val xx0 = f[1] * zz - f[2] * zy
        val xy0 = f[2] * zx - f[0] * zz
        val xz0 = f[0] * zy - f[1] * zx
        val cb = kotlin.math.cos(bank); val sb = kotlin.math.sin(bank)
        val xx = xx0 * cb + zx * sb; val xy = xy0 * cb + zy * sb; val xz = xz0 * cb + zz * sb
        val nzx = zx * cb - xx0 * sb; val nzy = zy * cb - xy0 * sb; val nzz = zz * cb - xz0 * sb
        // Column-major for AGSL: toLocal * v = (x·v, y·v, z·v).
        toLocal[0] = xx; toLocal[1] = f[0]; toLocal[2] = nzx
        toLocal[3] = xy; toLocal[4] = f[1]; toLocal[5] = nzy
        toLocal[6] = xz; toLocal[7] = f[2]; toLocal[8] = nzz

        // Key light: the sun, softened toward a fixed upper-front fill so the craft always reads.
        light[0] = s.sun[0] * 0.5f - 0.35f; light[1] = s.sun[1] * 0.5f + 0.55f; light[2] = s.sun[2] * 0.5f + 0.6f
    }

    /**
     * One flame, or two side by side, leaving the nozzle opposite the nose and foreshortened with the craft. [axes] is
     * the attitude the craft is drawn in, laid out as [toLocal].
     */
    private fun drawFlames(
        nc: android.graphics.Canvas, s: UniverseScene, axes: FloatArray, px: Float, py: Float, unit: Float,
        nozzle: FloatArray, exhaust: Exhaust, opacity: Float,
    ) {
        val flame = UniverseShaders.flame ?: return
        val thrust = s.thrust
        val length = unit * 1.6f
        val sx = -axes[1]; val sy = axes[4] // screen direction of the flame (y down)
        val sl = sqrt(sx * sx + sy * sy).coerceAtLeast(0.001f)
        val flameLen = length * (0.35f + 0.9f * thrust) * (0.25f + 0.75f * sl) * exhaust.length
        val flameW = length * (0.16f + 0.06f * thrust) * exhaust.width
        val ext = flameLen * 1.4f + flameW * 2f
        flame.setFloatUniform("dir", sx / sl, sy / sl)
        flame.setFloatUniform("len", flameLen.coerceAtLeast(1f))
        flame.setFloatUniform("wid", flameW)
        s.flameUniforms { name, value -> flame.setFloatUniform(name, value) }
        flame.setFloatUniform("thrust", thrust)
        flame.setFloatUniform("alpha", opacity * (0.55f + 0.45f * thrust))
        flame.setFloatUniform("cool", exhaust.cool)
        for (side in 0..(if (nozzle[0] > 0f) 1 else 0)) {
            val x = if (side == 0) nozzle[0] else -nozzle[0]
            val nx = px + (x * axes[0] + nozzle[1] * axes[1] + nozzle[2] * axes[2]) * unit
            val ny = py - (x * axes[3] + nozzle[1] * axes[4] + nozzle[2] * axes[5]) * unit
            flame.setFloatUniform("origin", nx, ny)
            flamePaint.shader = flame
            nc.drawRect(nx - ext, ny - ext, nx + ext, ny + ext, flamePaint)
        }
    }

    private companion object {
        /** The original rocket's flame. */
        val ROCKET_NOZZLE = floatArrayOf(0f, -0.62f, 0f)
        val ROCKET_EXHAUST = Exhaust(1f, 1f, 0f)
    }
}
