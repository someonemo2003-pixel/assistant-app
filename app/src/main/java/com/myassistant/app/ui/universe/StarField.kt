package com.myassistant.app.ui.universe

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/** A fixed sky batched by size, tint and brightness. No per-frame work behind glass. */
class StarField private constructor(
    val batches: Array<Batch>,
) {
    class Batch(
        /** x, y pairs in px. */
        val points: FloatArray,
        val count: Int,
        /** Dot diameter, px. */
        val size: Float,
        /** Resting alpha. */
        val alpha: Float,
        /** Warm (0) to faintly cool (1) white. */
        val tint: Int,
    )

    companion object {
        fun build(w: Float, h: Float, density: Float, amount: Float): StarField {
            val rnd = java.util.Random(20_26_12L)
            val area = w * h / (density * density)
            val total = (area / 1900f * amount).toInt().coerceIn(40, 900)
            val layers = floatArrayOf(0.62f, 0.29f, 0.09f)
            val sizes = floatArrayOf(0.85f, 1.25f, 1.8f)
            val out = ArrayList<Batch>()
            // A few loose clusters make the spread natural (real skies are never uniform).
            val clusters = Array(5) { floatArrayOf(rnd.nextFloat() * w, rnd.nextFloat() * h, (60f + rnd.nextFloat() * 120f) * density) }
            for (layer in 0 until 3) {
                val n = (total * layers[layer]).toInt()
                val buckets = 3
                val lists = Array(buckets) { ArrayList<Float>() }
                repeat(n) {
                    var x: Float
                    var y: Float
                    if (rnd.nextFloat() < 0.28f) {
                        val c = clusters[rnd.nextInt(clusters.size)]
                        // Gaussian scatter around the cluster centre.
                        val u = rnd.nextFloat().coerceAtLeast(1e-4f)
                        val r = sqrt(-2f * ln(u)) * c[2] * 0.5f
                        val a = rnd.nextFloat() * 2f * PI.toFloat()
                        x = c[0] + cos(a) * r; y = c[1] + sin(a) * r
                    } else {
                        x = rnd.nextFloat() * w
                        y = rnd.nextFloat() * h
                    }
                    val bucket = rnd.nextFloat().let { if (it > 0.93f) 2 else if (it > 0.66f) 1 else 0 }
                    lists[bucket].apply { add(x); add(y) }
                }
                for (b in 0 until buckets) {
                    val l = lists[b]
                    if (l.isEmpty()) continue
                    val pts = FloatArray(l.size) { l[it] }
                    val base = when (b) { 2 -> 0.78f; 1 -> 0.5f; else -> 0.26f } * (0.55f + 0.2f * layer)
                    out += Batch(
                        points = pts, count = pts.size,
                        size = sizes[layer] * density * (0.8f + 0.25f * b),
                        alpha = base.coerceAtMost(0.9f),
                        tint = if (rnd.nextFloat() < 0.25f) 1 else 0,
                    )
                }
            }
            return StarField(out.toTypedArray())
        }
    }
}
