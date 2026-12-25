package com.myassistant.app.ui.universe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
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
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/** What the settings page says about Atlas. The saved choice never changes because of a failure. */
internal object AtlasStatus {
    /** The real surface could not run, so the light one stands in for it. */
    var failed by mutableStateOf(false)
    /** Bumped by "try again". */
    var attempt by mutableIntStateOf(0)
}

/**
 * Atlas, the realistic moon. OpenGL ES draws it on its own thread into a GPU buffer, and [draw] puts the finished buffer
 * on the same Canvas as the halo, the orbit and the craft, so their order, position and fading stay exact. Only the
 * turn of the surface can be one frame late. Nothing is copied through the CPU.
 *
 * [submit], [draw], [start] and [stop] belong to the UI thread. Any failure ends in [failed], never in a crash: the
 * caller then draws another moon.
 */
internal class AtlasRenderer(context: Context, private val onStillFrame: () -> Unit) {
    private val assets = context.applicationContext.assets

    /** What one frame shows. The centre is only the fraction of a pixel; the Canvas does the rest. */
    private class Pose {
        val rotation = FloatArray(9)
        val sun = FloatArray(3)
        var radius = 0f
        var fx = 0f
        var fy = 0f
        var bright = 1f
        var still = false
        var step = 0

        fun set(o: Pose) {
            o.rotation.copyInto(rotation); o.sun.copyInto(sun)
            radius = o.radius; fx = o.fx; fy = o.fy; bright = o.bright; still = o.still; step = o.step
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

    private class Frame(val image: Image, val bitmap: Bitmap, val buffers: Buffers, val x: Float, val y: Float, val radius: Float) {
        var leftAt = 0L
        fun close() { bitmap.recycle(); image.close(); buffers.give() }
    }

    @Volatile var failed = false; private set
    private var session: Session? = null
    private val fresh = AtomicReference<Frame?>(null)
    private var shown: Frame? = null
    private val leaving = ArrayDeque<Frame>()
    private var draws = 0L

    private val want = Pose()
    private val sent = Pose()
    private val matrix = Matrix()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    val running get() = session != null

    fun start() {
        if (session != null) return
        failed = false
        sent.radius = 0f
        session = Session()
    }

    /** Frees the GPU maps, the thread and the context. [keepPicture] leaves the last frame up for a quick return. */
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
        if (rest.isNotEmpty()) Handler(android.os.Looper.getMainLooper()).postDelayed({ rest.forEach { it.close() } }, 250)
    }

    /** Asks for a new frame, but only if it would look different. Allocates nothing. */
    fun submit(rotation: FloatArray, sun: FloatArray, cx: Float, cy: Float, radius: Float, bright: Float, still: Boolean) {
        val s = session ?: return
        if (failed || radius < 1f) return
        var turn = 0f
        for (i in 0 until 9) turn = max(turn, abs(rotation[i] - sent.rotation[i]))
        val fx = cx - floor(cx)
        val fy = cy - floor(cy)
        val same = turn * radius < TURN_PX && abs(radius - sent.radius) < 0.25f &&
            abs(fx - sent.fx) < 0.12f && abs(fy - sent.fy) < 0.12f &&
            bright == sent.bright && still == sent.still && sun.contentEquals(sent.sun)
        if (same) return
        rotation.copyInto(want.rotation); sun.copyInto(want.sun)
        want.radius = radius; want.fx = fx; want.fy = fy; want.bright = bright; want.still = still
        // Finer relief at once, coarser relief only when the moon is clearly smaller, so a spring can't flip between them.
        val step = AtlasData.stepFor(radius * 2f)
        want.step = if (sent.step == 0 || step < sent.step) step else AtlasData.stepFor(radius * 2.3f)
        sent.set(want)
        s.ask(want)
    }

    /** Draws the newest finished frame with its centre at ([cx], [cy]). False until there is one. */
    fun draw(canvas: Canvas, cx: Float, cy: Float, radius: Float, alpha: Float): Boolean {
        draws++
        // The screen can still be reading a picture for a few frames after a newer one took its place.
        while (leaving.isNotEmpty() && draws - leaving.first().leftAt > HOLD) leaving.removeFirst().close()
        if (!canvas.isHardwareAccelerated) return false
        fresh.getAndSet(null)?.let { f ->
            shown?.let { it.leftAt = draws; leaving.addLast(it) }
            shown = f
        }
        val f = shown ?: return false
        val k = radius / f.radius
        matrix.setTranslate(-f.x, -f.y)
        matrix.postScale(k, k)
        matrix.postTranslate(cx, cy)
        paint.alpha = (255 * alpha).toInt().coerceIn(0, 255)
        canvas.drawBitmap(f.bitmap, matrix, paint)
        return true
    }

