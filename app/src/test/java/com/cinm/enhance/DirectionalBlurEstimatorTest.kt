package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

class DirectionalBlurEstimatorTest {

    private fun syntheticCrossEdges(width: Int = 96, height: Int = 96): ByteArray {
        return ByteArray(width * height) { index ->
            val x = index % width
            val y = index / width
            val right = x >= width / 2
            val bottom = y >= height / 2
            if (right xor bottom) 220.toByte() else 30.toByte()
        }
    }

    private fun blur(
        input: ByteArray,
        width: Int,
        height: Int,
        horizontalRadius: Int,
        verticalRadius: Int
    ): ByteArray {
        val output = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sum = 0.0
                var weightSum = 0.0
                for (dy in -verticalRadius..verticalRadius) {
                    for (dx in -horizontalRadius..horizontalRadius) {
                        val sx = (x + dx).coerceIn(0, width - 1)
                        val sy = (y + dy).coerceIn(0, height - 1)
                        val weight = exp(
                            -(dx * dx / 2.0 + dy * dy / 2.0) /
                                maxOf(1.0, (horizontalRadius + verticalRadius).toDouble())
                        )
                        sum += (input[sy * width + sx].toInt() and 0xff) * weight
                        weightSum += weight
                    }
                }
                output[y * width + x] = (sum / weightSum).toInt().toByte()
            }
        }
        return output
    }


    private fun horizontalBoxBlur(input: ByteArray, width: Int, height: Int, radius: Int): ByteArray {
        return ByteArray(width * height) { index ->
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
    }


    private fun verticalBoxBlur(input: ByteArray, width: Int, height: Int, radius: Int): ByteArray {
        return ByteArray(width * height) { index ->
            val x = index % width
            val y = index / width
            var sum = 0
            var count = 0
            for (offset in -radius..radius) {
                val sy = (y + offset).coerceIn(0, height - 1)
                sum += input[sy * width + x].toInt() and 0xff
                count++
            }
            (sum / count).toByte()
        }
    }


    private fun syntheticDiagonalCross(width: Int = 96, height: Int = 96): ByteArray {
        return ByteArray(width * height) { index ->
            val x = index % width
            val y = index / width
            val first = x + y >= width
            val second = x - y >= 0
            if (first xor second) 220.toByte() else 30.toByte()
        }
    }

    private fun diagonalBoxBlur(
        input: ByteArray,
        width: Int,
        height: Int,
        radius: Int
    ): ByteArray {
        return ByteArray(width * height) { index ->
            val x = index % width
            val y = index / width
            var sum = 0
            var count = 0
            for (offset in -radius..radius) {
                val sx = (x + offset).coerceIn(0, width - 1)
                val sy = (y + offset).coerceIn(0, height - 1)
                sum += input[sy * width + sx].toInt() and 0xff
                count++
            }
            (sum / count).toByte()
        }
    }

    @Test
    fun sharpCrossEdgesProvideEnoughDirectionalEvidence() {
        val result = DirectionalBlurEstimator.analyze(
            syntheticCrossEdges(), 96, 96
        )
        assertTrue(result.dominantEdgeSamples > 0)
        assertTrue(result.orthogonalEdgeSamples > 0)
        assertNotNull(result.dominantSpreadPixels)
        assertNotNull(result.orthogonalSpreadPixels)
    }

    @Test
    fun rejectsInvalidBufferDimensions() {
        try {
            DirectionalBlurEstimator.analyze(ByteArray(20), 8, 8)
        } catch (_: IllegalArgumentException) {
            return
        }
        throw AssertionError("Expected invalid dimensions to be rejected")
    }
    @Test
    fun detectsHorizontalDirectionalEdgeSpreadInSyntheticCross() {
        val sharp = syntheticCrossEdges()
        val blurred = horizontalBoxBlur(sharp, 96, 96, 5)
        val result = DirectionalBlurEstimator.analyze(blurred, 96, 96)

        assertEquals(
            BlurKernelClass.DIRECTIONAL_MOTION_CANDIDATE,
            result.classification
        )
        assertEquals(0.0, result.directionDegrees!!, 0.1)
        assertTrue(result.estimatedLengthPixels!! > 0.75)
    }

    @Test
    fun detectsVerticalDirectionalEdgeSpreadInSyntheticCross() {
        val sharp = syntheticCrossEdges()
        val blurred = verticalBoxBlur(sharp, 96, 96, 5)
        val result = DirectionalBlurEstimator.analyze(blurred, 96, 96)

        assertEquals(
            BlurKernelClass.DIRECTIONAL_MOTION_CANDIDATE,
            result.classification
        )
        assertEquals(90.0, result.directionDegrees!!, 0.1)
        assertTrue(result.estimatedLengthPixels!! > 0.75)
    }

    @Test
    fun isotropicGaussianSofteningIsNotReportedAsDirectionalMotion() {
        val sharp = syntheticCrossEdges()
        val softened = blur(sharp, 96, 96, 3, 3)
        val result = DirectionalBlurEstimator.analyze(softened, 96, 96)

        assertEquals(
            BlurKernelClass.APPROXIMATELY_ISOTROPIC_SOFTENING,
            result.classification
        )
        assertEquals(null, result.directionDegrees)
    }

    @Test
    fun detectsDiagonalDirectionalEdgeSpreadInSyntheticCross() {
        val sharp = syntheticDiagonalCross()
        val blurred = diagonalBoxBlur(sharp, 96, 96, 5)
        val result = DirectionalBlurEstimator.analyze(blurred, 96, 96)

        assertEquals(
            BlurKernelClass.DIRECTIONAL_MOTION_CANDIDATE,
            result.classification
        )
        assertEquals(45.0, result.directionDegrees!!, 0.1)
        assertTrue(result.estimatedLengthPixels!! > 0.75)
    }

}
