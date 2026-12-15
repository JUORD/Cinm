package com.cinm.enhance

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

enum class NoiseEstimateStatus {
    ESTIMATED,
    INSUFFICIENT_FLAT_SAMPLES
}

data class LumaNoiseEstimate(
    /** Estimated additive luma noise standard deviation, in 8-bit luma levels. */
    val sigma: Double?,
    /** Heuristic support score based only on the number of accepted samples. */
    val confidence: Double,
    val sampleCount: Int,
    val medianResidual: Double?,
    val status: NoiseEstimateStatus
)

/**
 * Estimates high-frequency additive noise from locally flat luma regions.
 *
 * The estimator uses a four-neighbour prediction residual:
 * r = center - (left + right + up + down) / 4.
 * For independent equal-variance noise, residual sigma is sqrt(1.25) times
 * the input noise sigma. A robust MAD estimate compensates for that factor.
 *
 * Strong gradients and high local range are rejected to reduce edge/texture
 * contamination. This remains a heuristic: demosaicing, compression,
 * sharpening, texture, and spatially varying noise can bias the result.
 */
object LumaNoiseEstimator {
    private const val BORDER = 1
    private const val MIN_DIMENSION = 5
    private const val MAX_GRADIENT = 12.0
    private const val MAX_LOCAL_RANGE = 36.0
    private const val MIN_SAMPLES = 64
    private const val CONFIDENCE_REFERENCE_SAMPLES = 512.0
    private const val MAD_TO_SIGMA = 1.482602218505602
    private const val RESIDUAL_NOISE_FACTOR = 1.118033988749895 // sqrt(1.25)

    fun estimate(luma: ByteArray, width: Int, height: Int): LumaNoiseEstimate {
        require(width >= MIN_DIMENSION && height >= MIN_DIMENSION) {
            "Luma dimensions must be at least ${MIN_DIMENSION}x${MIN_DIMENSION}"
        }
        require(width.toLong() * height.toLong() == luma.size.toLong()) {
            "Luma buffer size does not match dimensions"
        }

        fun pixel(x: Int, y: Int): Double =
            (luma[y * width + x].toInt() and 0xff).toDouble()

        val residuals = ArrayList<Double>()
        for (y in BORDER until height - BORDER) {
            for (x in BORDER until width - BORDER) {
                val center = pixel(x, y)
                val left = pixel(x - 1, y)
                val right = pixel(x + 1, y)
                val up = pixel(x, y - 1)
                val down = pixel(x, y + 1)

                val gx = (right - left) * 0.5
                val gy = (down - up) * 0.5
                if (hypot(gx, gy) > MAX_GRADIENT) continue

                var localMin = 255.0
                var localMax = 0.0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val value = pixel(x + dx, y + dy)
                        localMin = minOf(localMin, value)
                        localMax = maxOf(localMax, value)
                    }
                }
                if (localMax - localMin > MAX_LOCAL_RANGE) continue

                residuals.add(center - (left + right + up + down) * 0.25)
            }
        }

        if (residuals.size < MIN_SAMPLES) {
            return LumaNoiseEstimate(
                sigma = null,
                confidence = 0.0,
                sampleCount = residuals.size,
                medianResidual = null,
                status = NoiseEstimateStatus.INSUFFICIENT_FLAT_SAMPLES
            )
        }

        val residualMedian = median(residuals)
        val absoluteDeviations = residuals.map { abs(it - residualMedian) }
        val mad = median(absoluteDeviations)
        val sigma = (MAD_TO_SIGMA * mad / RESIDUAL_NOISE_FACTOR).coerceAtLeast(0.0)
        val confidence = sqrt(
            residuals.size / CONFIDENCE_REFERENCE_SAMPLES
        ).coerceIn(0.0, 1.0)

        return LumaNoiseEstimate(
            sigma = sigma,
            confidence = confidence,
            sampleCount = residuals.size,
            medianResidual = residualMedian,
            status = NoiseEstimateStatus.ESTIMATED
        )
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) * 0.5
        } else {
            sorted[middle]
        }
    }
}
