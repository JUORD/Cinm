package com.cinm.enhance

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

enum class BlurKernelClass {
    DIRECTIONAL_MOTION_CANDIDATE,
    APPROXIMATELY_ISOTROPIC_SOFTENING,
    INSUFFICIENT_EDGE_EVIDENCE
}

data class DirectionalBlurEstimate(
    val classification: BlurKernelClass,
    /** Estimated direction of the blur kernel, in degrees in image coordinates. */
    val directionDegrees: Double?,
    /** Estimated excess edge-spread width along the dominant direction, in pixels. */
    val estimatedLengthPixels: Double?,
    val dominantSpreadPixels: Double?,
    val orthogonalSpreadPixels: Double?,
    val dominantEdgeSamples: Int,
    val orthogonalEdgeSamples: Int,
    /** Ratio of dominant to orthogonal median edge-spread widths. */
    val anisotropyRatio: Double?
)

/**
 * Estimates directional edge spreading from a single luma frame.
 *
 * This is a conservative, image-content-dependent estimate, not a blind
 * deconvolution kernel measurement. It needs edges in at least two
 * approximately orthogonal orientations. Camera motion, scene geometry,
 * compression, and naturally directional textures can bias the result.
 */
object DirectionalBlurEstimator {
    private const val ORIENTATION_COUNT = 4
    private const val RADIUS = 8
    private const val MIN_EDGE_CONTRAST = 28.0
    private const val MIN_GRADIENT = 18.0
    private const val MIN_SAMPLES_PER_AXIS = 8
    private const val MIN_ANISOTROPY = 1.35
    private const val MIN_EXCESS_SPREAD = 0.75

    private val angles = doubleArrayOf(0.0, 45.0, 90.0, 135.0)

