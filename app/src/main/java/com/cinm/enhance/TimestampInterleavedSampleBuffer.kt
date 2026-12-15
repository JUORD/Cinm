package com.cinm.enhance

/** A muxer sample whose payload remains owned by the bounded interleaving buffer. */
sealed class InterleavedMuxerSample {
    abstract val presentationTimeUs: Long

    data class Audio(val sample: EncodedAudioSample) : InterleavedMuxerSample() {
        override val presentationTimeUs: Long get() = sample.presentationTimeUs
    }

    data class Video(val sample: EncodedVideoSample) : InterleavedMuxerSample() {
        override val presentationTimeUs: Long get() = sample.presentationTimeUs
    }
}

/**
 * Couples encoded sample payloads to [TimestampInterleavePolicy].
 *
 * At most one audio and one video payload are retained. The caller writes the
 * sample returned by [peekNext] to the muxer, then calls [markWritten] only
 * after the write succeeds. A failed muxer write therefore leaves the payload
 * available for cleanup/diagnostics rather than silently discarding it.
 *
 * This class is single-thread-confined and does not own codecs or the muxer.
 */
class TimestampInterleavedSampleBuffer {
    private val policy = TimestampInterleavePolicy()
    private var pendingAudio: EncodedAudioSample? = null
    private var pendingVideo: EncodedVideoSample? = null

    fun offerAudio(sample: EncodedAudioSample) {
        check(pendingAudio == null) { "An audio payload is already pending" }
        policy.offerAudio(sample.presentationTimeUs)
        pendingAudio = sample
    }

    fun offerVideo(sample: EncodedVideoSample) {
        check(pendingVideo == null) { "A video payload is already pending" }
        policy.offerVideo(sample.presentationTimeUs)
        pendingVideo = sample
    }

    fun markAudioEndOfStream() = policy.markAudioEndOfStream()

    fun markVideoEndOfStream() = policy.markVideoEndOfStream()

    /** Returns the globally next safe payload without removing it. */
    fun peekNext(): InterleavedMuxerSample? {
        val order = policy.peekNext() ?: return null
        return when (order.track) {
            MuxerSampleTrack.AUDIO -> {
                val sample = checkNotNull(pendingAudio) {
                    "Audio timestamp is pending without its payload"
                }
                check(sample.presentationTimeUs == order.presentationTimeUs) {
                    "Audio payload timestamp does not match its ordering timestamp"
                }
                InterleavedMuxerSample.Audio(sample)
            }
            MuxerSampleTrack.VIDEO -> {
                val sample = checkNotNull(pendingVideo) {
                    "Video timestamp is pending without its payload"
                }
                check(sample.presentationTimeUs == order.presentationTimeUs) {
                    "Video payload timestamp does not match its ordering timestamp"
                }
                InterleavedMuxerSample.Video(sample)
            }
        }
    }

    /** Removes a payload only after the caller confirms its muxer write succeeded. */
    fun markWritten(track: MuxerSampleTrack) {
        val next = peekNext()
            ?: throw IllegalStateException("No sample is currently safe to write")
        check(
            (track == MuxerSampleTrack.AUDIO && next is InterleavedMuxerSample.Audio) ||
                (track == MuxerSampleTrack.VIDEO && next is InterleavedMuxerSample.Video)
        ) { "The requested track is not the next globally ordered sample" }

        policy.markWritten(track)
        when (track) {
            MuxerSampleTrack.AUDIO -> pendingAudio = null
            MuxerSampleTrack.VIDEO -> pendingVideo = null
        }
    }

    fun hasPendingAudio(): Boolean = pendingAudio != null

    fun hasPendingVideo(): Boolean = pendingVideo != null

    fun isEmpty(): Boolean = pendingAudio == null && pendingVideo == null
}
