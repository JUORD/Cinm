package com.cinm.enhance

import java.nio.ByteBuffer

/**
 * Writable view of one MediaCodec input Image plane.
 * The buffer's current position is the base offset; row/pixel strides are
 * taken directly from Image.Plane and are never inferred.
 */
data class EncoderImagePlane(
    val buffer: ByteBuffer,
    val rowStride: Int,
    val pixelStride: Int
)

/**
 * Copies one canonical planar YUV420 frame into the writable planes of an
 * encoder input Image. This is intended for COLOR_FormatYUV420Flexible input.
 *
 * All three plane layouts and capacities are validated before any sample is
 * written. Absolute writes preserve each ByteBuffer position and honor
 * independent row/pixel strides, including interleaved chroma views.
 */
internal object Yuv420ImagePlaneWriter {

    fun write(
        frame: DecodedYuv420Frame,
        yPlane: EncoderImagePlane,
        uPlane: EncoderImagePlane,
        vPlane: EncoderImagePlane
    ): Int {
        require(frame.width > 0 && frame.height > 0) {
            "Frame dimensions must be positive"
        }
        val width = frame.width
        val height = frame.height
        val chromaWidth = (width + 1) / 2
        val chromaHeight = (height + 1) / 2
        val yCount = width.toLong() * height.toLong()
        val chromaCount = chromaWidth.toLong() * chromaHeight.toLong()
        require(yCount <= Int.MAX_VALUE.toLong() &&
            frame.y.size.toLong() == yCount) {
            "Luma plane size does not match frame dimensions"
        }
        require(chromaCount <= Int.MAX_VALUE.toLong() &&
            frame.u.size.toLong() == chromaCount &&
            frame.v.size.toLong() == chromaCount) {
            "Chroma plane size does not match frame dimensions"
        }

        validate(yPlane, width, height)
        validate(uPlane, chromaWidth, chromaHeight)
        validate(vPlane, chromaWidth, chromaHeight)

        copy(frame.y, width, height, yPlane)
        copy(frame.u, chromaWidth, chromaHeight, uPlane)
        copy(frame.v, chromaWidth, chromaHeight, vPlane)
        return (yCount + 2L * chromaCount).toInt()
    }

    private fun validate(plane: EncoderImagePlane, width: Int, height: Int) {
        require(width > 0 && height > 0) { "Plane dimensions must be positive" }
        require(plane.rowStride > 0 && plane.pixelStride > 0) {
            "Plane strides must be positive"
        }
        require(!plane.buffer.isReadOnly) { "Encoder input plane is read-only" }

        val rowSpan = (width.toLong() - 1L) * plane.pixelStride.toLong() + 1L
        require(rowSpan <= plane.rowStride.toLong()) {
            "Plane row stride is too small for its pixel stride"
        }
        val base = plane.buffer.position().toLong()
        val lastOffset = base +
            (height.toLong() - 1L) * plane.rowStride.toLong() +
            (width.toLong() - 1L) * plane.pixelStride.toLong()
        require(lastOffset >= base && lastOffset < plane.buffer.limit().toLong()) {
            "Encoder input plane buffer is too small for its stride layout"
        }
    }

    private fun copy(
        samples: ByteArray,
        width: Int,
        height: Int,
        plane: EncoderImagePlane
    ) {
        val base = plane.buffer.position().toLong()
        for (row in 0 until height) {
            val sourceOffset = row * width
            val targetRow = base + row.toLong() * plane.rowStride.toLong()
            for (column in 0 until width) {
                val target = targetRow + column.toLong() * plane.pixelStride.toLong()
                plane.buffer.put(target.toInt(), samples[sourceOffset + column])
            }
        }
    }
}
