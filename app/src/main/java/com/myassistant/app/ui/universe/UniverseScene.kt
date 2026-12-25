package com.myassistant.app.ui.universe

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class OrbState { Idle, Listening, Thinking, Speaking }

/** How the current screen wants the moon: large and central, a small companion, centre stage for voice, or tucked. */
enum class MoonMood { Hero, Companion, Voice, Page }

/**
 * The Pocket Universe scene: one long-lived object holding scene time, the stars, the moon (place, size, surface
 * rotation), the Silent Voyager's orbit and trips, and the light that answers the assistant. It lives as long as the
 * process, so navigating between screens, or leaving and coming back, continues the same sky instead of restarting it.
 *
 * The renderer reads [frame] inside its draw lambda. Only layout and minute-scale phase changes affect UI state. A tick redraws
 * the sky and recomposes nothing. [tick] allocates nothing.
 */
object UniverseScene {

    /** Bumped once per rendered frame; read only in draw and layout lambdas. */
    val frame = mutableLongStateOf(0L)

    // ---- Time ------------------------------------------------------------------------------------------------------
    /** Scene seconds (only advances while something may move). */
    private var seconds = 0.0
    val time get() = seconds.toFloat()
    val motion get() = UniverseSettings.motion * when {
        UniverseSettings.still -> 0f
        UniverseSettings.reducedMotion -> 0.15f
        else -> 1f
    }
    val craftSpeed get() = if (UniverseSettings.spacecraft) UniverseSettings.spacecraftSpeed else 0f

    // Read at draw time, including when animation is disabled. Only the shader program is cached.
    internal inline fun skyUniforms(set: (String, Float) -> Unit) {
        set("time", time)
        set("motion", motion)
        backdropUniforms(set)
    }

    internal inline fun backdropUniforms(set: (String, Float) -> Unit) {
        set("starDensity", UniverseSettings.starDensity)
        set("bright", UniverseSettings.brightness)
    }

    internal inline fun flameUniforms(set: (String, Float) -> Unit) {
        set("time", time)
        set("spacecraftSpeed", craftSpeed)
    }

    /** Cold-launch intro, 0..1. Starts at 0 once per process; a warm resume finds it at 1 and does not replay it. */
    var intro = 0f; private set

    // ---- Viewport --------------------------------------------------------------------------------------------------
    var width = 0f; private set
    var height = 0f; private set
    var density = 3f; private set
    /** The usable area: screen minus status and navigation bars (and the keyboard, when open). */
    var usable = Area(0f, 0f, 0f, 0f); private set

    fun setViewport(w: Float, h: Float, d: Float, use: Area) {
        if (w != width || h != height || d != density) stars = null
        width = w; height = h; density = d
        if (use != usable) { usable = use; layoutVersion++ }
    }

    // ---- Stars -----------------------------------------------------------------------------------------------------
    var stars: StarField? = null
    private var starDensityBuilt = -1f
    fun starsFor(): StarField {
        val want = UniverseSettings.starDensity
        val s = stars
        if (s != null && starDensityBuilt == want) return s
        starDensityBuilt = want
        return StarField.build(width, height, density, want).also { stars = it }
    }

    // ---- What the screen holds -------------------------------------------------------------------------------------
    // Only visible elements are tracked. Indexed reads avoid creating iterators on every frame.
    private val keys = ArrayList<String>()
    private val occupied = ArrayList<Area>()
    var layoutVersion by mutableIntStateOf(0); private set
    private var placedVersion = -1
    private var lastPlacement = 0f
    var mood = MoonMood.Hero; private set

    fun occupy(key: String, area: Area?) {
        val i = keys.indexOf(key)
        when {
            area == null || area.isEmpty() -> {
                if (i < 0) return
                keys.removeAt(i)
                occupied.removeAt(i)
            }
            i < 0 -> { keys.add(key); occupied.add(area) }
            near(occupied[i], area) -> return
            else -> occupied[i] = area
        }
        bump()
    }

