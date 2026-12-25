package com.myassistant.app.ui.universe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.atan2

/** One resident vehicle for the main orbit and all the small previews. Never decodes the other two. */
internal object OrbitVehicleRenderer {
    private var picture by mutableStateOf<VehiclePicture?>(null)
    var degraded by mutableStateOf(false)
        private set

    /** The red rocket in flight, only while one is chosen. */
    var mesh by mutableStateOf<RocketMeshRenderer?>(null)
        private set

    @Composable
    fun LoadSelection() {
        val context = LocalContext.current.applicationContext
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val vehicle = UniverseSettings.vehicle
        LaunchedEffect(vehicle, lifecycle) {
            if (vehicle == OrbitVehicle.Rocket) return@LaunchedEffect
            if (vehicle.mesh) {
                fly(context, lifecycle, vehicle)
                return@LaunchedEffect
            }
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    picture = withContext(Dispatchers.IO) {
                        safeLoad { VehiclePicture.thumbnail(context, vehicle) }
                    }
                    val model = withContext(Dispatchers.IO) {
                        safeLoad { VehiclePicture.sequence(context, vehicle) }
                    }
                    if (model != null) picture = model
                    degraded = model == null
                    awaitCancellation()
                } finally {
                    if (picture?.vehicle == vehicle) picture = null
                    degraded = false
                }
            }
        }
    }

    /** Holds the GPU only while Nova is on screen. One more try by itself, then the still picture takes over. */
    private suspend fun fly(context: Context, lifecycle: Lifecycle, vehicle: OrbitVehicle) {
        var broken by mutableStateOf(false)
        val craft = RocketMeshRenderer(
            context.assets, "orbit/${vehicle.id}.nvr", vehicle.exhaust!!.light,
            onStillFrame = { UniverseScene.frame.longValue++ }, onFailed = { broken = true },
        )
        mesh = craft
        try {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    repeat(2) { attempt ->
                        if (attempt > 0) delay(3_000L)
                        broken = false
                        craft.start()
                        UniverseScene.frame.longValue++
                        snapshotFlow { broken }.first { it }
                        craft.stop(keepPicture = true)
                    }
                    craft.stop()
                    picture = withContext(Dispatchers.IO) { safeLoad { VehiclePicture.thumbnail(context, vehicle) } }
                    degraded = true
                    UniverseScene.frame.longValue++
                    awaitCancellation()
                } finally {
                    craft.stop(keepPicture = true)
                    if (picture?.vehicle == vehicle) picture = null
                    degraded = false
                }
            }
        } finally {
            craft.stop()
            if (mesh === craft) mesh = null
        }
    }

    private inline fun safeLoad(load: () -> VehiclePicture): VehiclePicture? = try {
        load()
    } catch (e: Exception) {
        android.util.Log.w("NovaUniverse", "Orbital vehicle unavailable", e)
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    fun draw(
        canvas: Canvas, scene: UniverseScene, x: Float, y: Float, diameter: Float,
        opacity: Float, bright: Float,
    ): Boolean {
        // Avoid flashing the old rocket during the first few milliseconds of an explicit switch.
        val current = picture ?: return !degraded
        if (current.vehicle != UniverseSettings.vehicle) return true
        val still = UniverseSettings.calm || !UniverseSettings.spacecraft
        val phase = if (still) 0f else OrbitViews.position(scene.orbitAngle)
        val bank = if ((current.vehicle == OrbitVehicle.Discovery || current.vehicle.mesh) && !still) {
            // These rendered noses already point about 32 degrees clockwise from vertical.
            Math.toDegrees(atan2(scene.forward[0], scene.forward[1]).toDouble()).toFloat() - 32f
        } else {
            Math.toDegrees(-UniverseScene.ORBIT_ROLL.toDouble()).toFloat()
        }
        current.draw(canvas, x, y, diameter, bank, phase, opacity, bright)
        return true
    }
}

/** Supersampled views of the original 3D meshes with a transparent gutter on every side. */
private class VehiclePicture(
    val vehicle: OrbitVehicle,
    private val bitmap: Bitmap,
    private val program: RuntimeShader?,
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = program }

    fun draw(
        canvas: Canvas, x: Float, y: Float, diameter: Float, bank: Float, phase: Float,
        opacity: Float, bright: Float,
    ) {
        val saved = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(bank)
        val side = if (program == null) bitmap.width.toFloat() else OrbitViews.SIZE.toFloat()
        canvas.scale(diameter / side, diameter / side)
        canvas.translate(-side / 2f, -side / 2f)
        if (program == null) {
            paint.alpha = (255f * opacity).toInt().coerceIn(0, 255)
            canvas.drawBitmap(bitmap, 0f, 0f, paint)
        } else {
            val from = phase.toInt()
            val to = (from + 1) % OrbitViews.COUNT
            program.setFloatUniform("first", OrbitViews.left(from), OrbitViews.top(from))
            program.setFloatUniform("second", OrbitViews.left(to), OrbitViews.top(to))
            program.setFloatUniform("blend", phase - from)
            program.setFloatUniform("opacity", opacity)
            program.setFloatUniform("bright", bright)
            canvas.drawRect(0f, 0f, side, side, paint)
        }
        canvas.restoreToCount(saved)
    }

    companion object {
        fun thumbnail(ctx: Context, vehicle: OrbitVehicle): VehiclePicture {
            val image = requireNotNull(BitmapFactory.decodeResource(ctx.resources, vehicle.thumbnail))
            return VehiclePicture(vehicle, image, null)
        }

        fun sequence(ctx: Context, vehicle: OrbitVehicle): VehiclePicture {
            val map = ctx.assets.open("orbit/${vehicle.id}.webp").use {
                requireNotNull(BitmapFactory.decodeStream(it))
            }
            require(
                map.width == OrbitViews.COLUMNS * OrbitViews.SIZE &&
                    map.height == OrbitViews.COUNT / OrbitViews.COLUMNS * OrbitViews.SIZE
            )
            val input = BitmapShader(map, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            input.filterMode = BitmapShader.FILTER_MODE_LINEAR
            val shader = RuntimeShader(VIEWS)
            shader.setInputShader("views", input)
            return VehiclePicture(vehicle, map, shader)
        }

        private const val VIEWS = """
uniform shader views;
uniform float2 first;
uniform float2 second;
uniform float blend;
uniform float opacity;
uniform float bright;

half4 main(float2 fc) {
    float2 p = clamp(fc, float2(0.5), float2(319.5));
    float4 a = float4(views.eval(first + p));
    float4 b = float4(views.eval(second + p));
    float4 col = mix(a, b, blend);
    return half4(float4(min(col.rgb * bright, float3(col.a)), col.a) * opacity);
}
"""
    }
}
