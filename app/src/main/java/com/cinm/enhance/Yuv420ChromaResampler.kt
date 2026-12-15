package com.cinm.enhance

import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Resizes one packed 4:2:0 chroma plane using center-aligned bilinear sampling.
 * Chroma dimensions are ceil(lumaDimension / 2), including odd frame sizes.
 */
internal object Yuv420ChromaResampler {
    fun resize(
        source: ByteArray,
        sourceLumaWidth: Int,
        sourceLumaHeight: Int,
        targetLumaWidth: Int,
        targetLumaHeight: Int
    ): ByteArray {
        require(sourceLumaWidth > 0 && sourceLumaHeight > 0 &&
            targetLumaWidth > 0 && targetLumaHeight > 0
        ) { "Luma dimensions must be positive" }

        val sourceWidth = (sourceLumaWidth.toLong() + 1L) / 2L
        val sourceHeight = (sourceLumaHeight.toLong() + 1L) / 2L
        val targetWidth = (targetLumaWidth.toLong() + 1L) / 2L
        val targetHeight = (targetLumaHeight.toLong() + 1L) / 2L
        val sourceCount = sourceWidth * sourceHeight
        val targetCount = targetWidth * targetHeight
        require(sourceCount <= Int.MAX_VALUE && source.size.toLong() == sourceCount) {
            "Source chroma plane size does not match luma dimensions"
        }
        require(targetCount <= Int.MAX_VALUE) { "Target chroma plane is too large" }

        if (sourceWidth == targetWidth && sourceHeight == targetHeight) {
            return source.copyOf()
        }

        val output = ByteArray(targetCount.toInt())
        val sw = sourceWidth.toInt()
        val sh = sourceHeight.toInt()
        val tw = targetWidth.toInt()
        val th = targetHeight.toInt()

        for (y in 0 until th) {
            val sourceY = ((y + 0.5) * sh / th - 0.5).coerceIn(0.0, (sh - 1).toDouble())
            val y0 = floor(sourceY).toInt()
            val y1 = minOf(y0 + 1, sh - 1)
            val fy = sourceY - y0
            for (x in 0 until tw) {
                val sourceX = ((x + 0.5) * sw / tw - 0.5).coerceIn(0.0, (sw - 1).toDouble())
                val x0 = floor(sourceX).toInt()
                val x1 = minOf(x0 + 1, sw - 1)
                val fx = sourceX - x0

                val a = source[y0 * sw + x0].toInt() and 0xff
                val b = source[y0 * sw + x1].toInt() and 0xff
                val c = source[y1 * sw + x0].toInt() and 0xff
                val d = source[y1 * sw + x1].toInt() and 0xff
                val top = a + (b - a) * fx
                val bottom = c + (d - c) * fx
                output[y * tw + x] = (top + (bottom - top) * fy)
                    .roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return output
    }
}
