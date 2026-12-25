package com.myassistant.app.ui.universe

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

/**
 * Reads Atlas' two bundled maps (`.atl`): NASA LOLA heights (11520×5760, steps of 8 m) and LROC reflectance
 * (4096×2048, 8 bit). A file is a header, a directory, then independent zlib blocks of 64 rows, so nothing ever holds
 * the whole map in memory. zlib's own checksum catches a damaged block. Pure Kotlin, so a plain unit test covers it.
 */
internal class AtlasData private constructor(
    private val input: DataInputStream,
    val planes: Int,
    val width: Int,
    val height: Int,
    private val sizes: IntArray,
    private val differenced: BooleanArray,
) : AutoCloseable {

    val blocks get() = sizes.size
    private var next = 0
    private var closed = false

    /** One compressed block, in file order. Safe to call from several workers; null after the last one or once closed. */
    @Synchronized
    fun read(): Packed? {
        val i = next
        if (closed || i >= blocks) return null
        val data = ByteArray(sizes[i])
        input.readFully(data)
        next = i + 1
        return Packed(i, data, differenced[i])
    }

    /** Waits for a read in progress: closing an Android asset under a reader crashes the whole process. */
    @Synchronized
    override fun close() { closed = true; input.close() }

    class Packed(val index: Int, val data: ByteArray, val differenced: Boolean)

    /** A worker's reusable buffers. [step] averages step×step source samples into one, for a smaller moon on screen. */
    inner class Decoder(val step: Int) : AutoCloseable {
        private val inflater = Inflater()
        private val raw = ByteArray(planes * ROWS * width)
        private val row = IntArray(width)
        private val sums = IntArray(width / step)
        private val half = if (planes == 2) halves(step) else null

        init { require(step in 1..ROWS && ROWS % step == 0 && width % step == 0 && (planes == 2 || step == 1)) }

        val rows get() = ROWS / step
        val columns get() = width / step
        /** Bytes [decode] writes: half floats in km for heights, one byte per sample for reflectance. */
        val bytes get() = rows * columns * planes

        fun decode(block: Packed, out: ByteBuffer) {
            inflater.reset()
            inflater.setInput(block.data)
            var n = 0
            while (n < raw.size) {
                val got = inflater.inflate(raw, n, raw.size - n)
                if (got == 0) throw IOException("Atlas block ${block.index} is short")
                n += got
            }
            // One more call reads the checksum, and proves that the block ends here.
            if (inflater.inflate(ByteArray(1)) != 0 || !inflater.finished()) throw IOException("Atlas block ${block.index} is too long")
            out.clear()
            out.order(ByteOrder.nativeOrder())
            if (planes == 2) heights(block.differenced, out) else reflectance(block.differenced, out)
            out.flip()
        }

        private fun reflectance(differenced: Boolean, out: ByteBuffer) {
            if (differenced) for (y in 0 until ROWS) {
                var v = 0
                for (i in y * width until (y + 1) * width) { v += raw[i]; raw[i] = v.toByte() }
            }
            out.put(raw)
        }

        // Low bytes then high bytes of zigzag differences along the row, and (if [differenced]) down the column too.
        private fun heights(differenced: Boolean, out: ByteBuffer) {
            val high = ROWS * width
            val table = half!!
            val bias = 2048 * step * step
            row.fill(0)
            for (y in 0 until ROWS) {
                if (y % step == 0) sums.fill(0)
                val at = y * width
                var v = 0
                for (x in 0 until width) {
                    val z = (raw[at + x].toInt() and 255) or ((raw[high + at + x].toInt() and 255) shl 8)
                    val d = (z ushr 1) xor -(z and 1)
                    val delta = if (differenced) row[x] + d else d
                    row[x] = delta
                    v += delta
                    if (v < -2048 || v > 2047) throw IOException("Atlas height out of range")
                    sums[x / step] += v
                }
                if (y % step == step - 1) for (s in sums) out.putShort(table[s + bias])
            }
        }

        override fun close() = inflater.end()
    }

    companion object {
        /** Rows in one block. */
        const val ROWS = 64
        private const val MAGIC = 0x314C5441 // "ATL1", little endian

        fun open(stream: InputStream, buffer: Int = 1 shl 16): AtlasData {
            val input = DataInputStream(stream.buffered(buffer))
            try {
                fun int() = Integer.reverseBytes(input.readInt())
                fun check(ok: Boolean) { if (!ok) throw IOException("Not an Atlas map") }
                check(int() == MAGIC)
                val planes = int(); val w = int(); val h = int()
                check(planes in 1..2 && w in ROWS..16384 && h in ROWS..8192 && h % ROWS == 0 && int() == ROWS)
                val count = int()
                check(count == h / ROWS && int() == 16)
                int() // metres in one height step
                val sizes = IntArray(count)
                val modes = BooleanArray(count)
                var offset = 32 + 16 * count
                for (i in 0 until count) {
                    check(int() == offset)
                    sizes[i] = int()
                    val mode = int()
                    check(sizes[i] in 1..planes * ROWS * w + 4096 && mode in 0..1)
                    modes[i] = mode == 1
                    int() // CRC of the decoded samples, checked by the export tool
                    offset += sizes[i]
                }
                return AtlasData(input, planes, w, h, sizes, modes)
            } catch (e: EOFException) {
                input.close()
                throw IOException("Atlas map is cut short", e)
            } catch (e: IOException) {
                input.close()
                throw e
            }
        }

        /** Every possible sum of step×step samples (each -2048..2047 steps of 8 m) as a half float of the mean in km. */
        private fun halves(step: Int): ShortArray {
            val n = step * step
            return ShortArray(4096 * n) { toHalf((it - 2048 * n) * 0.008f / n) }
        }

        /** IEEE half float, rounded to nearest. Enough for ±16 km; below 2^-14 km (6 cm) counts as zero. */
        internal fun toHalf(v: Float): Short {
            val bits = v.toRawBits()
            val sign = (bits ushr 16) and 0x8000
            val rounded = (bits and 0x7FFFFFFF) + 0x1000
            if (rounded < 0x38800000) return sign.toShort()
            return (sign or ((rounded - 0x38000000) ushr 13)).toShort()
        }

        /**
         * How much to shrink the height map for a disc [diameter] px across: at least 1.5 samples for each pixel along
         * the equator, where the surface faces the viewer.
         */
        fun stepFor(diameter: Float, width: Int = 11520): Int {
            val need = 1.5f * Math.PI.toFloat() * diameter
            return when {
                width / 4 >= need -> 4
                width / 2 >= need -> 2
                else -> 1
            }
        }
    }
}
