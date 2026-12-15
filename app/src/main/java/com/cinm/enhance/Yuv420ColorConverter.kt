package com.cinm.enhance

import kotlin.math.roundToInt

/** Matrix coefficients used to interpret 8-bit Y'CbCr samples. */
enum class YuvColorStandard(val kr: Double, val kb: Double) {
    BT601(0.2990, 0.1140),
    BT709(0.2126, 0.0722),
    BT2020(0.2627, 0.0593)
}

/** Quantization range signaled by the decoded video color metadata. */
enum class YuvColorRange {
    FULL,
    LIMITED
}

/** Must be selected from reliable stream/decoder color metadata, never guessed. */
data class YuvColorSpec(
    val standard: YuvColorStandard,
    val range: YuvColorRange
)

/**
 * Converts planar 8-bit 4:2:0 Y'CbCr into RGB24 rows.
 *
 * Rows are delivered synchronously and the same scratch array is reused after
 * each callback. A consumer that needs to retain a row must copy it. This avoids
 * allocating a second full-resolution RGB frame alongside the YUV planes.
 */
internal object Yuv420ColorConverter {
    private const val MAX_ROW_BYTES = 16_777_216L

    fun convertRows(
        frame: DecodedYuv420Frame,
        spec: YuvColorSpec,
        onRgbRow: (rowIndex: Int, rgb24: ByteArray, width: Int) -> Unit
    ) {
        require(frame.width > 0 && frame.height > 0) { "Frame dimensions must be positive" }
        val width = frame.width
        val height = frame.height
        val yCount = width.toLong() * height.toLong()
        val chromaWidth = (width.toLong() + 1L) / 2L
        val chromaHeight = (height.toLong() + 1L) / 2L
        val chromaCount = chromaWidth * chromaHeight
        require(yCount <= Int.MAX_VALUE && chromaCount <= Int.MAX_VALUE) {
            "Frame dimensions exceed addressable plane size"
        }
        require(frame.y.size.toLong() == yCount) { "Luma plane size does not match frame dimensions" }
        require(frame.u.size.toLong() == chromaCount && frame.v.size.toLong() == chromaCount) {
            "Chroma plane size does not match 4:2:0 frame dimensions"
        }
        val rowBytes = width.toLong() * 3L
        require(rowBytes <= MAX_ROW_BYTES && rowBytes <= Int.MAX_VALUE) {
            "RGB row exceeds the safe scratch-buffer limit"
        }

        val kr = spec.standard.kr
        val kb = spec.standard.kb
        val kg = 1.0 - kr - kb
        val rCr = 2.0 * (1.0 - kr)
        val bCb = 2.0 * (1.0 - kb)
        val gCb = 2.0 * kb * (1.0 - kb) / kg
        val gCr = 2.0 * kr * (1.0 - kr) / kg
        val limited = spec.range == YuvColorRange.LIMITED
        val rgb = ByteArray(rowBytes.toInt())

        for (y in 0 until height) {
            val chromaRow = (y / 2) * chromaWidth.toInt()
            val lumaRow = y * width
            for (x in 0 until width) {
                val yyRaw = frame.y[lumaRow + x].toInt() and 0xff
                val chromaIndex = chromaRow + x / 2
                val cbRaw = (frame.u[chromaIndex].toInt() and 0xff) - 128
                val crRaw = (frame.v[chromaIndex].toInt() and 0xff) - 128

                val yy: Double
                val cb: Double
                val cr: Double
                if (limited) {
                    yy = (yyRaw - 16) * (255.0 / 219.0)
                    cb = cbRaw * (255.0 / 224.0)
                    cr = crRaw * (255.0 / 224.0)
                } else {
                    yy = yyRaw.toDouble()
                    cb = cbRaw.toDouble()
                    cr = crRaw.toDouble()
                }

                val red = (yy + rCr * cr).roundToInt().coerceIn(0, 255)
                val green = (yy - gCb * cb - gCr * cr).roundToInt().coerceIn(0, 255)
                val blue = (yy + bCb * cb).roundToInt().coerceIn(0, 255)
                val out = x * 3
                rgb[out] = red.toByte()
                rgb[out + 1] = green.toByte()
                rgb[out + 2] = blue.toByte()
            }
            onRgbRow(y, rgb, width)
        }
    }
}
