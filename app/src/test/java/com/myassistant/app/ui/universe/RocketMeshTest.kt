package com.myassistant.app.ui.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.ByteOrder
import kotlin.math.sqrt

class RocketMeshTest {
    private fun bytes(vehicle: OrbitVehicle) = File("src/main/assets/orbit/${vehicle.id}.nvr").readBytes()
    private val rockets = OrbitVehicle.entries.filter { it.mesh }

    @Test fun onlyTheRedRocketsAreMeshes() = assertEquals(listOf(OrbitVehicle.Rahhal, OrbitVehicle.Shaheen), rockets)

    @Test fun bothModelsAreCompleteAndLightEnough() {
        for (r in rockets) {
            val m = RocketMesh.read(bytes(r))
            assertTrue(m.indices / 3 in 8_000..12_000)
            assertEquals(m.vertices * RocketMesh.VERTEX, m.vertexData().remaining())
            assertEquals(m.indices * 2, m.indexData().remaining())
            assertEquals(ByteOrder.LITTLE_ENDIAN, m.vertexData().order())
            assertTrue("a clear red", (0 until RocketMeshShaders.MATERIALS).any { m.paint[it * 4] > 0.7f && m.paint[it * 4 + 1] < 0.01f })
        }
    }

    @Test fun everyAttitudeFitsInThePicture() {
        for (r in rockets) {
            val m = RocketMesh.read(bytes(r))
            val v = m.vertexData()
            var far = 0f
            for (i in 0 until m.vertices) {
                var sum = 0f
                for (a in 0 until 3) { val c = v.getShort(i * RocketMesh.VERTEX + a * 2) / 32767f * m.scale; sum += c * c }
                far = maxOf(far, sqrt(sum))
            }
            assertTrue("${r.id} reaches $far", far < RocketMeshRenderer.REACH - 0.02f)
        }
    }

    @Test fun oneFlameForRahhalAndTwoForShaheen() {
        val one = RocketMesh.read(bytes(OrbitVehicle.Rahhal)).nozzle
        val two = RocketMesh.read(bytes(OrbitVehicle.Shaheen)).nozzle
        assertEquals(0f, one[0], 0f)
        assertTrue(two[0] > 0.1f)
        assertTrue(one[1] < -0.4f && two[1] < -0.4f)
    }

    @Test fun aDamagedOrShortFileIsRefused() {
        val good = bytes(OrbitVehicle.Rahhal)
        for (at in listOf(0, 5, 9, 30, 40, 5_000, good.size - 1)) {
            val bad = good.copyOf().also { it[at] = (it[at] + 1).toByte() }
            assertThrows("byte $at", IOException::class.java) { RocketMesh.read(bad) }
        }
        for (size in listOf(0, 31, 100, good.size - 2)) assertThrows(IOException::class.java) { RocketMesh.read(good.copyOf(size)) }
    }

    @Test fun theSmallerCopiesFillTheirColumnWithoutTouching() {
        val side = 512
        var top = 0
        for (level in 1 until RocketMeshRenderer.LEVELS) {
            assertEquals(top, RocketMeshRenderer.levelBottom(side, level))
            top += side shr level
        }
        assertTrue(top <= side)
    }
}
