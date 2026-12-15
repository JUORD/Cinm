package com.cinm.enhance

import java.nio.ByteBuffer

/** Canonical planar 4:2:0 frame: full-resolution Y and ceil(width/2) x ceil(height/2) U/V. */
data class DecodedYuv420Frame(
    val width: Int,
    val height: Int,
    val y: ByteArray,
    val u: ByteArray,
    val v: ByteArray
)

/**
 * Copies Android YUV_420_888 planes into tightly packed planar Y/U/V arrays.
 * Plane layouts may be planar or semiplanar; rowStride, pixelStride and each
 * ByteBuffer's current position are honored independently. Chroma crop origin
 * must be even to avoid ambiguous chroma siting for odd-origin crops.
 */
internal object Yuv420PlaneSampler {
    private const val MAX_LUMA_PIXELS = 16_777_216L
    private const val MAX_TOTAL_SAMPLES = 25_165_824L

    fun sample(
        yBuffer: ByteBuffer,
        yRowStride: Int,
        yPixelStride: Int,
        uBuffer: ByteBuffer,
        uRowStride: Int,
        uPixelStride: Int,
        vBuffer: ByteBuffer,
        vRowStride: Int,
        vPixelStride: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int
    ): DecodedYuv420Frame {
        require(cropLeft >= 0 && cropTop >= 0 && cropWidth > 0 && cropHeight > 0) {
            "Crop rectangle must be non-empty and non-negative"
        }
        require(cropLeft % 2 == 0 && cropTop % 2 == 0) {
            "YUV 4:2:0 crop origin must be chroma-aligned (even left/top)"
        }

        val yCount = cropWidth.toLong() * cropHeight.toLong()
        require(yCount <= MAX_LUMA_PIXELS && yCount <= Int.MAX_VALUE.toLong()) {
            "Y plane exceeds the safe pixel limit"
        }
        val chromaWidth = ((cropWidth.toLong() + 1L) / 2L).toInt()
        val chromaHeight = ((cropHeight.toLong() + 1L) / 2L).toInt()
        val chromaCount = chromaWidth.toLong() * chromaHeight.toLong()
        val total = yCount + 2L * chromaCount
        require(total <= MAX_TOTAL_SAMPLES && total <= Int.MAX_VALUE.toLong()) {
            "YUV frame exceeds the safe total sample limit"
        }

        val y = copyPlane(
            yBuffer, yRowStride, yPixelStride,
            cropLeft, cropTop, cropWidth, cropHeight
        )
        val chromaLeft = cropLeft / 2
        val chromaTop = cropTop / 2
        val u = copyPlane(
            uBuffer, uRowStride, uPixelStride,
            chromaLeft, chromaTop, chromaWidth, chromaHeight
        )
        val v = copyPlane(
            vBuffer, vRowStride, vPixelStride,
            chromaLeft, chromaTop, chromaWidth, chromaHeight
        )

        return DecodedYuv420Frame(cropWidth, cropHeight, y, u, v)
    }

    private fun copyPlane(
        buffer: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        cropLeft: Int,
        cropTop: Int,
        width: Int,
        height: Int
    ): ByteArray {
        require(rowStride > 0 && pixelStride > 0) { "Plane strides must be positive" }
        val count = width.toLong() * height.toLong()
        require(count <= Int.MAX_VALUE.toLong()) { "Plane is too large" }
        val output = ByteArray(count.toInt())
        val baseOffset = buffer.position().toLong()
        val limit = buffer.limit().toLong()

        for (y in 0 until height) {
            val sourceY = cropTop.toLong() + y.toLong()
            for (x in 0 until width) {
                val sourceX = cropLeft.toLong() + x.toLong()
                val offset = baseOffset + sourceY * rowStride.toLong() +
                    sourceX * pixelStride.toLong()
                require(offset >= baseOffset && offset < limit) {
                    "YUV plane buffer is too small for crop and stride layout"
                }
                output[y * width + x] = buffer.get(offset.toInt())
            }
        }
        return output
    }
}