    /** One EGL context with its thread, maps and decoding workers. Every GL call below runs on [thread]. */
    private inner class Session {
        private val thread = HandlerThread("atlas-gl", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        private val handler = Handler(thread.looper)
        private val main = Handler(android.os.Looper.getMainLooper())
        private val pending = Pose()
        private val now = Pose()
        private val asked = AtomicBoolean(false)
        @Volatile private var ended = false
        private var broken = false
        private val gate = Any()
        /** A picture that never comes back is a failure too, even when nothing else asks for a frame. */
        private val late = Runnable { guarded { if (inFlight) throw IOException("The GPU stopped answering") } }

        private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var context: EGLContext = EGL14.EGL_NO_CONTEXT
        private var config: EGLConfig? = null
        private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var buffers: Buffers? = null
        private var program = 0
        private val uniforms = HashMap<String, Int>()
        private var relief: Level? = null
        private var soil: Level? = null
        private var loading: Loader? = null
        private var meshColumns = 0
        private var meshBuffer = 0
        private var meshCount = 0
        private var inFlight = false
        private var again = false
        private var drawn = false
        private val startedAt = SystemClock.elapsedRealtime()

        init { gl { open() } }

        private inline fun guarded(block: () -> Unit) {
            if (ended || broken) return
            try { block() } catch (e: Exception) { fail(e) } catch (e: OutOfMemoryError) { fail(e) }
        }
        private fun gl(block: () -> Unit) = handler.post { guarded(block) }

        private fun fail(e: Throwable) {
            Log.e("NovaUniverse", "Atlas stopped", e)
            broken = true
            free()
            // Only the session on screen may switch Atlas off, not one that stop() has already replaced.
            main.post { if (session === this) { failed = true; AtlasStatus.failed = true; onStillFrame() } }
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
            val half = loading
            half?.cancel(); loading = null
            if (display != EGL14.EGL_NO_DISPLAY) {
                if (context != EGL14.EGL_NO_CONTEXT) {
                    // By hand: some drivers keep their own copy of these after the context is destroyed.
                    for (l in listOf(relief, soil, half?.map)) if (l != null) GLES30.glDeleteTextures(1, intArrayOf(l.texture), 0)
                    if (meshBuffer != 0) GLES30.glDeleteBuffers(1, intArrayOf(meshBuffer), 0)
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
            relief = null; soil = null; meshBuffer = 0; meshColumns = 0; program = 0
        }

        private fun need(ok: Boolean, what: String) { if (!ok) throw IOException("$what (0x${Integer.toHexString(EGL14.eglGetError())})") }

        private fun open() {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val v = IntArray(2)
            need(display != EGL14.EGL_NO_DISPLAY && EGL14.eglInitialize(display, v, 0, v, 1), "EGL")
            val configs = arrayOfNulls<EGLConfig>(1)
            val wanted = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x40 /* ES 3 */, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_NONE,
            )
            need(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, v, 0) && v[0] > 0, "EGL config")
            config = configs[0]
            // Low priority: the chat's own frames go to the GPU first.
            val low = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS).orEmpty().contains("EGL_IMG_context_priority")
            val attributes = if (low) intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, 0x3100, 0x3103, EGL14.EGL_NONE)
            else intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, attributes, 0)
            need(context != EGL14.EGL_NO_CONTEXT, "EGL context")
            // A 1×1 surface until the moon's size is known.
            surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            need(EGL14.eglMakeCurrent(display, surface, surface, context), "EGL surface")

            val i = IntArray(1)
            GLES30.glGetIntegerv(GLES30.GL_MAX_VERTEX_TEXTURE_IMAGE_UNITS, i, 0)
            val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
            if (i[0] < 1 || !extensions.contains("EXT_color_buffer_float") && !extensions.contains("EXT_color_buffer_half_float")) {
                throw IOException("This GPU cannot filter Atlas' heights")
            }
            program = link()
            GLES30.glUseProgram(program)
            for (n in UNIFORMS) uniforms[n] = GLES30.glGetUniformLocation(program, n)
            GLES30.glUniform1i(uniforms.getValue("dem"), 0)
            GLES30.glUniform1i(uniforms.getValue("soil"), 1)
            GLES30.glDisable(GLES30.GL_DITHER)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glFrontFace(GLES30.GL_CW)
            GLES30.glEnable(GLES30.GL_PRIMITIVE_RESTART_FIXED_INDEX)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            loading = Loader("atlas/wac.atl", 1) { soil = it; render() }
        }

