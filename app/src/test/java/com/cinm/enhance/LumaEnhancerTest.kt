package com.cinm.enhance

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class LumaEnhancerTest {
    @Test
    fun sameSizeResizeReturnsIndependentCopy() {
        val input = byteArrayOf(0.toByte(), 64.toByte(), 128.toByte(), 255.toByte())
        val output = LumaEnhancer.resize(input, 2, 2, 2, 2)
        assertArrayEquals(input, output)
        assertTrue(input !== output)
    }

    @Test
    fun bothResamplersPreserveConstantFieldsInHorizontalFirstPath() {
        val input = ByteArray(8 * 6) { 117.toByte() }
        for (method in LumaResampling.values()) {
            val output = LumaEnhancer.resize(input, 8, 6, 13, 11, method)
            assertTrue(output.all { (it.toInt() and 0xff) == 117 })
        }
    }

    @Test
    fun bothResamplersPreserveConstantFieldsInVerticalFirstPath() {
        val input = ByteArray(6 * 8) { 93.toByte() }
        for (method in LumaResampling.values()) {
            val output = LumaEnhancer.resize(input, 6, 8, 11, 13, method)
            assertTrue(output.all { (it.toInt() and 0xff) == 93 })
        }
    }

    @Test
    fun resizeProducesRequestedDimensionsAndValidRange() {
        val input = ByteArray(5 * 4) { index -> (index * 13).toByte() }
        for (method in LumaResampling.values()) {
            val output = LumaEnhancer.resize(input, 5, 4, 9, 7, method)
            assertEquals(63, output.size)
            assertTrue(output.all { (it.toInt() and 0xff) in 0..255 })
        }
    }

    @Test
    fun sharpeningDoesNotChangeFlatImage() {
        val input = ByteArray(16 * 16) { 90.toByte() }
        assertArrayEquals(input, LumaEnhancer.sharpen(input, 16, 16))
    }

    @Test
    fun sharpeningEnhancesAnEdgeWithoutChangingItsFlatRegions() {
        val input = ByteArray(9 * 9) { index ->
            if (index % 9 < 4) 40.toByte() else 180.toByte()
        }
        val output = LumaEnhancer.sharpen(
            input, 9, 9, amount = 1.0, noiseSigma = 0.0, edgeThreshold = 0.0
        )
        assertEquals(40, output[4 * 9 + 2].toInt() and 0xff)
        assertEquals(180, output[4 * 9 + 6].toInt() and 0xff)
        assertTrue(output.any { (it.toInt() and 0xff) !in 40..180 })
    }

    @Test
    fun zeroSharpenAmountIsIdentity() {
        val input = ByteArray(7 * 7) { (it * 7).toByte() }
        assertArrayEquals(input, LumaEnhancer.sharpen(input, 7, 7, amount = 0.0))
    }

    @Test
    fun rejectsOutputBeyondPixelLimitBeforeAllocation() {
        expectFailure { LumaEnhancer.resize(byteArrayOf(42), 1, 1, 4097, 4097) }
    }

    @Test
    fun rejectsInvalidBuffersAndParameters() {
        expectFailure { LumaEnhancer.resize(ByteArray(4), 2, 2, 0, 2) }
        expectFailure { LumaEnhancer.resize(ByteArray(4), 2, 3, 4, 4) }
        expectFailure { LumaEnhancer.sharpen(ByteArray(4), 2, 2, amount = 2.0) }
        expectFailure { LumaEnhancer.sharpen(ByteArray(4), 2, 2, noiseSigma = -1.0) }
    }


    @Test
    fun downscalingCheckerboardSuppressesHighFrequencyPattern() {
        val input = ByteArray(64 * 64) { index ->
            val x = index % 64
            val y = index / 64
            if ((x + y) % 2 == 0) 0.toByte() else 255.toByte()
        }
        for (method in LumaResampling.values()) {
            val output = LumaEnhancer.resize(input, 64, 64, 8, 8, method)
            val mean = output.map { it.toInt() and 0xff }.average()
            assertTrue("$method mean=$mean", kotlin.math.abs(mean - 127.5) <= 1.0)
            assertTrue(output.all { (it.toInt() and 0xff) in 120..135 })
        }
    }

    @Test
    fun resizePreservesBlackAndWhiteConstantFieldsAtImageBoundaries() {
        for (value in listOf(0, 255)) {
            val input = ByteArray(17 * 13) { value.toByte() }
            for (method in LumaResampling.values()) {
                val enlarged = LumaEnhancer.resize(input, 17, 13, 29, 21, method)
                val reduced = LumaEnhancer.resize(input, 17, 13, 5, 3, method)
                assertTrue(enlarged.all { (it.toInt() and 0xff) == value })
                assertTrue(reduced.all { (it.toInt() and 0xff) == value })
            }
        }
    }

    @Test
    fun centeredImpulseRemainsApproximatelySymmetricAfterResize() {
        val input = ByteArray(9 * 9)
        input[4 * 9 + 4] = 255.toByte()
        for (method in LumaResampling.values()) {
            val output = LumaEnhancer.resize(input, 9, 9, 17, 17, method)
            for (y in 0 until 17) {
                for (x in 0 until 17) {
                    val value = output[y * 17 + x].toInt() and 0xff
                    val horizontal = output[y * 17 + (16 - x)].toInt() and 0xff
                    val vertical = output[(16 - y) * 17 + x].toInt() and 0xff
                    assertTrue("$method horizontal symmetry at ($x,$y)", kotlin.math.abs(value - horizontal) <= 1)
                    assertTrue("$method vertical symmetry at ($x,$y)", kotlin.math.abs(value - vertical) <= 1)
                }
            }
        }
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }
}