    private var page = false
    private var chatMood = MoonMood.Hero
    /** True on every screen but the chat: the body moves into the top bar. */
    fun setPage(p: Boolean) { page = p; refreshMood() }
    /** The chat's wish: hero when empty, companion beside messages, centre stage in voice. */
    fun setChatMood(m: MoonMood) { chatMood = m; refreshMood() }
    private fun refreshMood() {
        val m = if (page) MoonMood.Page else chatMood
        if (m != mood) { mood = m; bump(); placedVersion = -1 }
    }

    private fun bump() { layoutVersion++ }
    private fun near(a: Area, b: Area) = abs(a.left - b.left) < 2 && abs(a.top - b.top) < 2 &&
        abs(a.right - b.right) < 2 && abs(a.bottom - b.bottom) < 2

    // ---- Reading and typing calm the moon ---------------------------------------------------------------------------
    /** True while the user scrolls, types or the keyboard is open: the moon and its orbit hold almost still. */
    var reading = false
    private var calmK = 1f

    // ---- The moon --------------------------------------------------------------------------------------------------
    /** Moon centre and radius in px, as drawn (springs toward the placement). */
    var moonX = 0f; private set
    var moonY = 0f; private set
    var moonR = 0f; private set
    private var vx = 0f; private var vy = 0f; private var vr = 0f
    private var targetX = 0f; private var targetY = 0f; private var targetR = 0f
    private var spot: MoonPlacement.Spot? = null
    /** No touch target when the available gap is too small. */
    var tucked = true; private set
    /** Drift offset (px) from the slow idle float. */
    var driftX = 0f; private set
    var driftY = 0f; private set

    /** Surface rotation, row-major 3x3 (body → view). Dragging never touches this; rotating never moves the moon. */
    val rotation = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    private var wx = 0f; private var wy = 0f; private var wz = 0f // angular velocity, rad/s (view space)

    /** Sun direction in view space for the real phase (recomputed once a minute). */
    var phase by androidx.compose.runtime.mutableStateOf(MoonPhase.at(System.currentTimeMillis())); private set
    val sun = FloatArray(3).also { MoonPhase.sunDirection(phase, it) }
    private var phaseAt = 0L

    // Touch state
    var touching = false; private set
    var dragging = false; private set
    private var userAnchorX = -1f // normalized 0..1 in usable, or -1
    private var userAnchorY = -1f
    private var userScale = 1f
    private var touchGlow = 0f

    // ---- The Silent Voyager ----------------------------------------------------------------------------------------
    var orbitAngle = 0.9f; private set
    /** Orbit radius in moon radii, its alpha, and its tilt. */
    var orbitK = 1.55f; private set
    var orbitAlpha = 0.22f; private set
    const val ORBIT_INCLINATION = 0.30f // radians from edge-on (a thin ellipse)
    const val ORBIT_ROLL = -0.36f       // radians the ellipse is turned on screen
    /** Rocket centre relative to the moon centre, in moon radii (view space, y up, z toward the viewer). */
    val rocket = floatArrayOf(1.55f, 0f, 0f)
    /** Unit direction of travel (view space). */
    val forward = floatArrayOf(0f, 1f, 0f)
    private val lastRocket = floatArrayOf(Float.NaN, 0f, 0f)
    private var lastSpeed = 0f
    /** Thrust 0..1: flame length and brightness. */
    var thrust = 0.2f; private set
    private var tripT = -1f
    private var tripDur = 9f
    private val tripVec = floatArrayOf(0f, 0f, 0f)
    private var nextTrip = 45f
    private var manoeuvre = 0f

    // ---- Assistant state, as the scene shows it --------------------------------------------------------------------
    var state = OrbState.Idle; private set
    private var task = false
    private var busy = false
    private var errorShown = false
    private var level = 0f
    private var levelS = 0f
    /** The halo: breathing glow + state glow, 0..1. Never changes the lit part of the moon. */
    var glow = 0.18f; private set
    /** Ripple strength around the moon (voice), 0..1, and its phase clock. */
    var ripple = 0f; private set
    var ripplePhase = 0f; private set
    /** A short pearl-white glow when a reply completes. */
    var done = 0f; private set
    private var pulse = 0f
    private var orbitSpeed = (2 * PI / 16).toFloat()

