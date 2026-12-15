package com.cinm.enhance

import java.nio.ByteBuffer

data class SampledLumaPlane(
    val pixels: ByteArray,
    val width: Int,
    val height: Int
)

/**
 * Copies a bounded luma sample from a strided Y plane.
 * All offsets are computed in Long before indexing the ByteBuffer.
 */
internal object LumaPlaneSampler {
    fun sample(
        buffer: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        maxWidth: Int = 160,
        maxHeight: Int = 90
    ): SampledLumaPlane {
        require(rowStride > 0 && pixelStride > 0) { "Plane strides must be positive" }
        require(cropLeft >= 0 && cropTop >= 0 && cropWidth > 0 && cropHeight > 0) {
            "Crop rectangle must be non-empty and non-negative"
        }
        require(maxWidth > 0 && maxHeight > 0) { "Sample limits must be positive" }

        val scale = minOf(
            1.0,
            maxWidth.toDouble() / cropWidth.toDouble(),
            maxHeight.toDouble() / cropHeight.toDouble()
        )
        // Keep the existing diagnostic minimum dimension behavior for tiny inputs.
        val sampleWidth = (cropWidth * scale).toInt().coerceAtLeast(3)
        val sampleHeight = (cropHeight * scale).toInt().coerceAtLeast(3)
        val pixels = ByteArray(Math.multiplyExact(sampleWidth, sampleHeight))
        val limit = buffer.limit().toLong()

        for (sampleY in 0 until sampleHeight) {
            val sourceY = cropTop.toLong() +
                (sampleY.toDouble() * cropHeight / sampleHeight).toLong()
            for (sampleX in 0 until sampleWidth) {
                val sourceX = cropLeft.toLong() +
                    (sampleX.toDouble() * cropWidth / sampleWidth).toLong()
                val offset = sourceY * rowStride.toLong() +
                    sourceX * pixelStride.toLong()
                require(offset >= 0L && offset < limit) {
                    "Luma plane buffer is too small for crop and stride layout"
                }
                pixels[sampleY * sampleWidth + sampleX] = buffer.get(offset.toInt())
            }
        }
        return SampledLumaPlane(pixels, sampleWidth, sampleHeight)
    }
}
