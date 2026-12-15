package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionBlurDetectorTest {

    @Test
    fun uniformFrameWithoutFlowIsNotLabeledMotionBlur() {
        val frame = ByteArray(32 * 24) { 96.toByte() }

        val result = MotionBlurDetector.analyze(
            luma = frame,
            width = 32,
            height = 24,
            laplacianVariance = 0.0,
            meanGradient = 0.0,
            flow = null
        )

        assertEquals(
            BlurSignalClass.SOFT_IMAGE_NO_MOTION_EVIDENCE,
            result.classification
        )
        assertFalse(result.motionEvidence)
        assertTrue(result.softnessEvidence)
        assertEquals(0.0, result.edgeCoherence, 1e-9)
        assertEquals(0.0, result.edgeDensityPercent, 1e-9)
    }

    @Test
    fun sharpCheckerboardIsNotClassifiedAsSoft() {
        val width = 32
        val height = 24
        val frame = ByteArray(width * height) { index ->
            val x = index % width
            val y = index / width
            if (((x / 2) + (y / 2)) % 2 == 0) 0.toByte() else 0xff.toByte()
        }

        val result = MotionBlurDetector.analyze(
            luma = frame,
            width = width,
            height = height,
            laplacianVariance = 500.0,
            meanGradient = 40.0,
            flow = null
        )

        assertFalse(result.softnessEvidence)
        assertFalse(result.motionEvidence)
        assertEquals(BlurSignalClass.INSUFFICIENT_EVIDENCE, result.classification)
    }

    @Test
    fun missingMotionEvidenceNeverProducesMotionBlurCandidate() {
        val frame = ByteArray(32 * 24) { index ->
            if ((index % 32) < 16) 0.toByte() else 0xff.toByte()
        }

        val result = MotionBlurDetector.analyze(
            luma = frame,
            width = 32,
            height = 24,
            laplacianVariance = 10.0,
            meanGradient = 4.0,
            flow = null
        )

        assertFalse(result.motionEvidence)
        assertTrue(result.classification != BlurSignalClass.MOTION_BLUR_CANDIDATE)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMismatchedFrameBufferSize() {
        MotionBlurDetector.analyze(
            luma = ByteArray(20),
            width = 8,
            height = 8,
            laplacianVariance = 0.0,
            meanGradient = 0.0,
            flow = null
        )
    }
}
