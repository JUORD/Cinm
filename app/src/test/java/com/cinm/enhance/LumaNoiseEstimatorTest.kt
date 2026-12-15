package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt

class LumaNoiseEstimatorTest {

    private fun gaussianNoiseImage(
        width: Int,
        height: Int,
        sigma: Double,
        seed: Long
    ): ByteArray {
        val random = Random(seed)
        return ByteArray(width * height) {
            val u1 = random.nextDouble().coerceAtLeast(1e-12)
            val u2 = random.nextDouble()
            val gaussian = sqrt(-2.0 * ln(u1)) * cos(2.0 * Math.PI * u2)
            (128.0 + gaussian * sigma).toInt().coerceIn(0, 255).toByte()
        }
    }

    @Test
    fun estimatesNoiseOnFlatRegionWithinTolerance() {
        val image = gaussianNoiseImage(96, 96, sigma = 4.0, seed = 41L)
        val result = LumaNoiseEstimator.estimate(image, 96, 96)

        assertEquals(NoiseEstimateStatus.ESTIMATED, result.status)
        assertNotNull(result.sigma)
        assertTrue("Expected enough flat samples", result.sampleCount >= 64)
        assertTrue("Estimated sigma was ${result.sigma}", abs(result.sigma!! - 4.0) < 1.4)
        assertTrue(result.confidence > 0.0 && result.confidence <= 1.0)
    }

    @Test
    fun cleanFlatImageProducesNearZeroNoiseEstimate() {
        val image = ByteArray(64 * 64) { 128.toByte() }
        val result = LumaNoiseEstimator.estimate(image, 64, 64)

        assertEquals(NoiseEstimateStatus.ESTIMATED, result.status)
        assertEquals(0.0, result.sigma!!, 1e-9)
        assertTrue(result.sampleCount > 512)
    }

    @Test
    fun strongStepEdgeIsNotMistakenForNoiseSamples() {
        val width = 64
        val height = 64
        val image = ByteArray(width * height) { index ->
            if (index % width < width / 2) 24.toByte() else 232.toByte()
        }
        val result = LumaNoiseEstimator.estimate(image, width, height)

        assertEquals(NoiseEstimateStatus.ESTIMATED, result.status)
        assertEquals(0.0, result.sigma!!, 1e-9)
        assertTrue("Flat areas should remain available as samples", result.sampleCount > 0)
    }

    @Test
    fun texturedHalfDoesNotDominateNoiseEstimateFromFlatHalf() {
        val width = 128
        val height = 96
        val random = Random(73L)
        val image = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val value = if (x < width / 2) {
                    val u1 = random.nextDouble().coerceAtLeast(1e-12)
                    val u2 = random.nextDouble()
                    val gaussian = sqrt(-2.0 * ln(u1)) * cos(2.0 * Math.PI * u2)
                    128.0 + gaussian * 3.5
                } else {
                    if (((x / 2) + (y / 2)) % 2 == 0) 55.0 else 201.0
                }
                image[y * width + x] = value.toInt().coerceIn(0, 255).toByte()
            }
        }

        val result = LumaNoiseEstimator.estimate(image, width, height)
        assertEquals(NoiseEstimateStatus.ESTIMATED, result.status)
        assertTrue("Expected accepted samples from the flat half", result.sampleCount >= 64)
        assertTrue("Textured region biased sigma: ${result.sigma}", abs(result.sigma!! - 3.5) < 1.5)
    }

    @Test
    fun edgeOnlySmallImageReportsInsufficientEvidence() {
        val width = 5
        val height = 5
        val image = ByteArray(width * height) { index ->
            if (index % width < 2) 0.toByte() else 255.toByte()
        }
        val result = LumaNoiseEstimator.estimate(image, width, height)

        assertEquals(NoiseEstimateStatus.INSUFFICIENT_FLAT_SAMPLES, result.status)
        assertNull(result.sigma)
        assertEquals(0.0, result.confidence, 0.0)
    }

    @Test
    fun rejectsInvalidDimensionsAndBufferSize() {
        try {
            LumaNoiseEstimator.estimate(ByteArray(16), 4, 4)
            throw AssertionError("Expected small dimensions to be rejected")
        } catch (_: IllegalArgumentException) {
        }

        try {
            LumaNoiseEstimator.estimate(ByteArray(24), 5, 5)
            throw AssertionError("Expected mismatched buffer to be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }
}
