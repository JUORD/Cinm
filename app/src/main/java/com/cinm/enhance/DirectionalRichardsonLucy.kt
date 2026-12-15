package com.cinm.enhance

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Conservative single-frame Richardson-Lucy deconvolution for an assumed
 * straight-line, uniform motion PSF. Experimental primitive; not wired into video export.
 */
object DirectionalRichardsonLucy {
    private const val EPSILON = 1e-6
    private const val MAX_KERNEL_LENGTH = 25.0
    private const val MAX_ITERATIONS = 12
    private const val RELAXATION = 0.75
    private const val MIN_CORRECTION = 0.55
    private const val MAX_CORRECTION = 1.45

    fun restore(
        observed: ByteArray,
        width: Int,
        height: Int,
        directionDegrees: Double,
        kernelLengthPixels: Double,
        iterations: Int = 6,
        noiseSigma: Double = 0.0
    ): ByteArray {
        require(width >= 3 && height >= 3) { "Image dimensions must be at least 3x3" }
        require(observed.size == width * height) { "Luma buffer size does not match dimensions" }
        require(directionDegrees.isFinite()) { "Direction must be finite" }
        require(kernelLengthPixels.isFinite() && kernelLengthPixels in 1.0..MAX_KERNEL_LENGTH) {
            "Kernel length must be between 1 and $MAX_KERNEL_LENGTH pixels"
        }
        require(iterations in 1..MAX_ITERATIONS) {
            "Iterations must be between 1 and $MAX_ITERATIONS"
        }
        require(noiseSigma.isFinite() && noiseSigma in 0.0..32.0) {
            "Noise sigma must be between 0 and 32 luma levels"
        }

        val angle = Math.toRadians(directionDegrees)
        val offsets = buildOffsets(kernelLengthPixels)
        val weights = DoubleArray(offsets.size) { 1.0 / offsets.size.toDouble() }
        val measured = DoubleArray(observed.size) {
            (observed[it].toInt() and 0xff).toDouble()
        }
        var estimate = measured.copyOf()
        val ratio = DoubleArray(observed.size)
        val sensitivity = applyAdjoint(
            DoubleArray(observed.size) { 1.0 }, width, height,
            cos(angle), sin(angle), offsets, weights
        )

        repeat(iterations) {
            val predicted = applyForward(
                estimate, width, height, cos(angle), sin(angle), offsets, weights
            )
            for (index in measured.indices) {
                val residual = measured[index] - predicted[index]
                // Soft-threshold small residuals so the iteration does not
                // chase fluctuations consistent with the estimated noise.
                val regularizedResidual = if (noiseSigma > 0.0) {
                    val magnitude = kotlin.math.abs(residual)
                    if (magnitude <= noiseSigma) 0.0
                    else kotlin.math.sign(residual) * (magnitude - noiseSigma)
                } else {
                    residual
                }
                ratio[index] = ((predicted[index] + regularizedResidual + EPSILON) /
                    (predicted[index] + EPSILON))
                    .coerceIn(MIN_CORRECTION, MAX_CORRECTION)
            }

            // Richardson-Lucy requires A^T, not another application of A.
            // This scatter implementation is the exact transpose of the
            // clamped bilinear gather used by applyForward.
            val correction = applyAdjoint(
                ratio, width, height, cos(angle), sin(angle), offsets, weights
            )
            for (index in estimate.indices) {
                val normalizedCorrection = correction[index] /
                    (sensitivity[index] + EPSILON)
                val updated = estimate[index] * normalizedCorrection
                estimate[index] = (
                    estimate[index] + RELAXATION * (updated - estimate[index])
                ).coerceIn(0.0, 255.0)
            }
        }

        return ByteArray(estimate.size) { index ->
            estimate[index].roundToInt().coerceIn(0, 255).toByte()
        }
    }

    private fun buildOffsets(kernelLengthPixels: Double): DoubleArray {
        var taps = ceil(kernelLengthPixels).toInt().coerceAtLeast(1)
        if (taps % 2 == 0) taps++
        val radius = (taps - 1) / 2
        return DoubleArray(taps) { index -> (index - radius).toDouble() }
    }

    internal fun applyForward(
        input: DoubleArray,
        width: Int,
        height: Int,
        dx: Double,
        dy: Double,
        offsets: DoubleArray,
        weights: DoubleArray
    ): DoubleArray {
        require(input.size == width * height)
        require(offsets.size == weights.size)
        val output = DoubleArray(input.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sum = 0.0
                for (tap in offsets.indices) {
                    val sx = (x + offsets[tap] * dx).coerceIn(0.0, (width - 1).toDouble())
                    val sy = (y + offsets[tap] * dy).coerceIn(0.0, (height - 1).toDouble())
                    sum += bilinear(input, width, height, sx, sy) * weights[tap]
                }
                output[y * width + x] = sum
            }
        }
        return output
    }

    internal fun applyAdjoint(
        input: DoubleArray,
        width: Int,
        height: Int,
        dx: Double,
        dy: Double,
        offsets: DoubleArray,
        weights: DoubleArray
    ): DoubleArray {
        require(input.size == width * height)
        require(offsets.size == weights.size)
        val output = DoubleArray(input.size)

        // Scatter each forward row's bilinear coefficients back to the
        // source pixels. This is A^T for the exact clamped forward operator.
        for (y in 0 until height) {
            for (x in 0 until width) {
                val value = input[y * width + x]
                for (tap in offsets.indices) {
                    val sx = (x + offsets[tap] * dx).coerceIn(0.0, (width - 1).toDouble())
                    val sy = (y + offsets[tap] * dy).coerceIn(0.0, (height - 1).toDouble())
                    val x0 = floor(sx).toInt().coerceIn(0, width - 1)
                    val y0 = floor(sy).toInt().coerceIn(0, height - 1)
                    val x1 = min(x0 + 1, width - 1)
                    val y1 = min(y0 + 1, height - 1)
                    val fx = (sx - x0).coerceIn(0.0, 1.0)
                    val fy = (sy - y0).coerceIn(0.0, 1.0)
                    val contribution = value * weights[tap]

                    output[y0 * width + x0] += contribution * (1.0 - fx) * (1.0 - fy)
                    output[y0 * width + x1] += contribution * fx * (1.0 - fy)
                    output[y1 * width + x0] += contribution * (1.0 - fx) * fy
                    output[y1 * width + x1] += contribution * fx * fy
                }
            }
        }
        return output
    }

    private fun bilinear(
        input: DoubleArray,
        width: Int,
        height: Int,
        x: Double,
        y: Double
    ): Double {
        val x0 = floor(x).toInt().coerceIn(0, width - 1)
        val y0 = floor(y).toInt().coerceIn(0, height - 1)
        val x1 = min(x0 + 1, width - 1)
        val y1 = min(y0 + 1, height - 1)
        val fx = (x - x0).coerceIn(0.0, 1.0)
        val fy = (y - y0).coerceIn(0.0, 1.0)
        val top = input[y0 * width + x0] * (1.0 - fx) + input[y0 * width + x1] * fx
        val bottom = input[y1 * width + x0] * (1.0 - fx) + input[y1 * width + x1] * fx
        return top * (1.0 - fy) + bottom * fy
    }
}