    fun analyze(luma: ByteArray, width: Int, height: Int): DirectionalBlurEstimate {
        require(width >= 2 * RADIUS + 3 && height >= 2 * RADIUS + 3)
        require(luma.size == width * height)

        fun pixel(x: Int, y: Int): Double =
            (luma[y * width + x].toInt() and 0xff).toDouble()

        val spreads = Array(ORIENTATION_COUNT) { ArrayList<Double>() }

        for (y in RADIUS + 1 until height - RADIUS - 1) {
            for (x in RADIUS + 1 until width - RADIUS - 1) {
                val gx = (pixel(x + 1, y) - pixel(x - 1, y)) * 0.5
                val gy = (pixel(x, y + 1) - pixel(x, y - 1)) * 0.5
                if (hypot(gx, gy) < MIN_GRADIENT) continue

                var angle = Math.toDegrees(atan2(gy, gx))
                if (angle < 0.0) angle += 180.0
                if (angle >= 180.0) angle -= 180.0

                val bin = angles.indices.minByOrNull { index ->
                    val delta = abs(angle - angles[index])
                    minOf(delta, 180.0 - delta)
                } ?: continue
                val angleDelta = abs(angle - angles[bin])
                if (minOf(angleDelta, 180.0 - angleDelta) > 22.5) continue

                val radians = Math.toRadians(angles[bin])
                val dx = cos(radians)
                val dy = sin(radians)
                val low = pixel(
                    x + (-RADIUS * dx).roundToInt(),
                    y + (-RADIUS * dy).roundToInt()
                )
                val high = pixel(
                    x + (RADIUS * dx).roundToInt(),
                    y + (RADIUS * dy).roundToInt()
                )
                val contrast = abs(high - low)
                if (contrast < MIN_EDGE_CONTRAST) continue

                val rising = high >= low
                val level10 = if (rising) low + contrast * 0.10 else low - contrast * 0.10
                val level90 = if (rising) low + contrast * 0.90 else low - contrast * 0.90
                var crossing10: Double? = null
                var crossing90: Double? = null

                var previous = pixel(
                    x + (-RADIUS * dx).roundToInt(),
                    y + (-RADIUS * dy).roundToInt()
                )
                for (step in -RADIUS + 1..RADIUS) {
                    val current = pixel(
                        x + (step * dx).roundToInt(),
                        y + (step * dy).roundToInt()
                    )
                    val crossed10 = if (rising) {
                        previous <= level10 && current >= level10
                    } else {
                        previous >= level10 && current <= level10
                    }
                    val crossed90 = if (rising) {
                        previous <= level90 && current >= level90
                    } else {
                        previous >= level90 && current <= level90
                    }
                    if (crossed10 && crossing10 == null) crossing10 = step.toDouble()
                    if (crossed90 && crossing90 == null) crossing90 = step.toDouble()
                    previous = current
                }

                val a = crossing10
                val b = crossing90
                if (a != null && b != null && b >= a) {
                    val widthPixels = b - a
                    if (widthPixels.isFinite() && widthPixels <= RADIUS * 1.8) {
                        spreads[bin].add(widthPixels)
                    }
                }
            }
        }

        fun median(values: List<Double>): Double? {
            if (values.isEmpty()) return null
            val sorted = values.sorted()
            val middle = sorted.size / 2
            return if (sorted.size % 2 == 0) {
                (sorted[middle - 1] + sorted[middle]) * 0.5
            } else sorted[middle]
        }

        // Compare perpendicular edge-normal populations. Motion blur along
        // an axis broadens edges whose gradient normal follows that axis.
        data class AxisPair(
            val firstIndex: Int,
            val secondIndex: Int,
            val firstSpread: Double,
            val secondSpread: Double,
            val firstSamples: Int,
            val secondSamples: Int
        )

        val pair0 = if (
            spreads[0].size >= MIN_SAMPLES_PER_AXIS &&
            spreads[2].size >= MIN_SAMPLES_PER_AXIS
        ) AxisPair(
            0, 2, median(spreads[0])!!, median(spreads[2])!!,
            spreads[0].size, spreads[2].size
        ) else null
        val pair45 = if (
            spreads[1].size >= MIN_SAMPLES_PER_AXIS &&
            spreads[3].size >= MIN_SAMPLES_PER_AXIS
        ) AxisPair(
            1, 3, median(spreads[1])!!, median(spreads[3])!!,
            spreads[1].size, spreads[3].size
        ) else null

        val pair = listOfNotNull(pair0, pair45).maxByOrNull {
            minOf(it.firstSamples, it.secondSamples)
        } ?: return DirectionalBlurEstimate(
            BlurKernelClass.INSUFFICIENT_EDGE_EVIDENCE,
            null, null, null, null,
            spreads.sumOf { it.size }, 0, null
        )

        val firstIsDominant = pair.firstSpread >= pair.secondSpread
        val dominant = maxOf(pair.firstSpread, pair.secondSpread)
        val orthogonal = minOf(pair.firstSpread, pair.secondSpread)
        val ratio = dominant / maxOf(orthogonal, 0.25)
        val excess = (dominant - orthogonal).coerceAtLeast(0.0)
        val dominantIndex = if (firstIsDominant) pair.firstIndex else pair.secondIndex
        val dominantSamples = if (firstIsDominant) pair.firstSamples else pair.secondSamples
        val orthogonalSamples = if (firstIsDominant) pair.secondSamples else pair.firstSamples

        val classification = if (
            ratio >= MIN_ANISOTROPY && excess >= MIN_EXCESS_SPREAD
        ) {
            BlurKernelClass.DIRECTIONAL_MOTION_CANDIDATE
        } else {
            BlurKernelClass.APPROXIMATELY_ISOTROPIC_SOFTENING
        }

        return DirectionalBlurEstimate(
            classification = classification,
            directionDegrees = if (
                classification == BlurKernelClass.DIRECTIONAL_MOTION_CANDIDATE
            ) angles[dominantIndex] else null,
            estimatedLengthPixels = if (
                classification == BlurKernelClass.DIRECTIONAL_MOTION_CANDIDATE
            ) excess else null,
            dominantSpreadPixels = dominant,
            orthogonalSpreadPixels = orthogonal,
            dominantEdgeSamples = dominantSamples,
            orthogonalEdgeSamples = orthogonalSamples,
            anisotropyRatio = ratio
        )
    }
}
