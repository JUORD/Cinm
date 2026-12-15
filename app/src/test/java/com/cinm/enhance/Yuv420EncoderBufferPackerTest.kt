package com.cinm.enhance

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Yuv420EncoderBufferPackerTest {

    private fun frame() = DecodedYuv420Frame(
        width = 3,
        height = 3,
        y = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9),
        u = byteArrayOf(10, 11, 12, 13),
        v = byteArrayOf(20, 21, 22, 23)
    )

    @Test
    fun packsPlanarWithExplicitPaddedRowsAndSliceHeight() {
        val output = ByteBuffer.allocate(24)
        val layout = Yuv420EncoderBufferLayout(
            yStride = 4,
            sliceHeight = 4,
            chromaStride = 2,
            chromaLayout = EncoderChromaLayout.PLANAR_U_THEN_V
        )

        val written = Yuv420EncoderBufferPacker.pack(frame(), layout, output)

        assertEquals(24, written)
        assertEquals(
            listOf(1, 2, 3, 0, 4, 5, 6, 0, 7, 8, 9, 0, 0, 0, 0, 0,
                10, 11, 12, 13, 20, 21, 22, 23),
            (0 until written).map { output.get(it).toInt() and 0xff }
        )
    }

    @Test
    fun packsInterleavedUvAndVuForOddFrameDimensions() {
        val uv = ByteBuffer.allocate(18)
        uv.position(1)
        val layoutUv = Yuv420EncoderBufferLayout(
            yStride = 3,
            sliceHeight = 3,
            chromaStride = 4,
            chromaLayout = EncoderChromaLayout.INTERLEAVED_UV
        )
        assertEquals(17, Yuv420EncoderBufferPacker.pack(frame(), layoutUv, uv))
        assertEquals(
            listOf(10, 20, 11, 21, 12, 22, 13, 23),
            (10 until 18).map { uv.get(it).toInt() and 0xff }
        )
        assertEquals(1, uv.position())

        val vu = ByteBuffer.allocate(17)
        val layoutVu = layoutUv.copy(chromaLayout = EncoderChromaLayout.INTERLEAVED_VU)
        Yuv420EncoderBufferPacker.pack(frame(), layoutVu, vu)
        assertEquals(
            listOf(20, 10, 21, 11, 22, 12, 23, 13),
            (9 until 17).map { vu.get(it).toInt() and 0xff }
        )
    }

    @Test
    fun rejectsInsufficientDestinationCapacity() {
        val layout = Yuv420EncoderBufferLayout(
            yStride = 3,
            sliceHeight = 3,
            chromaStride = 4,
            chromaLayout = EncoderChromaLayout.INTERLEAVED_UV
        )
        assertThrows(IllegalArgumentException::class.java) {
            Yuv420EncoderBufferPacker.pack(frame(), layout, ByteBuffer.allocate(16))
        }
    }

    @Test
    fun rejectsInvalidStrideAndPlaneSizes() {
        assertThrows(IllegalArgumentException::class.java) {
            Yuv420EncoderBufferPacker.pack(
                frame(),
                Yuv420EncoderBufferLayout(2, 3, 2, EncoderChromaLayout.PLANAR_U_THEN_V),
                ByteBuffer.allocate(32)
            )
        }
        val malformed = frame().copy(u = byteArrayOf(1))
        assertThrows(IllegalArgumentException::class.java) {
            Yuv420EncoderBufferPacker.pack(
                malformed,
                Yuv420EncoderBufferLayout(3, 3, 2, EncoderChromaLayout.PLANAR_U_THEN_V),
                ByteBuffer.allocate(32)
            )
        }
    }
}