    /**
     * The controller: maps what Nova is doing to the scene. [task] is true while a tool runs. Call it whenever any
     * of these change (cheap: it only sets targets).
     */
    fun setActivity(listening: Boolean, speaking: Boolean, busy: Boolean, task: Boolean, error: Boolean) {
        val s = when {
            listening -> OrbState.Listening
            speaking -> OrbState.Speaking
            busy -> OrbState.Thinking
            else -> OrbState.Idle
        }
        if (this.busy && !busy && !error) done = 1f
        this.busy = busy
        this.task = task && busy
        this.errorShown = error
        state = s
    }

    fun setLevel(v: Float) { level = v.coerceIn(0f, 1f) }
    fun beat() { pulse = 1f }

    // ---- Touch -----------------------------------------------------------------------------------------------------
    fun touchStart() { touching = true }
    fun touchEnd() { touching = false; dragging = false; invalidatePlacement() }

    /** Moves the moon by a drag (px). Position only, never the phase. */
    fun dragBy(dx: Float, dy: Float) {
        dragging = true
        targetX = (targetX + dx).coerceIn(usable.left, usable.right)
        targetY = (targetY + dy).coerceIn(usable.top, usable.bottom)
        moonX = targetX; moonY = targetY; vx = 0f; vy = 0f
        parTX = (parTX - dx * 0.004f).coerceIn(-1f, 1f)
        parTY = (parTY - dy * 0.004f).coerceIn(-1f, 1f)
        if (UniverseSettings.still) frame.longValue++
    }

    /** Ends a drag: the moon keeps a little of the fling, and the place becomes the user's anchor. */
    fun dragEnd(velX: Float, velY: Float) {
        dragging = false
        vx = velX * 0.25f; vy = velY * 0.25f
        if (!usable.isEmpty()) {
            userAnchorX = ((targetX + velX * 0.12f - usable.left) / usable.width).coerceIn(0.05f, 0.95f)
            userAnchorY = ((targetY + velY * 0.12f - usable.top) / usable.height).coerceIn(0.05f, 0.95f)
        }
        // Forget the old spot: the placement holds on to a spot while it stays free (hysteresis), which would send
        // the moon straight back to where it was picked up from.
        spot = null
        placedVersion = -1
    }

    /** One-finger rotate: a trackball turn of the surface by a drag (px). Phase light stays fixed in view space. */
    fun rotateBy(dx: Float, dy: Float, dt: Float) {
        val r = max(moonR, 1f)
        val ax = dy / r
        val ay = dx / r
        applyRotation(ax, ay, 0f)
        if (UniverseSettings.still) frame.longValue++
        if (dt > 0f) { wx = ax / dt; wy = ay / dt; wz = 0f }
    }

    fun rotateEnd() { /* inertia continues from the last angular velocity */ }

    fun pinch(scale: Float) { userScale = (userScale * scale).coerceIn(0.75f, 1.35f); placedVersion = -1 }

    /** A tap: the Voyager makes a small, gentle loop. */
    fun tap() { manoeuvre = 1f }

    // ---- Parallax --------------------------------------------------------------------------------------------------
    var parX = 0f; private set
    var parY = 0f; private set
    private var parTX = 0f
    private var parTY = 0f
    fun gyro(dx: Float, dy: Float) { parTX = dx.coerceIn(-1f, 1f); parTY = dy.coerceIn(-1f, 1f) }

    // ---- The frame -------------------------------------------------------------------------------------------------

