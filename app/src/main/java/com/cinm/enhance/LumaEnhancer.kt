package com.cinm.enhance

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class LumaResampling {
    BICUBIC,
    LANCZOS3
}

/**
 * Deterministic CPU luma enhancement primitives.
 *
 * These operate on 8-bit luma only. They are not yet connected to decoded
 * video or export, and do not create genuine detail absent from the source.
 */
object LumaEnhancer {
    private const val MAX_OUTPUT_PIXELS = 16_777_216L

    fun resize(
        input: ByteArray,
        sourceWidth: Int,
        sourceHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
        method: LumaResampling = LumaResampling.LANCZOS3
    ): ByteArray {
        validateInput(input, sourceWidth, sourceHeight)
        require(targetWidth > 0 && targetHeight > 0) { "Target dimensions must be positive" }
        require(targetWidth.toLong() * targetHeight.toLong() <= MAX_OUTPUT_PIXELS) {
            "Target image exceeds the safe output pixel limit"
        }
        if (targetWidth == sourceWidth && targetHeight == sourceHeight) return input.copyOf()

        val horizontal = DoubleArray(targetWidth * sourceHeight)
        for (y in 0 until sourceHeight) {
            val rowOffset = y * sourceWidth
            val outOffset = y * targetWidth
            for (x in 0 until targetWidth) {
                val sourceX = (x + 0.5) * sourceWidth / targetWidth - 0.5
                horizontal[outOffset + x] = sample(
                    sourceWidth,
                    sourceX,
                    method,
                    downscale = targetWidth < sourceWidth
                ) { sx -> unsigned(input[rowOffset + sx]) }
            }
        }

        val output = ByteArray(targetWidth * targetHeight)
        for (y in 0 until targetHeight) {
            val sourceY = (y + 0.5) * sourceHeight / targetHeight - 0.5
            for (x in 0 until targetWidth) {
                val value = sample(
                    sourceHeight,
                    sourceY,
                    method,
                    downscale = targetHeight < sourceHeight
                ) { sy -> horizontal[sy * targetWidth + x] }
                output[y * targetWidth + x] = value.roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return output
    }

    /**
     * Conservative unsharp mask using a 5-point local low-pass estimate.
     * noiseSigma is a caller-supplied threshold, not an automatic estimate.
     */
    fun sharpen(
        input: ByteArray,
        width: Int,
        height: Int,
        amount: Double = 0.5,
        noiseSigma: Double = 0.0,
        edgeThreshold: Double = 2.0
    ): ByteArray {
        validateInput(input, width, height)
        require(amount.isFinite() && amount in 0.0..1.5) { "Amount must be in 0..1.5" }
        require(noiseSigma.isFinite() && noiseSigma in 0.0..32.0) {
            "Noise sigma must be in 0..32"
        }
        require(edgeThreshold.isFinite() && edgeThreshold in 0.0..64.0) {
            "Edge threshold must be in 0..64"
        }
        if (amount == 0.0 || width < 3 || height < 3) return input.copyOf()

        val output = input.copyOf()
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val index = y * width + x
                val center = unsigned(input[index])
                val neighbours = (
                    unsigned(input[index - 1]) +
                    unsigned(input[index + 1]) +
                    unsigned(input[index - width]) +
                    unsigned(input[index + width])
                ) * 0.25
                val detail = center - neighbours
                val magnitude = abs(detail)
                if (magnitude <= max(noiseSigma, edgeThreshold)) continue
                val sign = if (detail >= 0.0) 1.0 else -1.0
                val adjusted = center + sign * (magnitude - noiseSigma) * amount
                output[index] = adjusted.roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return output
    }

    private fun validateInput(input: ByteArray, width: Int, height: Int) {
        require(width > 0 && height > 0) { "Image dimensions must be positive" }
        require(width.toLong() * height.toLong() == input.size.toLong()) {
            "Luma buffer size does not match dimensions"
        }
    }

    private fun unsigned(value: Byte): Double = (value.toInt() and 0xff).toDouble()

    private inline fun sample(
        length: Int,
        coordinate: Double,
        method: LumaResampling,
        downscale: Boolean,
        valueAt: (Int) -> Double
    ): Double {
        val scale = if (downscale) length.toDouble() / max(1.0, ceil(length / max(1.0, length.toDouble()))) else 1.0
        // Widen the reconstruction footprint when reducing dimensions.
        val footprint = if (downscale) max(1.0, scale) else 1.0
        val radius = when (method) {
            LumaResampling.BICUBIC -> 2.0
            LumaResampling.LANCZOS3 -> 3.0
        } * footprint
        val first = max(0, floor(coordinate - radius + 1.0).toInt())
        val last = min(length - 1, ceil(coordinate + radius).toInt())
        var weighted = 0.0
        var totalWeight = 0.0
        for (index in first..last) {
            val distance = (coordinate - index) / footprint
            val weight = when (method) {
                LumaResampling.BICUBIC -> cubicWeight(distance)
                LumaResampling.LANCZOS3 -> lanczos3(distance)
            }
            weighted += valueAt(index) * weight
            totalWeight += weight
        }
        return if (abs(totalWeight) > 1e-12) weighted / totalWeight else valueAt(
            coordinate.roundToInt().coerceIn(0, length - 1)
        )
    }

    private fun cubicWeight(x: Double): Double {
        val a = -0.5
        val t = abs(x)
        return when {
            t < 1.0 -> (a + 2.0) * t * t * t - (a + 3.0) * t * t + 1.0
            t < 2.0 -> a * t * t * t - 5.0 * a * t * t + 8.0 * a * t - 4.0 * a
            else -> 0.0
        }
    }

    private fun lanczos3(x: Double): Double {
        val t = abs(x)
        if (t < 1e-12) return 1.0
        if (t >= 3.0) return 0.0
        return (sin(PI * t) / (PI * t)) * (sin(PI * t / 3.0) / (PI * t / 3.0))
    }
}
