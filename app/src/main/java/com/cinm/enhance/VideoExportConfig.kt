package com.cinm.enhance

/**
 * Codec-independent request for a future video export.
 *
 * This describes the requested output only. A MediaCodec encoder must still
 * negotiate and validate the actual size, color format, bitrate mode and
 * supported profile/level before any output file is created.
 */
data class VideoExportConfig(
    val mimeType: String,
    val width: Int,
    val height: Int,
    val bitrate: Int,
    val frameRate: Int,
    val iFrameIntervalSeconds: Int = 2
) {
    init {
        require(mimeType.startsWith("video/") && mimeType.length > "video/".length) {
            "A video encoder MIME type is required"
        }
        require(width > 0 && height > 0) { "Output dimensions must be positive" }
        val pixels = width.toLong() * height.toLong()
        require(pixels <= MAX_FRAME_PIXELS) {
            "Output frame exceeds the safe pixel limit"
        }
        require(bitrate > 0) { "Bitrate must be positive" }
        require(frameRate in 1..120) { "Frame rate must be between 1 and 120 fps" }
        require(iFrameIntervalSeconds in 1..30) {
            "I-frame interval must be between 1 and 30 seconds"
        }
    }

    companion object {
        const val MAX_FRAME_PIXELS = 16_777_216L
    }
}

/**
 * Produces strictly increasing encoder presentation timestamps.
 *
 * Valid increasing source timestamps are preserved exactly. A duplicate or
 * regressing timestamp is advanced by one nominal frame duration. This avoids
 * submitting non-monotonic timestamps to encoders while retaining real source
 * timing whenever it is valid.
 */
internal class ExportTimestampSequencer(frameRate: Int) {
    private val frameDurationUs: Long
    private var previousPtsUs: Long? = null

    init {
        require(frameRate in 1..120) { "Frame rate must be between 1 and 120 fps" }
        frameDurationUs = 1_000_000L / frameRate
    }

    fun next(sourcePresentationTimeUs: Long): Long {
        require(sourcePresentationTimeUs >= 0L) {
            "Source presentation timestamp must not be negative"
        }
        val previous = previousPtsUs
        val result = when {
            previous == null -> sourcePresentationTimeUs
            sourcePresentationTimeUs > previous -> sourcePresentationTimeUs
            else -> Math.addExact(previous, frameDurationUs)
        }
        previousPtsUs = result
        return result
    }
}
