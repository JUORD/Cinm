package com.cinm.enhance

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LumaFrameProcessorTest {
    @Test
    fun sameSizeProcessingReturnsIndependentFrameAndPreservesMetadata() {
        val input = ByteArray(12) { (it * 11).toByte() }
        val frame = DecodedLumaFrame(7, 123_456L, 4, 3, input)
        val result = LumaFrameProcessor.process(
            frame, LumaProcessingConfig(targetWidth = 4, targetHeight = 3)
        )
        assertEquals(7, result.index)
        assertEquals(123_456L, result.presentationTimeUs)
        assertEquals(4, result.width)
        assertEquals(3, result.height)
        assertNotSame(input, result.pixels)
        assertArrayEquals(input, result.pixels)
    }

    @Test
    fun resizesFrameUsingBoundedTiledPath() {
        val input = ByteArray(32 * 24) { index -> (index * 13).toByte() }
        val frame = DecodedLumaFrame(0, 0L, 32, 24, input)
        val result = LumaFrameProcessor.process(
            frame,
            LumaProcessingConfig(
                targetWidth = 20, targetHeight = 16,
                maxScratchElements = 4096L
            )
        )
        assertEquals(20, result.width)
        assertEquals(16, result.height)
        assertEquals(320, result.pixels.size)
        assertTrue(result.pixels.any { it.toInt() != 0 })
    }

    @Test
    fun optionalSharpeningDoesNotChangeFrameMetadataOrDimensions() {
        val input = ByteArray(9 * 9) { index ->
            val x = index % 9
            if (x < 4) 40.toByte() else 180.toByte()
        }
        val frame = DecodedLumaFrame(3, 9000L, 9, 9, input)
        val plain = LumaFrameProcessor.process(
            frame, LumaProcessingConfig(9, 9)
        )
        val sharpened = LumaFrameProcessor.process(
            frame, LumaProcessingConfig(9, 9, sharpenAmount = 0.8)
        )
        assertEquals(3, sharpened.index)
        assertEquals(9000L, sharpened.presentationTimeUs)
        assertEquals(9, sharpened.width)
        assertEquals(9, sharpened.height)
        assertTrue(!plain.pixels.contentEquals(sharpened.pixels))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMismatchedFrameBuffer() {
        LumaFrameProcessor.process(
            DecodedLumaFrame(0, 0L, 4, 4, ByteArray(8)),
            LumaProcessingConfig(4, 4)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedTargetBeforeAllocation() {
        LumaFrameProcessor.process(
            DecodedLumaFrame(0, 0L, 2, 2, ByteArray(4)),
            LumaProcessingConfig(4097, 4097)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidScratchBudget() {
        LumaFrameProcessor.process(
            DecodedLumaFrame(0, 0L, 2, 2, ByteArray(4)),
            LumaProcessingConfig(2, 2, maxScratchElements = 0L)
        )
    }
}
