package com.cinm.enhance

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class LumaPlaneSamplerTest {
    @Test
    fun readsRowsWithPaddingBetweenThem() {
        val buffer = ByteBuffer.allocate(12)
        val rows = listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9))
        for (y in rows.indices) {
            for (x in rows[y].indices) buffer.put(y * 4 + x, rows[y][x].toByte())
        }

        val result = LumaPlaneSampler.sample(
            buffer, rowStride = 4, pixelStride = 1,
            cropLeft = 0, cropTop = 0, cropWidth = 3, cropHeight = 3,
            maxWidth = 3, maxHeight = 3
        )

        assertEquals(3, result.width)
        assertEquals(3, result.height)
        assertArrayEquals(byteArrayOf(1,2,3,4,5,6,7,8,9), result.pixels)
    }

    @Test
    fun respectsNonUnitPixelStride() {
        val buffer = ByteBuffer.allocate(18)
        val values = listOf(10, 20, 30, 40, 50, 60, 70, 80, 90)
        for (y in 0 until 3) {
            for (x in 0 until 3) buffer.put(y * 6 + x * 2, values[y * 3 + x].toByte())
        }

        val result = LumaPlaneSampler.sample(
            buffer, rowStride = 6, pixelStride = 2,
            cropLeft = 0, cropTop = 0, cropWidth = 3, cropHeight = 3,
            maxWidth = 3, maxHeight = 3
        )

        assertArrayEquals(values.map { it.toByte() }.toByteArray(), result.pixels)
    }

    @Test
    fun appliesCropOriginBeforeStrideAddressing() {
        val buffer = ByteBuffer.allocate(40)
        for (y in 0 until 5) {
            for (x in 0 until 8) buffer.put(y * 8 + x, (y * 10 + x).toByte())
        }

        val result = LumaPlaneSampler.sample(
            buffer, rowStride = 8, pixelStride = 1,
            cropLeft = 2, cropTop = 1, cropWidth = 3, cropHeight = 3,
            maxWidth = 3, maxHeight = 3
        )

        assertArrayEquals(
            byteArrayOf(12,13,14,22,23,24,32,33,34),
            result.pixels
        )
    }

    @Test
    fun downsamplesToConfiguredMaximumDimensions() {
        val buffer = ByteBuffer.allocate(320 * 180)
        val result = LumaPlaneSampler.sample(
            buffer, rowStride = 320, pixelStride = 1,
            cropLeft = 0, cropTop = 0, cropWidth = 320, cropHeight = 180
        )
        assertEquals(160, result.width)
        assertEquals(90, result.height)
        assertEquals(160 * 90, result.pixels.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPlaneBufferTooSmallForRequestedCrop() {
        LumaPlaneSampler.sample(
            ByteBuffer.allocate(8), rowStride = 4, pixelStride = 1,
            cropLeft = 0, cropTop = 0, cropWidth = 4, cropHeight = 3,
            maxWidth = 4, maxHeight = 3
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidStride() {
        LumaPlaneSampler.sample(
            ByteBuffer.allocate(16), rowStride = 0, pixelStride = 1,
            cropLeft = 0, cropTop = 0, cropWidth = 3, cropHeight = 3
        )
    }

    @Test
    fun copiesFullResolutionWhenMaximumMatchesCrop() {
        val values = ByteArray(5 * 4) { (it * 7).toByte() }
        val result = LumaPlaneSampler.sample(
            ByteBuffer.wrap(values), rowStride = 5, pixelStride = 1,
            cropLeft = 0, cropTop = 0, cropWidth = 5, cropHeight = 4,
            maxWidth = 5, maxHeight = 4
        )
        assertEquals(5, result.width)
        assertEquals(4, result.height)
        assertArrayEquals(values, result.pixels)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedFullResolutionPlaneBeforeAllocation() {
        LumaPlaneSampler.sample(
            ByteBuffer.allocate(0), rowStride = 8192, pixelStride = 1,
            cropLeft = 0, cropTop = 0, cropWidth = 4097, cropHeight = 4097,
            maxWidth = 4097, maxHeight = 4097
        )
    }

}
