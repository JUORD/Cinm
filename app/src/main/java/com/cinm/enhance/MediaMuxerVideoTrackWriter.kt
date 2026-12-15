package com.cinm.enhance

import android.media.MediaCodec
import android.media.MediaCodec.BufferInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.nio.ByteBuffer

/**
 * Writes one encoded video track to an MPEG-4 container.
 *
 * The muxer starts only after the encoder output format is available. The
 * caller must drain the encoder and deliver its format before any samples.
 * Audio tracks are intentionally not handled by this first muxer stage.
 */
class MediaMuxerVideoTrackWriter(
    outputPath: String
) : AutoCloseable {
    private val muxer = MediaMuxer(
        outputPath,
        MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
    )
    private var videoTrackIndex = -1
    private var started = false
    private var finished = false
    private var released = false

    fun addVideoTrackAndStart(format: MediaFormat) {
        checkUsable()
        check(!started) { "Muxer video track has already been added" }
        videoTrackIndex = muxer.addTrack(format)
        muxer.start()
        started = true
    }

    fun writeSample(sample: EncodedVideoSample) {
        checkUsable()
        check(started) { "Muxer must be started before writing samples" }
        require(sample.presentationTimeUs >= 0L) {
            "Encoded sample timestamp must not be negative"
        }
        if (sample.data.isEmpty()) return
        if ((sample.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) return

        val buffer = ByteBuffer.wrap(sample.data)
        val info = BufferInfo().apply {
            set(
                0,
                sample.data.size,
                sample.presentationTimeUs,
                sample.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG.inv()
            )
        }
        muxer.writeSampleData(videoTrackIndex, buffer, info)
    }

    /**
     * Finalizes the MP4 container. A video output format must have been added.
     */
    fun finish() {
        checkUsable()
        check(started) { "Cannot finalize an MP4 without a video track" }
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
