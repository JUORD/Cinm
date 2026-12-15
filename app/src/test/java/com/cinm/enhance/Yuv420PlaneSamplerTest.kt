package com.cinm.enhance

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class Yuv420PlaneSamplerTest {
    private fun sample(
        y: ByteBuffer, yRow: Int, yPixel: Int,
        u: ByteBuffer, uRow: Int, uPixel: Int,
        v: ByteBuffer, vRow: Int, vPixel: Int,
        left: Int = 0, top: Int = 0, width: Int = 4, height: Int = 4
    ) = Yuv420PlaneSampler.sample(
        y, yRow, yPixel, u, uRow, uPixel, v, vRow, vPixel,
        left, top, width, height
    )

    @Test
    fun copiesPaddedPlanarYuv420Planes() {
        val y = ByteBuffer.allocate(24)
        val u = ByteBuffer.allocate(8)
        val v = ByteBuffer.allocate(8)
        for (row in 0..3) for (col in 0..3) y.put(row * 6 + col, (row * 4 + col).toByte())
        for (row in 0..1) for (col in 0..1) {
            u.put(row * 4 + col, (50 + row * 2 + col).toByte())
            v.put(row * 4 + col, (90 + row * 2 + col).toByte())
        }

        val result = sample(y, 6, 1, u, 4, 1, v, 4, 1)

        assertEquals(4, result.width)
        assertEquals(4, result.height)
        assertArrayEquals(ByteArray(16) { it.toByte() }, result.y)
        assertArrayEquals(byteArrayOf(50, 51, 52, 53), result.u)
        assertArrayEquals(byteArrayOf(90, 91, 92, 93), result.v)
    }

    @Test
    fun copiesInterleavedChromaUsingPixelStrideTwoAndBufferPositions() {
        val y = ByteBuffer.allocate(16)
        val uv = ByteBuffer.allocate(8)
        for (i in 0 until 4) {
            uv.put(i * 2, (10 + i).toByte())
            uv.put(i * 2 + 1, (20 + i).toByte())
        }
        val uPlane = uv.duplicate().apply { position(0) }
        val vPlane = uv.duplicate().apply { position(1) }

        val result = sample(y, 4, 1, uPlane, 4, 2, vPlane, 4, 2)

        assertArrayEquals(byteArrayOf(10, 11, 12, 13), result.u)
        assertArrayEquals(byteArrayOf(20, 21, 22, 23), result.v)
    }

    @Test
    fun appliesEvenCropOriginToLumaAndChroma() {
        val y = ByteBuffer.allocate(64)
        val u = ByteBuffer.allocate(16)
        val v = ByteBuffer.allocate(16)
        for (row in 0 until 8) for (col in 0 until 8) y.put(row * 8 + col, (row * 8 + col).toByte())
        for (row in 0 until 4) for (col in 0 until 4) {
            u.put(row * 4 + col, (40 + row * 4 + col).toByte())
            v.put(row * 4 + col, (80 + row * 4 + col).toByte())
        }

        val result = sample(y, 8, 1, u, 4, 1, v, 4, 1, 2, 2, 4, 4)

        assertArrayEquals(byteArrayOf(18,19,20,21,26,27,28,29,34,35,36,37,42,43,44,45), result.y)
        assertArrayEquals(byteArrayOf(45,46,49,50), result.u)
        assertArrayEquals(byteArrayOf(85,86,89,90), result.v)
    }

    @Test
    fun oddFrameDimensionsUseCeilingChromaDimensions() {
        val result = sample(
            ByteBuffer.allocate(15), 5, 1,
            ByteBuffer.allocate(6), 3, 1,
            ByteBuffer.allocate(6), 3, 1,
            width = 5, height = 3
        )
        assertEquals(5, result.width)
        assertEquals(3, result.height)
        assertEquals(15, result.y.size)
        assertEquals(6, result.u.size)
        assertEquals(6, result.v.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOddChromaCropOrigin() {
        sample(
            ByteBuffer.allocate(64), 8, 1,
            ByteBuffer.allocate(16), 4, 1,
            ByteBuffer.allocate(16), 4, 1,
            left = 1, width = 4, height = 4
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTruncatedChromaPlane() {
        sample(
            ByteBuffer.allocate(16), 4, 1,
            ByteBuffer.allocate(3), 2, 1,
            ByteBuffer.allocate(4), 2, 1
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedFrameBeforePlaneAllocation() {
        Yuv420PlaneSampler.sample(
            ByteBuffer.allocate(0), 8192, 1,
            ByteBuffer.allocate(0), 4096, 1,
            ByteBuffer.allocate(0), 4096, 1,
            0, 0, 4097, 4097
        )
    }
}
