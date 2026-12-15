package com.cinm.enhance

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class Yuv420FrameProcessorTest {
    @Test
    fun processesLumaAndPreservesIndependentChromaAndTimingAtSameSize() {
        val y = ByteArray(15) { (it * 9).toByte() }
        val u = listOf(10, 20, 30, 40, 50, 60).map { it.toByte() }.toByteArray()
        val v = listOf(70, 80, 90, 100, 110, 120).map { it.toByte() }.toByteArray()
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

    @Test
    fun resizesLumaAndOddSizedChromaTogether() {
        val input = DecodedYuv420Frame(
            width = 5,
            height = 3,
            y = ByteArray(15) { (it * 10).toByte() },
            u = byteArrayOf(0, 40, 80, 120, 160, 200).map { it.toByte() }.toByteArray(),
            v = byteArrayOf(200, 160, 120, 80, 40, 0).map { it.toByte() }.toByteArray()
        )
        val result = Yuv420FrameProcessor.process(
            4, 123_000L, input, LumaProcessingConfig(7, 5)
        )

        assertEquals(7, result.frame.width)
        assertEquals(5, result.frame.height)
        assertEquals(35, result.frame.y.size)
        assertEquals(12, result.frame.u.size)
        assertEquals(12, result.frame.v.size)
        assertEquals(4, result.index)
        assertEquals(123_000L, result.presentationTimeUs)
        assertEquals(0, result.frame.u.first().toInt() and 0xff)
        assertEquals(200, result.frame.u.last().toInt() and 0xff)
    }

    @Test
    fun downsamplesChromaUsingUnsignedBilinearValues() {
        val result = Yuv420ChromaResampler.resize(
            source = byteArrayOf(0, 100.toByte(), 200.toByte(), 255.toByte()),
            sourceLumaWidth = 4,
            sourceLumaHeight = 4,
            targetLumaWidth = 2,
            targetLumaHeight = 2
        )
        assertEquals(1, result.size)
        assertEquals(139, result[0].toInt() and 0xff)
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
