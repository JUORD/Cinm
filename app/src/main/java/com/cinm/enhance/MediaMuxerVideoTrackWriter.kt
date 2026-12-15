package com.cinm.enhance

import android.media.MediaCodec
import android.media.MediaCodec.BufferInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.nio.ByteBuffer

data class EncodedAudioSample(
    val presentationTimeUs: Long,
    val flags: Int,
    val data: ByteArray
)

/**
 * Writes encoded video and optional passthrough audio tracks to an MPEG-4
 * container. All desired tracks must be registered before start().
 */
class MediaMuxerVideoTrackWriter(
    outputPath: String
) : AutoCloseable {
    private val muxer = MediaMuxer(
        outputPath,
        MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
    )
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var started = false
    private var finished = false
    private var released = false

    fun addVideoTrack(format: MediaFormat) {
        checkUsable()
        check(!started) { "Tracks cannot be added after the muxer starts" }
        check(videoTrackIndex < 0) { "Muxer video track has already been added" }
        videoTrackIndex = muxer.addTrack(format)
    }

    fun addAudioTrack(format: MediaFormat) {
        checkUsable()
        check(!started) { "Tracks cannot be added after the muxer starts" }
        check(audioTrackIndex < 0) { "Muxer audio track has already been added" }
        audioTrackIndex = muxer.addTrack(format)
    }

    /**
     * Starts after every desired track format is known and registered.
     * A video track is mandatory; audio is optional.
     */
    fun start() {
        checkUsable()
        check(!started) { "Muxer has already started" }
        check(videoTrackIndex >= 0) { "A video track is required" }
        muxer.start()
        started = true
    }

    /** Compatibility helper for video-only export. */
    fun addVideoTrackAndStart(format: MediaFormat) {
        addVideoTrack(format)
        start()
    }

    fun writeVideoSample(sample: EncodedVideoSample) {
        check(started) { "Muxer must be started before writing samples" }
        check(videoTrackIndex >= 0) { "Muxer video track is unavailable" }
        writeSample(videoTrackIndex, sample.presentationTimeUs, sample.flags, sample.data)
    }

    fun writeAudioSample(sample: EncodedAudioSample) {
        check(started) { "Muxer must be started before writing samples" }
        check(audioTrackIndex >= 0) { "Muxer audio track has not been added" }
        writeSample(audioTrackIndex, sample.presentationTimeUs, sample.flags, sample.data)
    }

    /** Retained for callers of the original video-only writer API. */
    fun writeSample(sample: EncodedVideoSample) = writeVideoSample(sample)

    private fun writeSample(
        trackIndex: Int,
        presentationTimeUs: Long,
        flags: Int,
        data: ByteArray
    ) {
        checkUsable()
        require(presentationTimeUs >= 0L) {
            "Encoded sample timestamp must not be negative"
        }
        if (data.isEmpty()) return
        if ((flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) return

        val buffer = ByteBuffer.wrap(data)
        val info = BufferInfo().apply {
            set(
                0,
                data.size,
                presentationTimeUs,
                flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG.inv()
            )
        }
        muxer.writeSampleData(trackIndex, buffer, info)
    }

    /** Finalizes the MP4 container. */
    fun finish() {
        checkUsable()
        check(started) { "Cannot finalize an MP4 before the muxer starts" }
        try {
            muxer.stop()
            finished = true
        } finally {
            releaseMuxer()
        }
    }

    private fun checkUsable() {
        check(!released) { "Muxer writer is closed" }
        check(!finished) { "Muxer writer is already finalized" }
    }

    private fun releaseMuxer() {
        if (released) return
        released = true
        muxer.release()
    }

    override fun close() {
        if (released) return
        var failure: Throwable? = null
        if (started && !finished) {
            try {
                muxer.stop()
            } catch (error: Throwable) {
                failure = error
            }
        }
        try {
            releaseMuxer()
        } catch (error: Throwable) {
            if (failure == null) failure = error else failure.addSuppressed(error)
        }
        if (failure != null) throw failure
    }
}
