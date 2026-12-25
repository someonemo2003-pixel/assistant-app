package com.myassistant.app.ui.universe

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.util.Log
import java.io.IOException
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Draws a red rocket's real mesh on its own GPU thread, the way [AtlasRenderer] draws the moon: into a buffer that
 * [draw] puts on the same Canvas as the orbit and the moon, so passing behind the moon stays exact. Only the craft's
 * attitude can be a frame late, never its place.
 *
 * Every picture also holds the craft at a half, a quarter and an eighth, so the small previews stay smooth too.
 * [start], [stop], [submit] and [draw] belong to the UI thread. A failure calls [onFailed]; it never crashes.
 */
internal class RocketMeshRenderer(
    private val assets: AssetManager,
    private val asset: String,
    /** The flame's own light on the tail. */
    private val fire: FloatArray,
    private val onStillFrame: () -> Unit,
    private val onFailed: () -> Unit,
) {
    private class Pose {
        val toLocal = FloatArray(9)
        val light = FloatArray(3)
        var unit = 0f
        var thrust = 0f
        var bright = 1f
        var still = false

        fun set(o: Pose) {
            o.toLocal.copyInto(toLocal); o.light.copyInto(light)
            unit = o.unit; thrust = o.thrust; bright = o.bright; still = o.still
        }
    }

    /** A buffer queue. It closes only after its last picture has left the screen. */
    private class Buffers(val side: Int, val reader: ImageReader) {
        private var live = 0
        private var retired = false
        @Synchronized fun take() { live++ }
        @Synchronized fun give() { if (--live == 0 && retired) reader.close() }
        @Synchronized fun retire() { retired = true; if (live == 0) reader.close() }
    }

    /** [unit] is how many of its pixels one model unit takes at full size, [toLocal] the attitude it shows. */
    private class Frame(val image: Image, val bitmap: Bitmap, val buffers: Buffers, val unit: Float, val toLocal: FloatArray) {
        var leftAt = 0L
        fun close() { bitmap.recycle(); image.close(); buffers.give() }
    }

    /** Known once the model is read; the flames start here. */
    @Volatile var nozzle: FloatArray? = null; private set
    private var session: Session? = null
    private val fresh = AtomicReference<Frame?>(null)
    private var shown: Frame? = null
    private val leaving = ArrayDeque<Frame>()
    private val want = Pose()
    private val sent = Pose()
    private var largest = 0f
    private var largestAt = 0L
    private val from = Rect()
    private val to = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val srgb = ColorSpace.get(ColorSpace.Named.SRGB)

    fun start() {
        if (session != null) return
        sent.unit = 0f
        session = Session()
    }

    /** Frees the thread and the context. [keepPicture] leaves the last frame up for a quick return. */
    fun stop(keepPicture: Boolean = false) {
        session?.end()
        session = null
        fresh.getAndSet(null)?.close()
        if (!keepPicture) {
            shown?.let { leaving.addLast(it) }
            shown = null
        }
        // Nobody may draw for a while, so the replaced pictures go by time instead.
        val rest = leaving.toList()
        leaving.clear()
        if (rest.isNotEmpty()) Handler(Looper.getMainLooper()).postDelayed({ rest.forEach { it.close() } }, 250)
    }

    /**
     * Asks for a new frame, but only if it would look different. [unit] is one model unit on screen. The largest place
     * that drew in the last few scene frames decides the size: the main sky, or a preview while the moon is tucked away.
     * Allocates nothing.
     */
    fun submit(toLocal: FloatArray, light: FloatArray, unit: Float, thrust: Float, bright: Float, still: Boolean, frame: Long) {
        val s = session ?: return
        if (unit < 1f || unit < largest && frame - largestAt <= HOLD) return
        largest = unit; largestAt = frame
        var turn = 0f
        for (i in 0 until 9) turn = max(turn, abs(toLocal[i] - sent.toLocal[i]))
        if (turn * unit < TURN_PX && abs(unit - sent.unit) < 0.5f && abs(thrust - sent.thrust) < 0.01f &&
            bright == sent.bright && still == sent.still && light.contentEquals(sent.light)
        ) return
        toLocal.copyInto(want.toLocal); light.copyInto(want.light)
        want.unit = unit; want.thrust = thrust; want.bright = bright; want.still = still
        sent.set(want)
        s.ask(want)
    }

    /**
     * Takes the newest finished picture for [draw] and gives the attitude it shows, so the flames stay on its nozzles
     * whatever the scene does meanwhile. Several places draw the same picture, so pictures leave by the scene's [frame]
     * number and not by draws. Null while there is nothing to draw on [canvas].
     */
    fun pick(canvas: Canvas, frame: Long): FloatArray? {
        while (leaving.isNotEmpty() && frame - leaving.first().leftAt > HOLD) leaving.removeFirst().close()
        if (!canvas.isHardwareAccelerated) return null
        fresh.getAndSet(null)?.let { f ->
            shown?.let { it.leftAt = frame; leaving.addLast(it) }
            shown = f
        }
        return shown?.toLocal
    }

    /** Draws the picked picture with the craft's origin at ([x], [y]). */
    fun draw(canvas: Canvas, x: Float, y: Float, unit: Float, alpha: Float) {
        val f = shown ?: return
        val side = f.buffers.side
        val half = side / 2f * unit / f.unit
        var level = 0
        while (level < LEVELS - 1 && 2f * half < 0.36f * (side shr level)) level++
        val size = side shr level
        val left = if (level == 0) 0 else side
        val top = side - levelBottom(side, level) - size
        from.set(left, top, left + size, top + size)
        to.set(x - half, y - half, x + half, y + half)
        paint.alpha = (255 * alpha).toInt().coerceIn(0, 255)
        canvas.drawBitmap(f.bitmap, from, to, paint)
    }

    /** One EGL context with its thread. Every GL call below runs on [thread]. */
    private inner class Session {
        private val thread = HandlerThread("rocket-gl", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        private val handler = Handler(thread.looper)
        private val main = Handler(Looper.getMainLooper())
        private val pending = Pose()
        private val now = Pose()
        private val asked = AtomicBoolean(false)
        @Volatile private var ended = false
        private val gate = Any()
        /** A picture that never comes back is a failure too, even when nothing else asks for a frame. */
        private val late = Runnable { guarded { if (inFlight) throw IOException("The GPU stopped answering") } }

        private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var context: EGLContext = EGL14.EGL_NO_CONTEXT
        private var config: EGLConfig? = null
        private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var buffers: Buffers? = null
        private var program = 0
        private val meshBuffers = IntArray(2)
        /** The smooth-edged picture before it is resolved: colour and depth, four samples each. */
        private val soft = IntArray(1)
        private val layers = IntArray(2)
        private var samples = 4
        private var count = 0
        private var scale = 1f
        private val uniforms = HashMap<String, Int>()
        private var inFlight = false
        private var again = false
        private var drawn = false

        init { gl { open() } }

        private inline fun guarded(block: () -> Unit) {
            if (ended) return
            try { block() } catch (e: Exception) { fail(e) } catch (e: OutOfMemoryError) { fail(e) }
        }
        private fun gl(block: () -> Unit) = handler.post { guarded(block) }

        private fun fail(e: Throwable) {
            Log.e("NovaUniverse", "Rocket stopped", e)
            ended = true
            free()
            main.post { if (session === this) onFailed() }
        }

        fun ask(pose: Pose) {
            synchronized(pending) { pending.set(pose) }
            if (asked.compareAndSet(false, true)) gl { asked.set(false); render() }
        }

        fun end() {
            // After this no picture of this session can reach the shared slot.
            synchronized(gate) { ended = true }
            handler.post { free() }
            thread.quitSafely()
        }

        private fun free() {
            if (display != EGL14.EGL_NO_DISPLAY) {
                if (context != EGL14.EGL_NO_CONTEXT) {
                    // By hand: some drivers keep their own copy of these after the context is destroyed.
                    GLES30.glDeleteBuffers(2, meshBuffers, 0)
                    GLES30.glDeleteFramebuffers(1, soft, 0)
                    GLES30.glDeleteRenderbuffers(2, layers, 0)
                    if (program != 0) GLES30.glDeleteProgram(program)
                }
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglReleaseThread()
            }
            // Not eglTerminate: the display is shared with the rest of the app's drawing.
            surface = EGL14.EGL_NO_SURFACE; context = EGL14.EGL_NO_CONTEXT; display = EGL14.EGL_NO_DISPLAY
            buffers?.retire(); buffers = null
            program = 0
        }

        private fun need(ok: Boolean, what: String) {
            if (!ok) throw IOException("$what (0x${Integer.toHexString(EGL14.eglGetError())}, 0x${Integer.toHexString(GLES30.glGetError())})")
        }

        private fun open() {
            val mesh = RocketMesh.read(assets.open(asset).use { it.readBytes() })
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val v = IntArray(2)
            need(display != EGL14.EGL_NO_DISPLAY && EGL14.eglInitialize(display, v, 0, v, 1), "EGL")
            val configs = arrayOfNulls<EGLConfig>(1)
            val wanted = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x40 /* ES 3 */, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE,
            )
            need(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, v, 0) && v[0] > 0, "EGL config")
            config = configs[0]
            // Low priority: the chat's own frames go to the GPU first.
            val low = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS).orEmpty().contains("EGL_IMG_context_priority")
            val attributes = if (low) intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, 0x3100, 0x3103, EGL14.EGL_NONE)
            else intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, attributes, 0)
            need(context != EGL14.EGL_NO_CONTEXT, "EGL context")
            // A 1×1 surface until the craft's size is known.
            surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            need(EGL14.eglMakeCurrent(display, surface, surface, context), "EGL surface")

            program = link()
            GLES30.glUseProgram(program)
            for (n in UNIFORMS) uniforms[n] = GLES30.glGetUniformLocation(program, n)
            GLES30.glUniform4fv(uniforms.getValue("paint"), RocketMeshShaders.MATERIALS, mesh.paint, 0)
            GLES30.glUniform4fv(uniforms.getValue("glow"), RocketMeshShaders.MATERIALS, mesh.glow, 0)
            GLES30.glUniform3fv(uniforms.getValue("fire"), 1, fire, 0)
            GLES30.glUniform1f(uniforms.getValue("nozzle"), mesh.nozzle[1] / mesh.scale)
            scale = mesh.scale

            GLES30.glGenBuffers(2, meshBuffers, 0)
            val points = mesh.vertexData()
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, meshBuffers[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, points.remaining(), points, GLES30.GL_STATIC_DRAW)
            val order = mesh.indexData()
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, meshBuffers[1])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, order.remaining(), order, GLES30.GL_STATIC_DRAW)
            for (i in 0 until 3) GLES30.glEnableVertexAttribArray(i)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_SHORT, true, RocketMesh.VERTEX, 0)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_BYTE, true, RocketMesh.VERTEX, 6)
            GLES30.glVertexAttribIPointer(2, 1, GLES30.GL_UNSIGNED_BYTE, RocketMesh.VERTEX, 9)
            count = mesh.indices

            GLES30.glGetIntegerv(GLES30.GL_MAX_SAMPLES, v, 0)
            samples = minOf(4, v[0])
            GLES30.glGenFramebuffers(1, soft, 0)
            GLES30.glGenRenderbuffers(2, layers, 0)
            GLES30.glDisable(GLES30.GL_DITHER)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            need(GLES30.glGetError() == GLES30.GL_NO_ERROR, "Rocket model")
            nozzle = mesh.nozzle
        }

        private fun link(): Int {
            val p = GLES30.glCreateProgram()
            val ok = IntArray(1)
            for ((kind, source) in listOf(GLES30.GL_VERTEX_SHADER to RocketMeshShaders.VERTEX, GLES30.GL_FRAGMENT_SHADER to RocketMeshShaders.FRAGMENT)) {
                val s = GLES30.glCreateShader(kind)
                GLES30.glShaderSource(s, source)
                GLES30.glCompileShader(s)
                GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
                if (ok[0] == 0) throw IOException("Rocket shader: " + GLES30.glGetShaderInfoLog(s))
                GLES30.glAttachShader(p, s)
                GLES30.glDeleteShader(s)
            }
            GLES30.glLinkProgram(p)
            GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) throw IOException("Rocket program: " + GLES30.glGetProgramInfoLog(p))
            return p
        }

        /** Room for the craft in any attitude, with its smaller copies beside it. Resizes rarely: buffers are costly. */
        private fun target(unit: Float): Buffers {
            val least = ceil(unit * 2f * REACH).toInt()
            buffers?.let { if (it.side >= least && it.side <= least * 2) return it }
            val side = (ceil(least * 1.08f).toInt() + 63) / 64 * 64
            val width = side + side / 2
            val reader = ImageReader.newInstance(
                width, side, PixelFormat.RGBA_8888, IMAGES,
                HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE,
            )
            val b = Buffers(side, reader)
            reader.setOnImageAvailableListener({ guarded { arrived(b) } }, handler)
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            surface = EGL14.eglCreateWindowSurface(display, config, reader.surface, intArrayOf(EGL14.EGL_NONE), 0)
            buffers?.retire()
            buffers = b
            need(surface != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, surface, surface, context), "EGL window")
            EGL14.eglSwapInterval(display, 0)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, soft[0])
            for ((i, format, slot) in listOf(
                Triple(0, GLES30.GL_RGBA8, GLES30.GL_COLOR_ATTACHMENT0), Triple(1, GLES30.GL_DEPTH_COMPONENT16, GLES30.GL_DEPTH_ATTACHMENT),
            )) {
                GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, layers[i])
                GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, samples, format, width, side)
                GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, slot, GLES30.GL_RENDERBUFFER, layers[i])
            }
            need(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE, "Rocket target")
            return b
        }

        private fun render() {
            if (inFlight) {
                again = true
                return
            }
            synchronized(pending) { now.set(pending) }
            if (now.unit < 1f) return
            // Twice the pixels each way, on top of the four samples: the panel lines are finer than a pixel.
            val unit = now.unit * 2f
            val b = target(unit)
            val side = b.side
            fun u(name: String) = uniforms.getValue(name)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, soft[0])
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
            // [toLocal] by columns is view → model, so read by rows it is model → view.
            GLES30.glUniformMatrix3fv(u("toView"), 1, true, now.toLocal, 0)
            GLES30.glUniform1f(u("scale"), scale * unit * 2f / side)
            val l = now.light
            val n = sqrt(l[0] * l[0] + l[1] * l[1] + l[2] * l[2]).coerceAtLeast(1e-4f)
            GLES30.glUniform3f(u("sun"), l[0] / n, l[1] / n, l[2] / n)
            GLES30.glUniform1f(u("thrust"), now.thrust)
            GLES30.glUniform1f(u("bright"), now.bright)
            for (level in 0 until LEVELS) {
                GLES30.glViewport(if (level == 0) 0 else side, levelBottom(side, level), side shr level, side shr level)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, count, GLES30.GL_UNSIGNED_SHORT, 0)
            }
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0)
            val width = side + side / 2
            GLES30.glBlitFramebuffer(0, 0, width, side, 0, 0, width, side, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)
            GLES30.glInvalidateFramebuffer(GLES30.GL_READ_FRAMEBUFFER, 2, SPENT, 0)
            inFlight = true
            handler.postDelayed(late, 1500)
            need(EGL14.eglSwapBuffers(display, surface), "EGL swap")
        }

        /** The buffer came back. Waits until the GPU has finished it, then hands it to the UI. */
        private fun arrived(b: Buffers) {
            val image = b.reader.acquireNextImage() ?: return
            b.take()
            var frame: Frame? = null
            try {
                val finished = image.fence.use { it.await(Duration.ofMillis(1000)) }
                if (!finished) throw IOException("The GPU took too long")
                image.hardwareBuffer!!.use { hb ->
                    val bitmap = Bitmap.wrapHardwareBuffer(hb, srgb) ?: throw IOException("No bitmap for the rocket's buffer")
                    frame = Frame(image, bitmap, b, now.unit * 2f, now.toLocal.copyOf())
                }
            } finally {
                if (frame == null) { image.close(); b.give() }
            }
            handler.removeCallbacks(late)
            inFlight = false
            // stop() may have run meanwhile. The slot belongs to the next session then, so this picture just goes.
            val current = synchronized(gate) { if (!ended) fresh.getAndSet(frame)?.close(); !ended }
            if (!current) { frame?.close(); return }
            val first = !drawn
            drawn = true
            if (first || now.still) main.post { onStillFrame() }
            if (again) { again = false; render() }
        }
    }

    internal companion object {
        /** Full size, then a half, a quarter and an eighth stacked beside it. */
        const val LEVELS = 4
        /** From the origin to the farthest tip of either craft, in model units, with a little air. */
        const val REACH = 0.9f
        private const val TURN_PX = 0.05f
        /** Scene frames a replaced picture is kept for, longer than the screen's own queue. */
        private const val HOLD = 3L
        private const val IMAGES = 8
        private val SPENT = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_DEPTH_ATTACHMENT)
        private val UNIFORMS = listOf("toView", "scale", "paint", "glow", "sun", "fire", "nozzle", "thrust", "bright")

        /** How far a copy starts above the bottom of a picture [side] pixels tall. */
        fun levelBottom(side: Int, level: Int) = if (level == 0) 0 else side - (side shr (level - 1))
    }
}