    /** Holds everything still (animation scale 0): snaps to the targets without advancing time. */
    fun settleStill() {
        intro = 1f
        ripple = 0f; pulse = 0f; done = 0f; glow = 0.16f
        wx = 0f; wy = 0f; wz = 0f
        place(force = layoutVersion != placedVersion)
        moonX = targetX; moonY = targetY; moonR = targetR
        driftX = 0f; driftY = 0f
        parX = 0f; parY = 0f
        vx = 0f; vy = 0f; vr = 0f
        updatePhase()
        positionRocket()
        frame.longValue++
    }

    /** Advances the scene by [dt] seconds. */
    fun tick(dt0: Float) {
        // Bound spring steps, not the scene clock or the orbit on slow displays.
        val dt = dt0.coerceIn(0f, 0.05f)
        val motion = this.motion
        seconds += dt0
        if (intro < 1f) intro = min(1f, intro + dt / 1.8f)
        calmK = approach(calmK, if (reading) 0.25f else 1f, dt, 3f)

        updatePhase()
        // Bound the search cost during scroll, without waiting for streaming or IME motion to stop.
        if (!dragging && layoutVersion != placedVersion && (time - lastPlacement >= 0.12f || placedVersion < 0)) {
            place(force = true)
        }

        // The moon glides to its spot on a critically damped spring (~0.5 s), retargetable at any time.
        if (!dragging) {
            val k = 46f; val c = 2f * sqrt(k)
            vx += ((targetX - moonX) * k - vx * c) * dt; moonX += vx * dt
            vy += ((targetY - moonY) * k - vy * c) * dt; moonY += vy * dt
        }
        run {
            val k = 30f; val c = 2f * sqrt(k)
            val tr = targetR * (if (touching) 1.06f else 1f)
            vr += ((tr - moonR) * k - vr * c) * dt; moonR += vr * dt
            if (moonR <= 0f) moonR = tr
        }
        // Calm lunar drift: a slow 20 s Lissajous of a few dp, almost gone while reading.
        val amp = 3.5f * density * motion * calmK * (if (tucked || UniverseSettings.pinMoon) 0.2f else 1f)
        driftX = sin(time * (2 * PI / 23).toFloat()) * amp
        driftY = sin(time * (2 * PI / 17).toFloat() + 1.3f) * amp * 0.8f
        val realSky = UniverseSettings.background != SkyBackground.Classic
        if (realSky && UniverseSettings.gyroscope && !UniverseSettings.calm) {
            SkyTilt.step(dt, motion * calmK)
            if (!UniverseSettings.pinMoon && !touching && !tucked && mood != MoonMood.Page) {
                // Limit group travel to the free space around the current orbit. Touch uses the same drift.
                val room = MoonPlacement.clearance(usable, occupied, moonX + driftX, moonY + driftY)
                val spare = max(0f, room - moonR * UniverseSettings.body.extent(orbitK) - density * 2f)
                val gain = min(width, height) * 0.026f
                val dx = SkyTilt.x * gain
                val dy = SkyTilt.y * gain
                val k = min(1f, spare / max(1f, sqrt(dx * dx + dy * dy)))
                driftX += dx * k
                driftY += dy * k
            }
        }
        if (!UniverseSettings.pinMoon) {
            driftX += skyX * density * 3f
            driftY += skyY * density * 3f
        }

        // Surface: inertia after a flick, then a very slow turn on its own tilted axis.
        val decay = exp(-dt * 2.2f)
        wx *= decay; wy *= decay; wz *= decay
        val idle = 0.009f * motion * calmK
        applyRotation((wx + idle * 0.25f) * dt, (wy + idle * 0.96f) * dt, wz * dt)
        if ((time * 10).toInt() % 50 == 0) orthonormalize()

        // Light and orbit follow the assistant's state.
        levelS = approach(levelS, level, dt, 10f)
        pulse = max(0f, pulse - dt * 2.4f)
        done = max(0f, done - dt / 1.2f)
        touchGlow = approach(touchGlow, if (touching) 1f else 0f, dt, 6f)
        val breathe = 0.04f * sin(time * (2 * PI / 14).toFloat()) * motion
        val g = when (state) {
            OrbState.Idle -> 0.16f + breathe
            OrbState.Listening -> 0.24f + levelS * 0.48f
            OrbState.Thinking -> 0.24f + breathe * 0.5f
            OrbState.Speaking -> 0.22f + pulse * 0.32f
        } * (if (errorShown) 0.6f else 1f) + done * 0.35f + touchGlow * 0.12f
        glow = approach(glow, g, dt, if (g > glow) 12f else 4f)
        ripple = approach(ripple, when (state) {
            OrbState.Listening -> 0.35f + levelS * 0.65f
            OrbState.Speaking -> 0.3f + pulse * 0.5f
            else -> 0f
        }, dt, 5f)
        ripplePhase += dt * (0.35f + ripple * 0.25f) * max(motion, 0.3f)
        val speed = (2 * PI).toFloat() * when {
            task -> 1f / 12f
            state == OrbState.Thinking -> 1f / 9f
            state == OrbState.Listening -> 1f / 20f
            state == OrbState.Speaking -> 1f / 14f
            else -> 1f / 16f
        } * (0.5f + 0.5f * calmK)
        orbitSpeed = approach(orbitSpeed, speed + manoeuvre * 1.6f, dt, 2f)
        manoeuvre = max(0f, manoeuvre - dt / 2.2f)
        orbitK = approach(orbitK, when {
            task -> 1.85f
            state == OrbState.Listening -> 1.4f
            state == OrbState.Thinking -> 1.6f
            else -> 1.55f
        } + manoeuvre * 0.25f, dt, 2f)
        orbitAlpha = approach(orbitAlpha, when {
            state == OrbState.Thinking || task -> 0.34f
            state == OrbState.Listening || state == OrbState.Speaking -> 0.28f
            else -> 0.2f
        }, dt, 3f)
        val flightDt = dt0 * craftSpeed * motion
        orbitAngle = (orbitAngle + orbitSpeed * flightDt) % (2 * PI).toFloat()

        // Now and then, a slow look at nearby empty sky.
        if (UniverseSettings.spacecraft && !UniverseSettings.calm && state == OrbState.Idle && !reading && tripT < 0f) {
            nextTrip -= flightDt
            if (nextTrip <= 0f) { startTrip(); nextTrip = 70f + (time * 7.3f % 50f) }
        }
        if (tripT >= 0f) {
            tripT += flightDt / tripDur
            if (tripT >= 1f || state != OrbState.Idle && tripT < 0.15f) tripT = -1f
        }
        positionRocket()

        // Parallax: far stars barely move; it fades while reading.
        val parOn = UniverseSettings.parallax && !UniverseSettings.calm
        parX = approach(parX, if (parOn) parTX * calmK * motion else 0f, dt, 2.5f)
        parY = approach(parY, if (parOn) parTY * calmK * motion else 0f, dt, 2.5f)
        if (!UniverseSettings.gyroscope) { parTX *= exp(-dt * 0.8f); parTY *= exp(-dt * 0.8f) }

        frame.longValue++
    }

