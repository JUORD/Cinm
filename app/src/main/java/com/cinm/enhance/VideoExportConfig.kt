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
 * Validates and preserves the source presentation timeline for video encoding.
 *
 * Audio passthrough retains source timestamps, so silently repairing a duplicate
 * or regressing video timestamp would move video relative to audio. Export instead
 * rejects a non-increasing video timeline; callers must not alter only one track.
 */
internal class ExportTimestampSequencer(frameRate: Int) {
    init {
        require(frameRate in 1..120) { "Frame rate must be between 1 and 120 fps" }
    }

    private var previousPtsUs: Long? = null

    fun validateNext(sourcePresentationTimeUs: Long) {
        require(sourcePresentationTimeUs >= 0L) {
            "Source presentation timestamp must not be negative"
        }
        val previous = previousPtsUs
        require(previous == null || sourcePresentationTimeUs > previous) {
            "Video presentation timestamps must be strictly increasing to preserve A/V sync"
        }
    }

    fun next(sourcePresentationTimeUs: Long): Long {
        validateNext(sourcePresentationTimeUs)
        previousPtsUs = sourcePresentationTimeUs
        return sourcePresentationTimeUs
    }
}
