package com.myassistant.app.ui.universe

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.InflaterInputStream
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** The root owns the maps. The settings preview borrows them and never opens a second copy. */
internal object SkyResources {
    var sky by mutableStateOf<CatalogSky?>(null)
    var failed by mutableStateOf(false)
    /** The sky's own darkest blue. */
    val base = androidx.compose.ui.graphics.Color(0xFF101520)
}

internal class CatalogSky private constructor(
    private val background: RuntimeShader,
    private val batches: Array<StarBatch>,
) {
    private val camera = SkyCamera()
    private val paint = Paint().apply { shader = background }
    private val dots = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val halo = Paint()

    fun draw(canvas: Canvas, w: Float, h: Float, view: SkyBackground, x: Float, y: Float) {
        if (w <= 0f || h <= 0f) return
        val bright = UniverseSettings.brightness
        val density = UniverseSettings.starDensity
        camera.aim(view, w, h, x, y)
        background.setFloatUniform("center", w * 0.5f, h * 0.5f)
        background.setFloatUniform("basis", camera.axes)
        background.setFloatUniform("focal", camera.focal)
        background.setFloatUniform("brightness", bright)
        canvas.drawRect(0f, 0f, w, h, paint)
        val size = (min(w, h) / 1264f).coerceIn(0.46f, 2f)
        for (batch in batches) batch.draw(canvas, camera, w, h, size, density, bright, dots, halo)
    }

    companion object {
        /** One byte per texel, 8 MiB on the CPU. Keep only the diffuse signal, no RGB photo. */
        fun load(assets: AssetManager): CatalogSky {
            val map = Bitmap.createBitmap(4096, 2048, Bitmap.Config.ALPHA_8)
            val samples = ByteArray(4096 * 2048)
            DataInputStream(InflaterInputStream(assets.open("sky/galaxy.z"))).use {
                it.readFully(samples)
                require(it.read() == -1)
            }
            map.copyPixelsFromBuffer(ByteBuffer.wrap(samples))
            val sampler = BitmapShader(map, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP)
            sampler.filterMode = BitmapShader.FILTER_MODE_LINEAR
            val shader = RuntimeShader(DIFFUSE)
            shader.setInputBuffer("field", sampler)
            val bytes = assets.open("sky/stars.bin").use { it.readBytes() }
            return CatalogSky(shader, StarBatch.read(bytes).toTypedArray())
        }

        // NASA SVS 4851, celestial orientation. Hipparcos and Tycho stars are absent from this layer.
        private const val DIFFUSE = """
uniform shader field;
uniform float2 center;
uniform float3x3 basis;
uniform float focal;
uniform float brightness;
half4 main(float2 fc) {
    float2 q = (fc - center) / focal;
    float3 ray = normalize(basis * float3(q.x, -q.y, 1.0));
    float2 uv = float2(0.5 - atan(ray.y, ray.x) * 0.159154943,
                       0.5 - asin(clamp(ray.z, -1.0, 1.0)) * 0.318309886);
    float f = field.eval(uv * float2(4096.0,2048.0)).a;
    float band = smoothstep(0.12,0.84,f);
    float3 col = float3(5.8,9.0,16.0) + float3(10.0,17.0,27.0)*f
        + float3(20.0,21.0,25.0)*smoothstep(0.055,0.79,f) + float3(14.0,6.0,3.0)*band*band;
    float2 v = (uv - float2(0.26716667,0.52993056)) * float2(360.0,180.0);
    if (dot(v,v) < 3.0) {
        v.y *= 1.28;
        float r = length(v);
        float plume = exp(-3.4*r)*(1.0+0.43*sin(14.0*v.x+10.0*v.y)+0.26*sin(27.0*v.y-9.0*v.x));
        col += float3(33.0,17.0,30.0)*plume + float3(35.0,44.0,46.0)*exp(-16.0*r);
    }
    float noise = fract(52.982*fract(dot(fc,float2(0.06711056,0.00583715)))) - 0.5;
    return half4(half3((col * brightness + noise) / 255.0), 1.0);
}
"""
    }
}