    // Ambient depth even without a gyroscope or an active drag.
    val skyX get() = parX + if (UniverseSettings.parallax) sin(time * 0.41f) * motion * calmK else 0f
    val skyY get() = parY + if (UniverseSettings.parallax) sin(time * 0.29f) * motion * calmK else 0f

    private fun approach(v: Float, target: Float, dt: Float, rate: Float) = v + (target - v) * (1f - exp(-dt * rate))

    fun refreshPhase() {
        updatePhase()
        frame.longValue++
    }

    private fun updatePhase() {
        val now = System.currentTimeMillis()
        if (abs(now - phaseAt) >= 60_000L || phaseAt == 0L) {
            phaseAt = now
            phase = MoonPhase.at(now)
            MoonPhase.sunDirection(phase, sun)
        }
    }

    // ---- Placement -------------------------------------------------------------------------------------------------

    fun invalidatePlacement() { placedVersion = -1; bump() }

    private fun place(force: Boolean) {
        if (!force || usable.isEmpty()) return
        placedVersion = layoutVersion
        lastPlacement = time
        val d = density
        val minSide = min(usable.width, usable.height)
        val size = UniverseSettings.moonSize * userScale
        // Pages render the same body in a reserved top-bar slot. Keep the chat anchor intact.
        if (mood == MoonMood.Page) return
        val ext = UniverseSettings.body.extent()
        val (want, px, py) = when (mood) {
            MoonMood.Hero -> Triple(minSide * 0.40f * size, 0.5f, 0.34f)
            MoonMood.Voice -> Triple(minSide * 0.46f * size, 0.5f, 0.38f)
            else -> Triple(minSide * 0.42f * size, 0.5f, 0.34f)
        }
        val ax = if (userAnchorX >= 0f && mood != MoonMood.Voice) userAnchorX else px
        val ay = if (userAnchorY >= 0f && mood != MoonMood.Voice) userAnchorY else py
        val margin = 6f * d
        val least = 12f * d * ext
        val x = usable.left + usable.width * ax
        val y = usable.top + usable.height * ay
        val room = MoonPlacement.clearance(usable, occupied, x, y) - margin
        val s = if (UniverseSettings.pinMoon && userAnchorX >= 0f && mood != MoonMood.Voice && room >= least) {
            MoonPlacement.Spot(x, y, min(want, room), false)
        } else MoonPlacement.place(usable, occupied, want, least, ax, ay, spot, margin)
        spot = s
        tucked = s.tucked
        targetX = s.x; targetY = s.y
        targetR = if (tucked) 0f else s.radius / ext
        if (moonR == 0f || moonX !in usable.left..usable.right || moonY !in usable.top..usable.bottom) { moonX = targetX; moonY = targetY; moonR = targetR }
    }

