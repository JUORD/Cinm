package com.cinm.enhance

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Yuv420ImagePlaneWriterTest {

    private fun frame() = DecodedYuv420Frame(
        width = 3,
        height = 3,
        y = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9),
        u = byteArrayOf(10, 11, 12, 13),
        v = byteArrayOf(20, 21, 22, 23)
    )

    @Test
    fun writesIndependentPlanesWithDifferentRowAndPixelStrides() {
        val y = ByteBuffer.allocate(16)
        // U starts at offset 2 and its last active sample is at offset 8.
        val u = ByteBuffer.allocate(9)
        val v = ByteBuffer.allocate(8)
        y.position(1)
        u.position(2)
        v.position(1)

        val count = Yuv420ImagePlaneWriter.write(
            frame(),
            EncoderImagePlane(y, rowStride = 4, pixelStride = 1),
            EncoderImagePlane(u, rowStride = 4, pixelStride = 2),
            EncoderImagePlane(v, rowStride = 4, pixelStride = 2)
        )

        assertEquals(17, count)
        assertEquals(listOf(1, 2, 3, 0, 4, 5, 6, 0, 7, 8, 9),
            (1..11).map { y.get(it).toInt() and 0xff })
        assertEquals(listOf(10, 0, 11, 0, 12, 0, 13),
            (2..8).map { u.get(it).toInt() and 0xff })
        assertEquals(listOf(20, 0, 21, 0, 22, 0, 23),
            (1..7).map { v.get(it).toInt() and 0xff })
        assertEquals(1, y.position())
        assertEquals(2, u.position())
        assertEquals(1, v.position())
    }

    @Test
    fun supportsOddDimensionsAndContiguousPlanes() {
        val y = ByteBuffer.allocate(9)
        val u = ByteBuffer.allocate(4)
        val v = ByteBuffer.allocate(4)
        Yuv420ImagePlaneWriter.write(
            frame(),
            EncoderImagePlane(y, 3, 1),
            EncoderImagePlane(u, 2, 1),
            EncoderImagePlane(v, 2, 1)
        )
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9),
            (0 until 9).map { y.get(it).toInt() and 0xff })
        assertEquals(listOf(10, 11, 12, 13),
            (0 until 4).map { u.get(it).toInt() and 0xff })
    }

    @Test
    fun validatesAllPlaneCapacitiesBeforeWritingAnyPlane() {
        val y = ByteBuffer.allocate(9)
        val u = ByteBuffer.allocate(3)
        val v = ByteBuffer.allocate(4)
        assertThrows(IllegalArgumentException::class.java) {
            Yuv420ImagePlaneWriter.write(
                frame(),
                EncoderImagePlane(y, 3, 1),
                EncoderImagePlane(u, 2, 1),
                EncoderImagePlane(v, 2, 1)
            )
        }
        assertEquals(0, y.get(0).toInt())
    }

    @Test
    fun rejectsReadOnlyPlanesAndInvalidStrides() {
        assertThrows(IllegalArgumentException::class.java) {
            Yuv420ImagePlaneWriter.write(
                frame(),
                EncoderImagePlane(ByteBuffer.allocate(9).asReadOnlyBuffer(), 3, 1),
                EncoderImagePlane(ByteBuffer.allocate(4), 2, 1),
                EncoderImagePlane(ByteBuffer.allocate(4), 2, 1)
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            Yuv420ImagePlaneWriter.write(
                frame(),
                EncoderImagePlane(ByteBuffer.allocate(9), 2, 1),
                EncoderImagePlane(ByteBuffer.allocate(4), 2, 1),
                EncoderImagePlane(ByteBuffer.allocate(4), 2, 1)
            )
        }
    }
}
