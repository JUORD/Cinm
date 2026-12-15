package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DirectionalRichardsonLucyTest {
    private val width = 64
    private val height = 64

    private fun sharpEdge(): ByteArray = ByteArray(width * height) { index ->
        if (index % width >= width / 2) 220.toByte() else 30.toByte()
    }

    private fun horizontalBoxBlur(input: ByteArray, radius: Int): ByteArray =
        ByteArray(input.size) { index ->
            val x = index % width
            val y = index / width
            var sum = 0
            var count = 0
            for (offset in -radius..radius) {
                val sx = (x + offset).coerceIn(0, width - 1)
                sum += input[y * width + sx].toInt() and 0xff
                count++
            }
            (sum / count).toByte()
        }

    private fun meanAbsoluteError(a: ByteArray, b: ByteArray): Double {
        var sum = 0.0
        var count = 0
        for (y in 8 until height - 8) {
            for (x in 8 until width - 8) {
                val index = y * width + x
                sum += abs((a[index].toInt() and 0xff) - (b[index].toInt() and 0xff))
                count++
            }
        }
        return sum / count
    }

    @Test
    fun horizontalRichardsonLucyImprovesSyntheticEdgeError() {
        val reference = sharpEdge()
        val blurred = horizontalBoxBlur(reference, 4)
        val restored = DirectionalRichardsonLucy.restore(
            blurred, width, height, 0.0, 9.0, iterations = 8
        )
        assertTrue(
            "Restoration should reduce synthetic edge MAE",
            meanAbsoluteError(restored, reference) < meanAbsoluteError(blurred, reference)
        )
    }

    @Test
    fun invalidBufferDimensionsAreRejected() {
        try {
            DirectionalRichardsonLucy.restore(ByteArray(20), 8, 8, 0.0, 5.0)
        } catch (_: IllegalArgumentException) {
            return
        }
        throw AssertionError("Expected invalid buffer dimensions to be rejected")
    }

    @Test
    fun outputRemainsInUnsignedByteRange() {
        val restored = DirectionalRichardsonLucy.restore(
            horizontalBoxBlur(sharpEdge(), 3), width, height, 0.0, 7.0
        )
        assertEquals(width * height, restored.size)
        assertTrue(restored.all { (it.toInt() and 0xff) in 0..255 })
    }
}
