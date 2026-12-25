package com.myassistant.app.ui.universe

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater

class AtlasDataTest {
    private val w = 128
    private val h = 128

    private fun height(x: Int, y: Int) = ((x * 37 + y * 91) % 4096) - 2048

    private fun zip(b: ByteArray): ByteArray {
        val d = Deflater(); d.setInput(b); d.finish()
        val out = ByteArrayOutputStream(); val buf = ByteArray(4096)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return out.toByteArray()
    }

    private fun file(planes: Int, blocks: List<Pair<ByteArray, Int>>): ByteArray {
        val out = ByteBuffer.allocate(32 + 16 * blocks.size + blocks.sumOf { it.first.size }).order(ByteOrder.LITTLE_ENDIAN)
        out.put("ATL1".toByteArray())
        for (v in intArrayOf(planes, w, h, 64, blocks.size, 16, 8)) out.putInt(v)
        var at = 32 + 16 * blocks.size
        for ((data, mode) in blocks) { out.putInt(at); out.putInt(data.size); out.putInt(mode); out.putInt(0); at += data.size }
        for ((data, _) in blocks) out.put(data)
        return out.array()
    }

    /** Block 0 has differences along rows only, block 1 down the columns too. */
    private fun heights() = file(2, List(h / 64) { b ->
        val raw = ByteArray(2 * 64 * w)
        val above = IntArray(w)
        for (y in 0 until 64) for (x in 0 until w) {
            val d = height(x, b * 64 + y) - if (x == 0) 0 else height(x - 1, b * 64 + y)
            val v = if (b == 1) d - above[x] else d
            above[x] = d
            val z = (v shl 1) xor (v shr 31)
            raw[y * w + x] = z.toByte()
            raw[(64 + y) * w + x] = (z shr 8).toByte()
        }
        zip(raw) to b
    })

    private fun decode(bytes: ByteArray, step: Int): List<ByteBuffer> = AtlasData.open(bytes.inputStream()).use { data ->
        data.Decoder(step).use { d ->
            List(data.blocks) { ByteBuffer.allocate(d.bytes).also { out -> d.decode(data.read()!!, out) } }
                .also { assertNull(data.read()) }
        }
    }

    private fun value(half: Short): Float {
        val b = half.toInt() and 0xFFFF
        val m = if (b and 0x7C00 == 0) 0f else Math.scalb(1f + (b and 1023) / 1024f, (b shr 10 and 31) - 15)
        return if (b and 0x8000 != 0) -m else m
    }

    @Test fun everyHeightComesBackInBothEncodings() {
        decode(heights(), 1).forEachIndexed { b, out ->
            for (y in 0 until 64) for (x in 0 until w) {
                val want = height(x, b * 64 + y) * 0.008f
                assertEquals(want, value(out.getShort()), 0.0005f + Math.abs(want) / 2000f)
            }
        }
    }

    @Test fun smallerLevelsAreMeansOfTheSourceSamples() {
        for (step in intArrayOf(2, 4)) decode(heights(), step).forEachIndexed { b, out ->
            for (y in 0 until 64 / step) for (x in 0 until w / step) {
                var sum = 0
                for (j in 0 until step) for (i in 0 until step) sum += height(x * step + i, b * 64 + y * step + j)
                val want = sum * 0.008f / (step * step)
                assertEquals(want, value(out.getShort()), 0.0005f + Math.abs(want) / 2000f)
            }
        }
    }

    @Test fun reflectanceComesBackExactly() {
        val want = ByteArray(64 * w) { (it * 7 + it / w * 31).toByte() }
        val diff = ByteArray(want.size) { (want[it] - if (it % w == 0) 0 else want[it - 1]).toByte() }
        val out = decode(file(1, listOf(zip(diff) to 1, zip(want) to 0)), 1)
        for (o in out) assertArrayEquals(want, o.array())
    }

    @Test fun damagedFilesFailInsteadOfDrawingNonsense() {
        val good = heights()
        for (at in intArrayOf(0, 4, 8, 20, 32, 40, good.size - 1, good.size - 200)) {
            val bad = good.copyOf().also { it[at] = (it[at].toInt() xor 127).toByte() }
            assertThrows("byte $at", Exception::class.java) { decode(bad, 1) }
        }
        assertThrows(IOException::class.java) { decode(good.copyOf(good.size - 1), 1) }
    }

    @Test(timeout = 10_000) fun closingWaitsForAReaderAndThenEndsTheMap() {
        val inside = java.util.concurrent.atomic.AtomicBoolean(false)
        val overlapped = java.util.concurrent.atomic.AtomicBoolean(false)
        val started = java.util.concurrent.CountDownLatch(1)
        val slow = object : java.io.ByteArrayInputStream(heights()) {
            var armed = false
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (armed) { inside.set(true); started.countDown(); Thread.sleep(80); inside.set(false) }
                return super.read(b, off, len.coerceAtMost(600))
            }
            override fun close() { if (inside.get()) overlapped.set(true) }
        }
        val data = AtlasData.open(slow, buffer = 1) // so a block comes straight from the slow stream
        slow.armed = true
        val reader = Thread { data.read() }.apply { start() }
        started.await()
        data.close()
        reader.join()
        org.junit.Assert.assertFalse(overlapped.get())
        assertNull(data.read())
    }

    @Test fun detailFollowsTheSizeOnScreen() {
        assertEquals(4, AtlasData.stepFor(518f))
        assertEquals(2, AtlasData.stepFor(1100f))
        assertEquals(1, AtlasData.stepFor(3792f))
    }
}
