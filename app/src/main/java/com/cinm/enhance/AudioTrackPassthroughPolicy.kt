package com.cinm.enhance

/**
 * Explicitly decides whether a source audio track can be copied into an MP4
 * container without decoding or re-encoding.
 *
 * MediaMuxer MP4 passthrough is deliberately limited to AAC (audio/mp4a-latm).
 * Other codecs must not be passed through optimistically: they may be rejected
 * by the muxer or produce an invalid output file.
 */
internal sealed class AudioPassthroughDecision {
    data object NoAudioTrack : AudioPassthroughDecision()
    data class Supported(val mimeType: String) : AudioPassthroughDecision()
    data class Unsupported(val reason: String) : AudioPassthroughDecision()
}

internal object AudioTrackPassthroughPolicy {
    const val AAC_MIME = "audio/mp4a-latm"

    fun evaluate(hasAudioTrack: Boolean, mimeType: String?): AudioPassthroughDecision {
        if (!hasAudioTrack) return AudioPassthroughDecision.NoAudioTrack

        val normalizedMime = mimeType?.trim()?.lowercase()
        if (normalizedMime.isNullOrEmpty()) {
            return AudioPassthroughDecision.Unsupported("Audio track MIME type is missing")
        }

        return if (normalizedMime == AAC_MIME) {
            AudioPassthroughDecision.Supported(AAC_MIME)
        } else {
            AudioPassthroughDecision.Unsupported(
                "MP4 audio passthrough is not enabled for $normalizedMime; AAC is required"
            )
        }
    }
}