    // The spring can cross a message or be overtaken by scrolling. Constrain the actual drawn
    // centre (including drift) every frame, even between two free-space searches.
    fun visibleRadius(): Float {
        if (mood == MoonMood.Page) return 0f
        val room = MoonPlacement.clearance(usable, occupied, moonX + driftX, moonY + driftY)
        return min(moonR, (room - 2f * density) / UniverseSettings.body.extent(orbitK)).coerceAtLeast(0f)
    }

    fun rocketClearance(x: Float, y: Float) = MoonPlacement.clearance(usable, occupied, x, y)

    // ---- The Voyager's path ----------------------------------------------------------------------------------------

    private fun orbitPoint(a: Float, k: Float, out: FloatArray) {
        // A circle in the moon's equatorial plane, tipped toward the viewer and turned on screen.
        val c = cos(a); val s = sin(a)
        val x0 = c
        val y0 = -s * sin(ORBIT_INCLINATION)
        val z0 = s * cos(ORBIT_INCLINATION)
        val cr = cos(ORBIT_ROLL); val sr = sin(ORBIT_ROLL)
        out[0] = (x0 * cr - y0 * sr) * k
        out[1] = (x0 * sr + y0 * cr) * k
        out[2] = z0 * k
    }

    private val tmp = FloatArray(3)

