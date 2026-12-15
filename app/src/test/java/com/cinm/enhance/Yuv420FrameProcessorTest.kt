package com.cinm.enhance

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class Yuv420FrameProcessorTest {
    @Test
    fun processesLumaAndPreservesIndependentChromaAndTiming() {
        val y = ByteArray(15) { (it * 9).toByte() }
        val u = byteArrayOf(10, 20, 30, 40, 50, 60)
        val v = byteArrayOf(70, 80, 90, 100, 110, 120)
        val input = DecodedYuv420Frame(5, 3, y, u, v)

        val result = Yuv420FrameProcessor.process(
            index = 8,
            presentationTimeUs = 267_000L,
            frame = input,
            config = LumaProcessingConfig(5, 3, sharpenAmount = 0.6)
        )

        assertEquals(8, result.index)
        assertEquals(267_000L, result.presentationTimeUs)
        assertEquals(5, result.frame.width)
        assertEquals(3, result.frame.height)
        assertEquals(15, result.frame.y.size)
        assertArrayEquals(u, result.frame.u)
        assertArrayEquals(v, result.frame.v)
        assertNotSame(y, result.frame.y)
        assertNotSame(u, result.frame.u)
        assertNotSame(v, result.frame.v)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDimensionChangeUntilChromaResamplingExists() {
        Yuv420FrameProcessor.process(
            0, 0L,
            DecodedYuv420Frame(4, 4, ByteArray(16), ByteArray(4), ByteArray(4)),
            LumaProcessingConfig(8, 8)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsIncorrectChromaPlaneSize() {
        Yuv420FrameProcessor.process(
            0, 0L,
            DecodedYuv420Frame(5, 3, ByteArray(15), ByteArray(4), ByteArray(6)),
            LumaProcessingConfig(5, 3)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsIncorrectLumaPlaneSize() {
        Yuv420FrameProcessor.process(
            0, 0L,
            DecodedYuv420Frame(4, 4, ByteArray(8), ByteArray(4), ByteArray(4)),
            LumaProcessingConfig(4, 4)
        )
    }
}
