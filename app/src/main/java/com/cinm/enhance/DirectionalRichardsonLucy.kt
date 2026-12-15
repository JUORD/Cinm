package com.cinm.enhance

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Conservative single-frame Richardson-Lucy deconvolution for an assumed
 * straight-line motion PSF. Experimental primitive; not wired into video export.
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
        iterations: Int = 6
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

        val angle = Math.toRadians(directionDegrees)
        val dx = cos(angle)
        val dy = sin(angle)
        // Use an odd, unit-spaced symmetric kernel so the center tap is
        // aligned to the pixel grid and the PSF has an unambiguous midpoint.
        var taps = ceil(kernelLengthPixels).toInt().coerceAtLeast(1)
        if (taps % 2 == 0) taps++
        val radius = (taps - 1) / 2
        val offsets = DoubleArray(taps) { index -> (index - radius).toDouble() }
        val weights = DoubleArray(taps) { 1.0 / taps.toDouble() }
        val measured = DoubleArray(observed.size) {
            (observed[it].toInt() and 0xff).toDouble()
        }
        var estimate = measured.copyOf()
        val ratio = DoubleArray(observed.size)

        repeat(iterations) {
            val predicted = convolve(estimate, width, height, dx, dy, offsets, weights)
            for (index in measured.indices) {
                ratio[index] = ((measured[index] + EPSILON) / (predicted[index] + EPSILON))
                    .coerceIn(MIN_CORRECTION, MAX_CORRECTION)
            }
            val correction = convolve(ratio, width, height, dx, dy, offsets, weights)
            for (index in estimate.indices) {
                val updated = estimate[index] * correction[index]
                estimate[index] = (
                    estimate[index] + RELAXATION * (updated - estimate[index])
                ).coerceIn(0.0, 255.0)
            }
        }
        return ByteArray(estimate.size) { index ->
            estimate[index].roundToInt().coerceIn(0, 255).toByte()
        }
    }

    private fun convolve(
        input: DoubleArray,
        width: Int,
        height: Int,
        dx: Double,
        dy: Double,
        offsets: DoubleArray,
        weights: DoubleArray
    ): DoubleArray {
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