    private fun positionRocket() {
        orbitPoint(orbitAngle, orbitK, tmp)
        var x = tmp[0]; var y = tmp[1]; var z = tmp[2]
        if (tripT >= 0f) {
            val w = sin(PI.toFloat() * tripT).let { it * it }
            x += tripVec[0] * w; y += tripVec[1] * w; z += tripVec[2] * w
        }
        rocket[0] = x; rocket[1] = y; rocket[2] = z
        if (lastRocket[0].isNaN()) { lastRocket[0] = x; lastRocket[1] = y; lastRocket[2] = z }
        val dx = x - lastRocket[0]; val dy = y - lastRocket[1]; val dz = z - lastRocket[2]
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len > 1e-5f) {
            // The nose follows the direction of travel, smoothed so it turns, never snaps.
            val f = 0.35f
            forward[0] += (dx / len - forward[0]) * f
            forward[1] += (dy / len - forward[1]) * f
            forward[2] += (dz / len - forward[2]) * f
            val fl = sqrt(forward[0] * forward[0] + forward[1] * forward[1] + forward[2] * forward[2]).coerceAtLeast(1e-4f)
            forward[0] /= fl; forward[1] /= fl; forward[2] /= fl
        }
        // Thrust follows speed and acceleration: tiny at idle, longer when speeding up, dimmer while coasting.
        val speed = len
        val accel = speed - lastSpeed
        lastSpeed = speed
        val coast = if (tripT in 0.42f..0.58f) 0.55f else 1f
        val want = ((0.18f + orbitSpeed * 0.25f + manoeuvre * 0.5f + (if (tripT >= 0f) 0.25f else 0f)) * coast +
            (accel * 400f).coerceIn(-0.1f, 0.3f)).coerceIn(0.08f, 1f)
        thrust += (want - thrust) * 0.08f
        lastRocket[0] = x; lastRocket[1] = y; lastRocket[2] = z
    }

    private fun startTrip() {
        // Look for empty sky beside the moon (never across content), in eight directions.
        val r = max(moonR, 1f)
        var best = -1f
        for (i in 0 until 8) {
            val a = i * (PI / 4).toFloat()
            val dx = cos(a); val dy = sin(a)
            val px = moonX + dx * r * 3.2f
            val py = moonY - dy * r * 3.2f
            if (px < usable.left || px > usable.right || py < usable.top || py > usable.bottom) continue
            var room = Float.MAX_VALUE
            for (o in occupied) room = min(room, o.distanceTo(px, py))
            if (room > r * 1.2f && room > best) { best = room; tripVec[0] = dx * 1.6f; tripVec[1] = dy * 1.6f; tripVec[2] = 0.35f }
        }
        if (best > 0f) { tripT = 0f; tripDur = 9f }
    }

    // ---- Rotation helpers ------------------------------------------------------------------------------------------

    private val rot = FloatArray(9)
    private val res = FloatArray(9)

    private fun applyRotation(ax: Float, ay: Float, az: Float) {
        val angle = sqrt(ax * ax + ay * ay + az * az)
        if (angle < 1e-7f) return
        val x = ax / angle; val y = ay / angle; val z = az / angle
        val c = cos(angle); val s = sin(angle); val t = 1 - c
        rot[0] = t * x * x + c;     rot[1] = t * x * y - s * z; rot[2] = t * x * z + s * y
        rot[3] = t * x * y + s * z; rot[4] = t * y * y + c;     rot[5] = t * y * z - s * x
        rot[6] = t * x * z - s * y; rot[7] = t * y * z + s * x; rot[8] = t * z * z + c
        for (i in 0 until 3) for (j in 0 until 3) {
            res[i * 3 + j] = rot[i * 3] * rotation[j] + rot[i * 3 + 1] * rotation[3 + j] + rot[i * 3 + 2] * rotation[6 + j]
        }
        res.copyInto(rotation)
    }

    private fun orthonormalize() {
        // Gram–Schmidt on the columns keeps the rotation a rotation after many small steps.
        var l = sqrt(rotation[0] * rotation[0] + rotation[3] * rotation[3] + rotation[6] * rotation[6])
        rotation[0] /= l; rotation[3] /= l; rotation[6] /= l
        val d = rotation[0] * rotation[1] + rotation[3] * rotation[4] + rotation[6] * rotation[7]
        rotation[1] -= d * rotation[0]; rotation[4] -= d * rotation[3]; rotation[7] -= d * rotation[6]
        l = sqrt(rotation[1] * rotation[1] + rotation[4] * rotation[4] + rotation[7] * rotation[7])
        rotation[1] /= l; rotation[4] /= l; rotation[7] /= l
        rotation[2] = rotation[3] * rotation[7] - rotation[6] * rotation[4]
        rotation[5] = rotation[6] * rotation[1] - rotation[0] * rotation[7]
        rotation[8] = rotation[0] * rotation[4] - rotation[3] * rotation[1]
    }
}
