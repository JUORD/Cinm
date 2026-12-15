package com.cinm.enhance

import java.nio.ByteBuffer

/** Explicit byte layout for a configured byte-buffer YUV420 encoder input. */
enum class EncoderChromaLayout {
    PLANAR_U_THEN_V,
    INTERLEAVED_UV,
    INTERLEAVED_VU
}

/**
 * Strides and slice height must come from a verified encoder-specific adapter.
 * This class never guesses them from the visible frame dimensions.
 */
data class Yuv420EncoderBufferLayout(
    val yStride: Int,
    val sliceHeight: Int,
    val chromaStride: Int,
    val chromaLayout: EncoderChromaLayout
) {
    init {
        require(yStride > 0 && sliceHeight > 0 && chromaStride > 0) {
            "Encoder strides and slice height must be positive"
        }
    }
}

/**
 * Packs one canonical planar YUV420 frame into a caller-owned encoder input
 * ByteBuffer using an explicit configured layout. The destination's current
 * position is treated as its base offset and is left unchanged.
 *
 * Only active pixel samples are written; row/slice padding is left untouched.
 * The caller must initialize padding if its codec requires deterministic
 * padding bytes, and must queue the buffer only after a successful pack.
 */
internal object Yuv420EncoderBufferPacker {

    fun pack(
        frame: DecodedYuv420Frame,
        layout: Yuv420EncoderBufferLayout,
        destination: ByteBuffer
    ): Int {
        require(frame.width > 0 && frame.height > 0) {
            "Frame dimensions must be positive"
        }
        val width = frame.width
        val height = frame.height
        val chromaWidth = (width + 1) / 2
        val chromaHeight = (height + 1) / 2
        require(frame.y.size.toLong() == width.toLong() * height.toLong()) {
            "Luma plane size does not match frame dimensions"
        }
        val chromaSamples = chromaWidth.toLong() * chromaHeight.toLong()
        require(frame.u.size.toLong() == chromaSamples &&
            frame.v.size.toLong() == chromaSamples) {
            "Chroma plane size does not match frame dimensions"
        }
        require(layout.yStride >= width && layout.sliceHeight >= height) {
            "Luma stride and slice height are smaller than the frame"
        }

        val interleaved = layout.chromaLayout != EncoderChromaLayout.PLANAR_U_THEN_V
        val minChromaStride = if (interleaved) chromaWidth.toLong() * 2L else chromaWidth.toLong()
        require(layout.chromaStride.toLong() >= minChromaStride) {
            "Chroma stride is too small for the selected layout"
        }

        val yBytes: Long
        val chromaBytes: Long
        val requiredBytes: Long
        try {
            yBytes = Math.multiplyExact(layout.yStride.toLong(), layout.sliceHeight.toLong())
            chromaBytes = Math.multiplyExact(layout.chromaStride.toLong(), chromaHeight.toLong())
            requiredBytes = if (interleaved) {
                Math.addExact(yBytes, chromaBytes)
            } else {
                Math.addExact(yBytes, Math.multiplyExact(2L, chromaBytes))
            }
        } catch (_: ArithmeticException) {
            throw IllegalArgumentException("Encoder input layout size overflows")
        }
        require(requiredBytes <= Int.MAX_VALUE.toLong()) {
            "Encoder input layout exceeds addressable buffer size"
        }
        require(destination.remaining().toLong() >= requiredBytes) {
            "Encoder input buffer is too small for the configured layout"
        }

        val base = destination.position().toLong()
        val limit = destination.limit().toLong()
        require(base + requiredBytes <= limit) {
            "Encoder input buffer does not have enough writable capacity"
        }

        for (row in 0 until height) {
            val sourceOffset = row * width
            val targetOffset = base + row.toLong() * layout.yStride.toLong()
            for (column in 0 until width) {
                destination.put((targetOffset + column).toInt(), frame.y[sourceOffset + column])
            }
        }

        val chromaBase = base + yBytes
        for (row in 0 until chromaHeight) {
            val sourceOffset = row * chromaWidth
            val targetRow = chromaBase + row.toLong() * layout.chromaStride.toLong()
            for (column in 0 until chromaWidth) {
                val u = frame.u[sourceOffset + column]
                val v = frame.v[sourceOffset + column]
                when (layout.chromaLayout) {
                    EncoderChromaLayout.PLANAR_U_THEN_V -> {
                        destination.put((targetRow + column).toInt(), u)
                        destination.put((chromaBase + chromaBytes +
                            row.toLong() * layout.chromaStride + column).toInt(), v)
                    }
                    EncoderChromaLayout.INTERLEAVED_UV -> {
                        val offset = targetRow + column.toLong() * 2L
                        destination.put(offset.toInt(), u)
                        destination.put((offset + 1L).toInt(), v)
                    }
                    EncoderChromaLayout.INTERLEAVED_VU -> {
                        val offset = targetRow + column.toLong() * 2L
                        destination.put(offset.toInt(), v)
                        destination.put((offset + 1L).toInt(), u)
                    }
                }
            }
        }
        return requiredBytes.toInt()
    }
}
