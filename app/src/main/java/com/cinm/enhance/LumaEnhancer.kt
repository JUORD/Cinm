package com.cinm.enhance

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class LumaResampling { BICUBIC, LANCZOS3 }

/** CPU luma-only image primitives; experimental and not connected to video export. */
object LumaEnhancer {
    private const val MAX_OUTPUT_PIXELS = 16_777_216L
    private const val MAX_INTERMEDIATE_PIXELS = 16_777_216L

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
        val outputPixels = targetWidth.toLong() * targetHeight.toLong()
        require(outputPixels <= MAX_OUTPUT_PIXELS) {
            "Target image exceeds the safe output pixel limit"
        }
        if (targetWidth == sourceWidth && targetHeight == sourceHeight) return input.copyOf()

        // Pick the separable pass order with the smaller intermediate plane.
        val horizontalFirstPixels = targetWidth.toLong() * sourceHeight.toLong()
        val verticalFirstPixels = sourceWidth.toLong() * targetHeight.toLong()
        val intermediatePixels = min(horizontalFirstPixels, verticalFirstPixels)
        require(intermediatePixels <= MAX_INTERMEDIATE_PIXELS) {
            "Resize intermediate exceeds the safe pixel limit"
        }

        val output = ByteArray(outputPixels.toInt())
        val scaleX = sourceWidth.toDouble() / targetWidth
        val scaleY = sourceHeight.toDouble() / targetHeight

