package com.cinm.enhance

import kotlin.math.hypot
import kotlin.math.sqrt

enum class BlurSignalClass {
    MOTION_BLUR_CANDIDATE,
    SOFT_IMAGE_NO_MOTION_EVIDENCE,
    INSUFFICIENT_EVIDENCE
}

data class MotionBlurAssessment(
    val classification: BlurSignalClass,
    val heuristicScore: Int,
    val edgeCoherence: Double,
    val edgeDensityPercent: Double,
    val motionEvidence: Boolean,
    val softnessEvidence: Boolean
)

/**
 * Conservative, hand-crafted signal fusion. The score is NOT a probability
 * and must not be presented as calibrated confidence.
 */
object MotionBlurDetector {
    fun analyze(
        luma: ByteArray,
        width: Int,
        height: Int,
        laplacianVariance: Double,
        meanGradient: Double,
        flow: DenseFlowDiagnostics?
    ): MotionBlurAssessment {
        require(width >= 3 && height >= 3 && luma.size == width * height)

        var xx = 0.0
        var yy = 0.0
        var xy = 0.0
        var edgeCount = 0
        var sampleCount = 0

        fun pixel(x: Int, y: Int): Double =
            (luma[y * width + x].toInt() and 0xff).toDouble()

        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val gx =
                    -pixel(x - 1, y - 1) + pixel(x + 1, y - 1) -
                    2.0 * pixel(x - 1, y) + 2.0 * pixel(x + 1, y) -
                    pixel(x - 1, y + 1) + pixel(x + 1, y + 1)
                val gy =
                    -pixel(x - 1, y - 1) - 2.0 * pixel(x, y - 1) -
                    pixel(x + 1, y - 1) + pixel(x - 1, y + 1) +
                    2.0 * pixel(x, y + 1) + pixel(x + 1, y + 1)

                xx += gx * gx
                yy += gy * gy
                xy += gx * gy
                if (hypot(gx, gy) >= 40.0) edgeCount++
                sampleCount++
            }
        }

        val tensorEnergy = xx + yy
        val coherence = if (tensorEnergy > 1e-9) {
            sqrt((xx - yy) * (xx - yy) + 4.0 * xy * xy) / tensorEnergy
        } else 0.0
        val edgeDensity = if (sampleCount > 0) {
            edgeCount * 100.0 / sampleCount
        } else 0.0

        // These conservative thresholds are initial engineering heuristics,
        // not universal perceptual thresholds.
        val motionEvidence = flow != null &&
            flow.medianMagnitude >= 0.8 &&
            flow.highMotionPercent >= 10.0 &&
            flow.consistencyPercent >= 35.0
        val softnessEvidence = laplacianVariance < 100.0 && meanGradient < 12.0
        val directionalEvidence = coherence >= 0.25 && edgeDensity >= 1.0

        var score = 0
        if (motionEvidence) score += 40
        if (softnessEvidence) score += 35
        if (directionalEvidence) score += 25

        val classification = when {
            motionEvidence && softnessEvidence && directionalEvidence ->
                BlurSignalClass.MOTION_BLUR_CANDIDATE
            softnessEvidence && !motionEvidence ->
                BlurSignalClass.SOFT_IMAGE_NO_MOTION_EVIDENCE
            else -> BlurSignalClass.INSUFFICIENT_EVIDENCE
        }

        return MotionBlurAssessment(
            classification = classification,
            heuristicScore = score,
            edgeCoherence = coherence,
            edgeDensityPercent = edgeDensity,
            motionEvidence = motionEvidence,
            softnessEvidence = softnessEvidence
        )
    }
}
