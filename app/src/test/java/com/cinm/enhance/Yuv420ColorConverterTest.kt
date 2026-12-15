package com.cinm.enhance

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class Yuv420ColorConverterTest {
    private fun frame(width: Int, height: Int, y: Int, u: Int, v: Int) =
        DecodedYuv420Frame(
            width, height,
            ByteArray(width * height) { y.toByte() },
            ByteArray(((width + 1) / 2) * ((height + 1) / 2)) { u.toByte() },
            ByteArray(((width + 1) / 2) * ((height + 1) / 2)) { v.toByte() }
        )

    private fun convert(frame: DecodedYuv420Frame, spec: YuvColorSpec): List<ByteArray> {
        val rows = ArrayList<ByteArray>()
        Yuv420ColorConverter.convertRows(frame, spec) { _, rgb, width ->
            rows.add(rgb.copyOf(width * 3))
        }
        return rows
    }

    @Test
    fun neutralChromaProducesNeutralGrayInFullRange() {
        val rows = convert(
            frame(2, 2, 128, 128, 128),
            YuvColorSpec(YuvColorStandard.BT709, YuvColorRange.FULL)
        )
        assertArrayEquals(ByteArray(6) { 128.toByte() }, rows[0])
        assertArrayEquals(ByteArray(6) { 128.toByte() }, rows[1])
    }

    @Test
    fun limitedRangeBlackAndWhiteMapToRgbEndpoints() {
        val black = convert(
            frame(2, 2, 16, 128, 128),
            YuvColorSpec(YuvColorStandard.BT601, YuvColorRange.LIMITED)
        )
        val white = convert(
            frame(2, 2, 235, 128, 128),
            YuvColorSpec(YuvColorStandard.BT601, YuvColorRange.LIMITED)
        )
        assertArrayEquals(ByteArray(6), black[0])
        assertArrayEquals(ByteArray(6) { 255.toByte() }, white[0])
    }

    @Test
    fun chromaSubsamplingIsAppliedPerTwoByTwoBlock() {
        val f = DecodedYuv420Frame(
            2, 2, ByteArray(4) { 128.toByte() },
            byteArrayOf(255.toByte()), byteArrayOf(128.toByte())
        )
        val rows = convert(f, YuvColorSpec(YuvColorStandard.BT709, YuvColorRange.FULL))
        assertEquals(rows[0].toList(), rows[1].toList())
        assertEquals(rows[0].slice(0..2), rows[0].slice(3..5))
    }

    @Test
    fun supportsOddDimensionsAndReusesOneRowAtATime() {
        val f = frame(3, 3, 80, 128, 128)
        val rowArrays = ArrayList<ByteArray>()
        Yuv420ColorConverter.convertRows(
            f, YuvColorSpec(YuvColorStandard.BT2020, YuvColorRange.FULL)
        ) { _, rgb, width ->
            assertEquals(9, rgb.size)
            assertEquals(3, width)
            rowArrays.add(rgb)
        }
        assertEquals(3, rowArrays.size)
        assertEquals(true, rowArrays.all { it === rowArrays[0] })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPlaneSizeMismatch() {
        Yuv420ColorConverter.convertRows(
            DecodedYuv420Frame(2, 2, ByteArray(3), ByteArray(1), ByteArray(1)),
            YuvColorSpec(YuvColorStandard.BT709, YuvColorRange.FULL)
        ) { _, _, _ -> }
    }
}