        private fun link(): Int {
            val p = GLES30.glCreateProgram()
            val ok = IntArray(1)
            for ((kind, source) in listOf(GLES30.GL_VERTEX_SHADER to AtlasShaders.VERTEX, GLES30.GL_FRAGMENT_SHADER to AtlasShaders.FRAGMENT)) {
                val s = GLES30.glCreateShader(kind)
                GLES30.glShaderSource(s, source)
                GLES30.glCompileShader(s)
                GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
                if (ok[0] == 0) throw IOException("Atlas shader: " + GLES30.glGetShaderInfoLog(s))
                GLES30.glAttachShader(p, s)
                GLES30.glDeleteShader(s)
            }
            GLES30.glLinkProgram(p)
            GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) throw IOException("Atlas program: " + GLES30.glGetProgramInfoLog(p))
            return p
        }

        private inner class Level(val texture: Int, val width: Int, val height: Int, val step: Int)

        /** Decodes a map on two workers and uploads it block by block, so neither the UI nor memory feels it. */
        private inner class Loader(asset: String, val step: Int, private val done: (Level) -> Unit) {
            private val workers: ExecutorService = Executors.newFixedThreadPool(WORKERS)
            private val spare = ArrayBlockingQueue<ByteBuffer>(WORKERS + 2)
            var map: Level? = null; private set
            private var left = 0
            @Volatile private var cancelled = false
            @Volatile private var source: AtlasData? = null

            init {
                workers.execute {
                    try {
                        val data = AtlasData.open(assets.open(asset)).also { source = it }
                        if (cancelled) data.close()
                        val columns = data.width / step
                        val rows = data.height / step
                        gl { if (!cancelled) { left = data.blocks; map = allocate(columns, rows, data.planes == 2) } }
                        val open = java.util.concurrent.atomic.AtomicInteger(WORKERS)
                        repeat(WORKERS + 2) { spare.add(ByteBuffer.allocateDirect(AtlasData.ROWS / step * columns * data.planes)) }
                        repeat(WORKERS) {
                            workers.execute { try { decode(data) } finally { if (open.decrementAndGet() == 0) data.close() } }
                        }
                    } catch (e: Throwable) { source?.close(); if (!cancelled) gl { throw e } }
                }
            }

            private fun decode(data: AtlasData) {
                Process.setThreadPriority(Process.THREAD_PRIORITY_LESS_FAVORABLE)
                try {
                    data.Decoder(step).use { d ->
                        while (!cancelled) {
                            val block = data.read() ?: break
                            val out = spare.take()
                            d.decode(block, out)
                            gl { if (!cancelled) upload(block.index, d.rows, out, data.planes == 2) }
                        }
                    }
                } catch (_: InterruptedException) {
                } catch (e: Throwable) { if (!cancelled) gl { throw e } }
            }

            private fun allocate(w: Int, h: Int, half: Boolean): Level {
                val id = IntArray(1)
                GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, id, 0)
                if (w > id[0]) throw IOException("Atlas needs a texture of $w, the GPU allows ${id[0]}")
                GLES30.glGenTextures(1, id, 0)
                bind(id[0])
                var levels = 1
                while (max(w, h) shr levels > 0) levels++
                GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, levels, if (half) GLES30.GL_R16F else GLES30.GL_R8, w, h)
                if (GLES30.glGetError() != GLES30.GL_NO_ERROR) throw IOException("No memory for Atlas' maps")
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
                return Level(id[0], w, h, step)
            }

            // Unit 2 is only for loading, so a map being drawn is never unbound.
            private fun bind(texture: Int) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            }

            private fun upload(index: Int, rows: Int, data: ByteBuffer, half: Boolean) {
                val m = map ?: return
                bind(m.texture)
                GLES30.glTexSubImage2D(
                    GLES30.GL_TEXTURE_2D, 0, 0, index * rows, m.width, rows, GLES30.GL_RED,
                    if (half) GLES30.GL_HALF_FLOAT else GLES30.GL_UNSIGNED_BYTE, data,
                )
                spare.offer(data)
                if (--left > 0) return
                GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
                if (GLES30.glGetError() != GLES30.GL_NO_ERROR) throw IOException("Atlas' maps did not load")
                workers.shutdown()
                loading = null
                done(m)
            }

            fun cancel() { cancelled = true; workers.shutdownNow(); source?.close() }
        }

        private fun mesh(columns: Int) {
            if (columns == meshColumns) return
            if (meshBuffer != 0) GLES30.glDeleteBuffers(1, intArrayOf(meshBuffer), 0)
            val rows = columns / 2
            val stride = columns + 1
            meshCount = rows * (2 * stride + 1)
            val b = ByteBuffer.allocateDirect(meshCount * 4).order(ByteOrder.nativeOrder())
            val line = IntArray(2 * stride + 1)
            val ints = b.asIntBuffer()
            for (y in 0 until rows) {
                for (x in 0 until stride) { line[2 * x] = (y + 1) * stride + x; line[2 * x + 1] = y * stride + x }
                line[2 * stride] = -1 // restarts the strip
                ints.put(line)
            }
            val id = IntArray(1)
            GLES30.glGenBuffers(1, id, 0)
            meshBuffer = id[0]
            meshColumns = columns
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, meshBuffer)
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, meshCount * 4, b, GLES30.GL_STATIC_DRAW)
        }

        /** Room for the disc, its relief and a pixel of edge. Resizes rarely: buffers are costly to make. */
        private fun target(radius: Float): Buffers {
            val least = ceil(radius * 2.04f + 6f).toInt()
            buffers?.let { if (it.side >= least && it.side <= least * 2) return it }
            val side = (ceil(radius * 2.2f + 6f).toInt() + 63) / 64 * 64
            val reader = ImageReader.newInstance(
                side, side, PixelFormat.RGBA_8888, IMAGES,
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
            return b
        }

        private fun render() {
            if (inFlight) {
                again = true
                return
            }
            synchronized(pending) { now.set(pending) }
            if (now.radius < 1f) return
            val old = relief
            if (soil != null && loading == null && old?.step != now.step) {
                loading = Loader("atlas/lola.atl", now.step) { m ->
                    relief?.let { GLES30.glDeleteTextures(1, intArrayOf(it.texture), 0) }
                    relief = m
                    Log.i("NovaUniverse", "Atlas map ${m.width} ready, ${SystemClock.elapsedRealtime() - startedAt} ms after opening")
                    render()
                }
            }
            val dem = relief ?: return
            val dust = soil ?: return

            val b = target(now.radius)
            val side = b.side.toFloat()
            GLES30.glViewport(0, 0, b.side, b.side)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, dem.texture)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, dust.texture)
            mesh(if (now.radius > 380f) 1024 else 640)
            fun u(name: String) = uniforms.getValue(name)
            GLES30.glUniform2f(u("sizeDEM"), dem.width.toFloat(), dem.height.toFloat())
            GLES30.glUniform2f(u("grid"), meshColumns.toFloat(), meshColumns / 2f)
            GLES30.glUniform2f(u("clip"), 2f * now.radius / side, 2f * now.radius / side)
            GLES30.glUniform2f(u("shift"), 2f * now.fx / side, -2f * now.fy / side)
            // Nova keeps body → view by rows; GL reads columns.
            GLES30.glUniformMatrix3fv(u("rot"), 1, true, now.rotation, 0)
            GLES30.glUniform1f(u("pixelRadius"), now.radius)
            GLES30.glUniform1f(u("shadowQuality"), if (now.still) 1f else 0f)
            GLES30.glUniform1f(u("bright"), now.bright)
            // Near full moon the light leans up a little, so the relief still reads. Same as the approved prototype.
            val z = now.sun[2]
            val y = now.sun[1] + max(0f, (z - 0.963f) / 0.037f) * 0.045f
            val l = sqrt(now.sun[0] * now.sun[0] + y * y + z * z)
            GLES30.glUniform3f(u("sun"), now.sun[0] / l, y / l, z / l)
            GLES30.glUniform1f(u("full"), max(0f, z))
            GLES30.glDrawElements(GLES30.GL_TRIANGLE_STRIP, meshCount, GLES30.GL_UNSIGNED_INT, 0)
            GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, intArrayOf(GLES30.GL_DEPTH), 0)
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
                    val bitmap = Bitmap.wrapHardwareBuffer(hb, SRGB) ?: throw IOException("No bitmap for Atlas' buffer")
                    frame = Frame(image, bitmap, b, b.side / 2f + now.fx, b.side / 2f + now.fy, now.radius)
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

    private companion object {
        /** A new frame once the surface has turned this far at the disc's centre. Smaller is invisible. */
        const val TURN_PX = 0.03f
        /** UI draws a replaced picture is kept for, longer than the screen's own queue. */
        const val HOLD = 3L
        const val IMAGES = 8
        const val WORKERS = 2
        val SRGB: ColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        val UNIFORMS = listOf("dem", "soil", "sizeDEM", "grid", "clip", "shift", "rot", "sun", "full", "pixelRadius", "shadowQuality", "bright")
    }
}
