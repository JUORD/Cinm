package com.cinm.enhance

/**
 * Identifies an encoded stream participating in timestamp interleaving.
 */
enum class MuxerSampleTrack {
    AUDIO,
    VIDEO
}

/** The next sample that is safe to write to the muxer. */
data class MuxerSampleOrder(
    val track: MuxerSampleTrack,
    val presentationTimeUs: Long
)

/**
 * Bounded ordering policy for a muxer receiving independently produced tracks.
 *
 * The caller may hold at most one pending sample per track. A sample is safe
 * to write only after every non-ended track has supplied its next timestamp.
 * This prevents writing an audio sample while an earlier video sample may
 * still be waiting in the encoder. Sample payloads remain owned by the caller.
 *
 * Calls are expected to be confined to one thread.
 */
class TimestampInterleavePolicy {
    private var pendingAudioPtsUs: Long? = null
    private var pendingVideoPtsUs: Long? = null
    private var lastAudioPtsUs: Long? = null
    private var lastVideoPtsUs: Long? = null
    private var audioEnded = false
    private var videoEnded = false

    fun offerAudio(presentationTimeUs: Long) {
        check(!audioEnded) { "Audio stream has already ended" }
        check(pendingAudioPtsUs == null) { "An audio sample is already pending" }
        validateTimestamp(presentationTimeUs, lastAudioPtsUs, "Audio")
        pendingAudioPtsUs = presentationTimeUs
        lastAudioPtsUs = presentationTimeUs
    }

    fun offerVideo(presentationTimeUs: Long) {
        check(!videoEnded) { "Video stream has already ended" }
        check(pendingVideoPtsUs == null) { "A video sample is already pending" }
        validateTimestamp(presentationTimeUs, lastVideoPtsUs, "Video")
        pendingVideoPtsUs = presentationTimeUs
        lastVideoPtsUs = presentationTimeUs
    }

    /** Marks a stream complete. A previously offered sample remains writable. */
    fun markAudioEndOfStream() {
        check(!audioEnded) { "Audio stream has already ended" }
        audioEnded = true
    }

    fun markVideoEndOfStream() {
        check(!videoEnded) { "Video stream has already ended" }
        videoEnded = true
    }

    /**
     * Returns the next globally ordered sample only when every active stream
     * has a pending timestamp. Equal timestamps are resolved video-first.
     */
    fun peekNext(): MuxerSampleOrder? {
        if (pendingAudioPtsUs == null && !audioEnded) return null
        if (pendingVideoPtsUs == null && !videoEnded) return null

        val audioPts = pendingAudioPtsUs
        val videoPts = pendingVideoPtsUs
        return when {
            audioPts == null && videoPts == null -> null
            audioPts == null -> MuxerSampleOrder(MuxerSampleTrack.VIDEO, videoPts!!)
            videoPts == null -> MuxerSampleOrder(MuxerSampleTrack.AUDIO, audioPts)
            videoPts <= audioPts -> MuxerSampleOrder(MuxerSampleTrack.VIDEO, videoPts)
            else -> MuxerSampleOrder(MuxerSampleTrack.AUDIO, audioPts)
        }
    }

    /** Releases the pending timestamp after its payload has been written. */
    fun markWritten(track: MuxerSampleTrack) {
        val next = peekNext()
            ?: throw IllegalStateException("No sample is currently safe to write")
        check(next.track == track) {
            "Expected " + next.track + " sample at " + next.presentationTimeUs +
                "us before " + track
        }
        when (track) {
            MuxerSampleTrack.AUDIO -> pendingAudioPtsUs = null
            MuxerSampleTrack.VIDEO -> pendingVideoPtsUs = null
        }
    }

    private fun validateTimestamp(
        timestampUs: Long,
        previousUs: Long?,
        streamName: String
    ) {
        require(timestampUs >= 0L) { "$streamName timestamp must not be negative" }
        require(previousUs == null || timestampUs >= previousUs) {
            "$streamName timestamps must be nondecreasing"
        }
    }
}