        if (horizontalFirstPixels <= verticalFirstPixels) {
            // Horizontal pass: targetWidth x sourceHeight.
            val intermediate = FloatArray(horizontalFirstPixels.toInt())
            for (y in 0 until sourceHeight) {
                val rowOffset = y * sourceWidth
                val outOffset = y * targetWidth
                for (x in 0 until targetWidth) {
                    val sourceX = (x + 0.5) * scaleX - 0.5
                    intermediate[outOffset + x] = sample(
                        sourceWidth, sourceX, method, scaleX
                    ) { sx -> unsigned(input[rowOffset + sx]) }.toFloat()
                }
            }

            // Vertical pass writes the final output.
            for (y in 0 until targetHeight) {
                val sourceY = (y + 0.5) * scaleY - 0.5
                val rowOffset = y * targetWidth
                for (x in 0 until targetWidth) {
                    val value = sample(
                        sourceHeight, sourceY, method, scaleY
                    ) { sy -> intermediate[sy * targetWidth + x].toDouble() }
                    output[rowOffset + x] = value.roundToInt().coerceIn(0, 255).toByte()
                }
            }
        } else {
            // Vertical pass: sourceWidth x targetHeight.
            val intermediate = FloatArray(verticalFirstPixels.toInt())
            for (x in 0 until sourceWidth) {
                for (y in 0 until targetHeight) {
                    val sourceY = (y + 0.5) * scaleY - 0.5
                    intermediate[y * sourceWidth + x] = sample(
                        sourceHeight, sourceY, method, scaleY
                    ) { sy -> unsigned(input[sy * sourceWidth + x]) }.toFloat()
                }
            }

            // Horizontal pass writes the final output.
            for (y in 0 until targetHeight) {
                val rowOffset = y * targetWidth
                val intermediateOffset = y * sourceWidth
                for (x in 0 until targetWidth) {
                    val sourceX = (x + 0.5) * scaleX - 0.5
                    val value = sample(
                        sourceWidth, sourceX, method, scaleX
                    ) { sx -> intermediate[intermediateOffset + sx].toDouble() }
                    output[rowOffset + x] = value.roundToInt().coerceIn(0, 255).toByte()
                }
            }
        }
        return output
    }


    /**
     * Experimental horizontal-first tiled resize. The reference resize() remains unchanged.
     * Scratch is a reusable Float32 band containing only source rows required by the
     * vertical pass for the current destination band.
     */
    fun resizeHorizontalFirstTiled(
        input: ByteArray,
        sourceWidth: Int,
        sourceHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
        method: LumaResampling = LumaResampling.LANCZOS3,
        tileHeight: Int = 16,
        maxScratchElements: Long = 1_048_576L
    ): ByteArray {
        validateInput(input, sourceWidth, sourceHeight)
        require(targetWidth > 0 && targetHeight > 0)
        require(tileHeight > 0)
        require(maxScratchElements > 0L)
        val outputPixels = targetWidth.toLong() * targetHeight.toLong()
        require(outputPixels <= MAX_OUTPUT_PIXELS) { "Target image exceeds the safe output pixel limit" }
        val horizontalFirstPixels = targetWidth.toLong() * sourceHeight.toLong()
        val verticalFirstPixels = sourceWidth.toLong() * targetHeight.toLong()
        require(horizontalFirstPixels <= verticalFirstPixels) {
            "Horizontal-first tiled path is not the selected reference pass order"
        }
        if (targetWidth == sourceWidth && targetHeight == sourceHeight) return input.copyOf()

        val scaleX = sourceWidth.toDouble() / targetWidth
        val scaleY = sourceHeight.toDouble() / targetHeight
        // Preflight the largest one-row support before allocating the output buffer.
        val minimumScratch = TiledResizeSupport.scratchElements(
            targetWidth,
            TiledResizeSupport.maxRequiredSourceSpan(
                sourceHeight, targetHeight, scaleY, method
            )
        )
        require(minimumScratch <= maxScratchElements &&
            minimumScratch <= Int.MAX_VALUE.toLong()
        ) { "Scratch budget is too small for an exact output row" }
        val output = ByteArray(outputPixels.toInt())
        var scratch = FloatArray(0)
        var yStart = 0

        while (yStart < targetHeight) {
            var yEnd = TiledResizeSupport.boundedEnd(yStart, tileHeight, targetHeight)
            var sourceRows = TiledResizeSupport.requiredSourceRange(
                sourceHeight, yStart, yEnd, scaleY, method
            )
            var requiredElements = TiledResizeSupport.scratchElements(targetWidth, sourceRows.size)
            while (requiredElements > maxScratchElements && yEnd - yStart > 1) {
                yEnd = yStart + (yEnd - yStart) / 2
                sourceRows = TiledResizeSupport.requiredSourceRange(
                    sourceHeight, yStart, yEnd, scaleY, method
                )
                requiredElements = TiledResizeSupport.scratchElements(targetWidth, sourceRows.size)
            }
            require(requiredElements <= maxScratchElements && requiredElements <= Int.MAX_VALUE.toLong()) {
                "Scratch budget is too small for one exact output row"
            }
            if (scratch.size < requiredElements.toInt()) {
                scratch = FloatArray(requiredElements.toInt())
            }

            // First pass: horizontal resampling for exactly the source rows needed below.
            for (localY in 0 until sourceRows.size) {
                val sourceY = sourceRows.first + localY
                val inputOffset = sourceY * sourceWidth
                val scratchOffset = localY * targetWidth
                for (x in 0 until targetWidth) {
                    val sourceX = (x + 0.5) * scaleX - 0.5
                    scratch[scratchOffset + x] = sample(
                        sourceWidth, sourceX, method, scaleX
                    ) { sx -> unsigned(input[inputOffset + sx]) }.toFloat()
                }
            }

            // Second pass: preserve global source-row coordinates and exact reference weights.
            for (y in yStart until yEnd) {
                val sourceY = (y + 0.5) * scaleY - 0.5
                val outputOffset = y * targetWidth
                for (x in 0 until targetWidth) {
                    val value = sample(
                        sourceHeight, sourceY, method, scaleY
                    ) { sy -> scratch[(sy - sourceRows.first) * targetWidth + x].toDouble() }
                    output[outputOffset + x] = value.roundToInt().coerceIn(0, 255).toByte()
                }
            }
            yStart = yEnd
        }
        return output
    }

    /**
     * Experimental vertical-first tiled resize. The reference resize() remains unchanged.
     * Scratch stores only the source columns required by the horizontal second pass
     * for the current destination tile, across the tile's output rows.
     */
    fun resizeVerticalFirstTiled(
        input: ByteArray,
        sourceWidth: Int,
        sourceHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
        method: LumaResampling = LumaResampling.LANCZOS3,
        tileWidth: Int = 16,
        tileHeight: Int = 16,
        maxScratchElements: Long = 1_048_576L
    ): ByteArray {
        validateInput(input, sourceWidth, sourceHeight)
        require(targetWidth > 0 && targetHeight > 0)
        require(tileWidth > 0 && tileHeight > 0)
        require(maxScratchElements > 0L)
        val outputPixels = targetWidth.toLong() * targetHeight.toLong()
        require(outputPixels <= MAX_OUTPUT_PIXELS) { "Target image exceeds the safe output pixel limit" }
        val horizontalFirstPixels = targetWidth.toLong() * sourceHeight.toLong()
        val verticalFirstPixels = sourceWidth.toLong() * targetHeight.toLong()
        require(verticalFirstPixels < horizontalFirstPixels) {
            "Vertical-first tiled path is not the selected reference pass order"
        }
        if (targetWidth == sourceWidth && targetHeight == sourceHeight) return input.copyOf()

        val scaleX = sourceWidth.toDouble() / targetWidth
        val scaleY = sourceHeight.toDouble() / targetHeight
        // Any tile can be reduced to one output pixel; verify its largest exact
        // horizontal support before allocating the output buffer.
        val minimumScratch = TiledResizeSupport.maxRequiredSourceSpan(
            sourceWidth, targetWidth, scaleX, method
        ).toLong()
        require(minimumScratch <= maxScratchElements &&
            minimumScratch <= Int.MAX_VALUE.toLong()
        ) { "Scratch budget is too small for an exact output pixel" }
        val output = ByteArray(outputPixels.toInt())
        var scratch = FloatArray(0)
        var yStart = 0

        while (yStart < targetHeight) {
            var yEnd = TiledResizeSupport.boundedEnd(yStart, tileHeight, targetHeight)
            var xStart = 0
            while (xStart < targetWidth) {
                var xEnd = TiledResizeSupport.boundedEnd(xStart, tileWidth, targetWidth)
                var sourceColumns = TiledResizeSupport.requiredSourceRange(
                    sourceWidth, xStart, xEnd, scaleX, method
                )
                var requiredElements = TiledResizeSupport.scratchElements(
                    yEnd - yStart, sourceColumns.size
                )
                while (requiredElements > maxScratchElements &&
                    (yEnd - yStart > 1 || xEnd - xStart > 1)
                ) {
                    val tileRows = yEnd - yStart
                    val tileColumns = xEnd - xStart
                    if (tileRows >= tileColumns && tileRows > 1) {
                        yEnd = yStart + tileRows / 2
                    } else if (tileColumns > 1) {
                        xEnd = xStart + tileColumns / 2
                    } else {
                        yEnd = yStart + tileRows / 2
                    }
                    sourceColumns = TiledResizeSupport.requiredSourceRange(
                        sourceWidth, xStart, xEnd, scaleX, method
                    )
                    requiredElements = TiledResizeSupport.scratchElements(
                        yEnd - yStart, sourceColumns.size
                    )
                }
                require(requiredElements <= maxScratchElements &&
                    requiredElements <= Int.MAX_VALUE.toLong()
                ) { "Scratch budget is too small for one exact output pixel" }
                if (scratch.size < requiredElements.toInt()) {
                    scratch = FloatArray(requiredElements.toInt())
                }

                // First pass: vertical resampling for tile rows and required source columns.
                for (localX in 0 until sourceColumns.size) {
                    val sourceX = sourceColumns.first + localX
                    for (y in yStart until yEnd) {
                        val sourceY = (y + 0.5) * scaleY - 0.5
                        scratch[(y - yStart) * sourceColumns.size + localX] = sample(
                            sourceHeight, sourceY, method, scaleY
                        ) { sy -> unsigned(input[sy * sourceWidth + sourceX]) }.toFloat()
                    }
                }

                // Second pass: horizontal sampling uses global source-column coordinates.
                for (y in yStart until yEnd) {
                    val scratchRowOffset = (y - yStart) * sourceColumns.size
                    val outputOffset = y * targetWidth
                    for (x in xStart until xEnd) {
                        val sourceX = (x + 0.5) * scaleX - 0.5
                        val value = sample(
                            sourceWidth, sourceX, method, scaleX
                        ) { sx -> scratch[scratchRowOffset + sx - sourceColumns.first].toDouble() }
                        output[outputOffset + x] = value.roundToInt().coerceIn(0, 255).toByte()
                    }
                }
                xStart = xEnd
            }
            yStart = yEnd
        }
        return output
    }

    /** Conservative 5-point unsharp mask; thresholds are caller supplied. */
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
                    unsigned(input[index - 1]) + unsigned(input[index + 1]) +
                        unsigned(input[index - width]) + unsigned(input[index + width])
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
        sourcePerOutput: Double,
        valueAt: (Int) -> Double
    ): Double {
        val footprint = max(1.0, sourcePerOutput)
        val baseRadius = if (method == LumaResampling.BICUBIC) 2.0 else 3.0
        val radius = baseRadius * footprint
        val first = max(0, floor(coordinate - radius + 1.0).toInt())
        val last = min(length - 1, ceil(coordinate + radius).toInt())
        var weighted = 0.0
        var totalWeight = 0.0
        for (index in first..last) {
            val distance = (coordinate - index) / footprint
            val weight = if (method == LumaResampling.BICUBIC) {
                cubicWeight(distance)
            } else {
                lanczos3(distance)
            }
            weighted += valueAt(index) * weight
            totalWeight += weight
        }
        return if (abs(totalWeight) > 1e-12) weighted / totalWeight
        else valueAt(coordinate.roundToInt().coerceIn(0, length - 1))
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
