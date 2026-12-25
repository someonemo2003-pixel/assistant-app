package com.myassistant.app.ui.universe

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import kotlin.math.pow

/**
 * One red rocket: a single mesh with its materials, read from an `.nvr` file. The nose is +Y, the window faces +Z and
 * the origin rides on the orbit. A damaged file throws here instead of reaching the GPU.
 */
internal class RocketMesh private constructor(private val data: ByteBuffer) {
    val vertices = data.getShort(4).toInt() and 0xFFFF
    private val materials = data.getShort(6).toInt() and 0xFFFF
    val indices = data.getInt(8)
    val scale = data.getFloat(12)
    /** Where the flame leaves, already scaled. With x above 0 there is a second one at -x. */
    val nozzle = floatArrayOf(data.getFloat(16) * scale, data.getFloat(20) * scale, data.getFloat(24) * scale)

    /** Linear colour and roughness of each material, then its own light and metal. */
    val paint = FloatArray(RocketMeshShaders.MATERIALS * 4)
    val glow = FloatArray(RocketMeshShaders.MATERIALS * 4)

    private val vertexStart = HEADER + materials * MATERIAL
    private val indexStart = vertexStart + vertices * VERTEX

    init {
        if (materials !in 1..RocketMeshShaders.MATERIALS || vertices == 0 || indices <= 0 || indices % 3 != 0 ||
            indices > MAX_INDICES || data.capacity() != indexStart + indices * 2 || scale !in 0.1f..2f ||
            nozzle.any { !(it in -2f..2f) }
        ) throw IOException("Not a rocket model")
        for (m in 0 until materials) {
            val at = HEADER + m * MATERIAL
            val light = data.getFloat(at + 8)
            for (c in 0 until 3) {
                paint[m * 4 + c] = linear(byte(at + c))
                glow[m * 4 + c] = linear(byte(at + 4 + c)) * light
            }
            paint[m * 4 + 3] = byte(at + 3)
            glow[m * 4 + 3] = byte(at + 7)
        }
        for (i in 0 until indices) {
            if (data.getShort(indexStart + i * 2).toInt() and 0xFFFF >= vertices) throw IOException("Rocket index out of range")
        }
        for (i in 0 until vertices) {
            if (data.get(vertexStart + i * VERTEX + 9).toInt() and 0xFF >= materials) throw IOException("Rocket material out of range")
        }
    }

    private fun byte(at: Int) = (data.get(at).toInt() and 0xFF) / 255f
    private fun linear(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

    fun vertexData(): ByteBuffer = part(vertexStart, indexStart)
    fun indexData(): ByteBuffer = part(indexStart, data.capacity())
    private fun part(from: Int, to: Int): ByteBuffer =
        data.duplicate().apply { limit(to); position(from) }.slice().order(ByteOrder.LITTLE_ENDIAN)

    companion object {
        private const val HEADER = 32
        private const val MATERIAL = 12
        /** Position as three normalised shorts, normal as three normalised bytes, material as one byte. */
        const val VERTEX = 10
        private const val MAX_INDICES = 60_000

        fun read(bytes: ByteArray): RocketMesh {
            if (bytes.size < HEADER) throw IOException("Not a rocket model")
            val b = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.LITTLE_ENDIAN)
            b.put(bytes)
            b.rewind()
            val sum = CRC32().apply { update(bytes, HEADER, bytes.size - HEADER) }.value.toInt()
            if (b.getInt(0) != 0x3152564E /* NVR1 */ || b.getInt(28) != sum) throw IOException("Damaged rocket model")
            return RocketMesh(b)
        }
    }
}