/** Reuse one point array per magnitude / temperature band. Soft wings only on bright stars. */
private class StarBatch(private val xyz: FloatArray, private val mag: Float, color: Int) {
    private val xy = FloatArray(xyz.size / 3 * 2)
    private val v = ((8.05f - mag) / 7f).coerceIn(0f, 1.35f)
    private val sigma = 0.66f + 1.76f * v * v + 1.02f * v
    private val exposure = 1f - exp(-3.8f * 10f.pow(-0.196f * (mag - 2f)))
    private val tint = when (color) {
        0 -> 0xFFBCDFFF.toInt()
        1 -> 0xFFD8E6FF.toInt()
        2 -> 0xFFF5F4F1.toInt()
        3 -> 0xFFFFE3C5.toInt()
        else -> 0xFFFFBD8B.toInt()
    }
    private val glow = if (mag < 4.25f) RadialGradient(
        0f, 0f, 1f,
        intArrayOf(tint, tint and 0x55FFFFFF, tint and 0x11FFFFFF, tint and 0x00FFFFFF),
        floatArrayOf(0f, 0.21f, 0.55f, 1f), Shader.TileMode.CLAMP,
    ) else null

    fun draw(
        c: Canvas, camera: SkyCamera, w: Float, h: Float, scale: Float,
        density: Float, bright: Float, dots: Paint, halo: Paint,
    ) {
        val gain = if (mag > 4f) density else 1f
        if (mag > 8f - max(0f, 1f - density) * 3f) return
        val m = camera.axes
        val halfW = w * 0.5f
        val halfH = h * 0.5f
        var count = 0
        var i = 0
        while (i < xyz.size) {
            val a = xyz[i++]
            val b = xyz[i++]
            val d = xyz[i++]
            val z = a * m[6] + b * m[7] + d * m[8]
            if (z <= 0f) continue
            val k = camera.focal / z
            val x = halfW + (a * m[0] + b * m[1]) * k
            val y = halfH - (a * m[3] + b * m[4] + d * m[5]) * k
            if (x < -64f || x > w + 64f || y < -64f || y > h + 64f) continue
            xy[count++] = x
            xy[count++] = y
        }
        if (count == 0) return
        if (glow != null) {
            halo.shader = glow
            halo.alpha = (115f * bright * ((4.25f - mag) / 3f).coerceIn(0f, 1f)).roundToInt()
            val radius = 12f * sigma * scale
            var j = 0
            while (j < count) {
                val saved = c.save()
                c.translate(xy[j++], xy[j++])
                c.scale(radius, radius)
                c.drawCircle(0f, 0f, 1f, halo)
                c.restoreToCount(saved)
            }
        }
        dots.color = tint
        dots.strokeWidth = max(1f, 3.6f * sigma * scale)
        dots.alpha = (95f * exposure * gain * bright).roundToInt().coerceIn(0, 255)
        c.drawPoints(xy, 0, count, dots)
        dots.strokeWidth = max(0.85f, 1.85f * sigma * scale)
        dots.alpha = (236f * exposure * gain * bright).roundToInt().coerceIn(0, 255)
        c.drawPoints(xy, 0, count, dots)
    }

    companion object {
        fun read(bytes: ByteArray): List<StarBatch> {
            require(bytes.size == 41148 * 6)
            val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val buckets = sortedMapOf<Int, MutableList<Float>>(reverseOrder())
            // Cull outside both possible fields, including the tilt margin, once at load time.
            val orion = SkyCamera().apply { aim(SkyBackground.Orion, 1f, 1f, 0f, 0f) }.axes
            val north = SkyCamera().apply { aim(SkyBackground.Dipper, 1f, 1f, 0f, 0f) }.axes
            while (input.hasRemaining()) {
                val ra = (input.short.toInt() and 65535) * (360f / 65536) * SkyCamera.RAD
                val dec = input.short * (90f / 32767) * SkyCamera.RAD
                val mag = (input.get().toInt() and 255) / 25f - 2f
                val bv = (input.get().toInt() and 255) / 100f - 0.4f
                val a = cos(ra) * cos(dec)
                val b = sin(ra) * cos(dec)
                val d = sin(dec)
                if (a * orion[6] + b * orion[7] + d * orion[8] < 0.45f &&
                    a * north[6] + b * north[7] + d * north[8] < 0.45f) continue
                val t = 4600f * (1f / (0.92f * bv + 1.7f) + 1f / (0.92f * bv + 0.62f))
                val color = when {
                    t > 12000f -> 0
                    t > 7500f -> 1
                    t > 5500f -> 2
                    t > 4250f -> 3
                    else -> 4
                }
                val key = ((mag + 2f) * 2f).roundToInt() * 5 + color
                val points = buckets.getOrPut(key) { ArrayList() }
                points.add(a); points.add(b); points.add(d)
            }
            return buckets.map { (key, points) -> StarBatch(points.toFloatArray(), key / 5 * 0.5f - 2f, key % 5) }
        }
    }
}
