package com.cinm.enhance

import android.media.MediaCodec
import android.media.MediaFormat
import java.nio.ByteBuffer

data class EncodedVideoSample(
    val presentationTimeUs: Long,
    val flags: Int,
    val data: ByteArray
)

data class EncoderDrainReport(
    val outputFormatChanged: Boolean,
    val samplesDelivered: Int,
    val endOfStreamReached: Boolean
)

/**
 * Single-thread-confined MediaCodec video encoder session.
 * The caller owns muxing and must add the output track only after receiving
 * the encoder output format. This class does not create files or preserve audio.
 */
class MediaCodecVideoEncoderSession private constructor(
    private val codec: MediaCodec,
    val config: VideoExportConfig,
    val adapter: EncoderInputAdapterDescriptor
) : AutoCloseable {

    private val timestamps = ExportTimestampSequencer(config.frameRate)
    private var lastQueuedPresentationTimeUs: Long? = null
    private var inputEosSignaled = false
    private var outputEosReached = false
    private var closed = false

    fun queueFrame(
        frame: DecodedYuv420Frame,
        sourcePresentationTimeUs: Long,
        timeoutUs: Long = DEFAULT_TIMEOUT_US
    ): Boolean {
        checkUsable()
        check(!inputEosSignaled) { "Encoder input EOS has already been signaled" }
        require(timeoutUs >= 0L) { "Input timeout must not be negative" }

        // Validate before dequeuing so malformed timestamps cannot strand an input slot.
        timestamps.validateNext(sourcePresentationTimeUs)
        val inputIndex = codec.dequeueInputBuffer(timeoutUs)
        if (inputIndex < 0) return false

        try {
            val outputPts = timestamps.next(sourcePresentationTimeUs)
            MediaCodecYuv420ImageInputAdapter.queueFrame(
                codec = codec,
                inputIndex = inputIndex,
                frame = frame,
                presentationTimeUs = outputPts
            )
            lastQueuedPresentationTimeUs = outputPts
            return true
        } catch (error: Throwable) {
            closeAfterFailure(error)
            throw error
        }
    }

    fun signalEndOfInput(timeoutUs: Long = DEFAULT_TIMEOUT_US): Boolean {
        checkUsable()
        if (inputEosSignaled) return true
        require(timeoutUs >= 0L) { "Input timeout must not be negative" }

        val inputIndex = codec.dequeueInputBuffer(timeoutUs)
        if (inputIndex < 0) return false

        val previous = lastQueuedPresentationTimeUs
        val eosPts = if (previous == null) 0L
        else Math.addExact(previous, 1_000_000L / config.frameRate)

        try {
            codec.queueInputBuffer(
                inputIndex, 0, 0, eosPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM
            )
            inputEosSignaled = true
            return true
        } catch (error: Throwable) {
            closeAfterFailure(error)
            throw error
        }
    }

    fun drain(
        timeoutUs: Long = DEFAULT_TIMEOUT_US,
        onOutputFormat: (MediaFormat) -> Unit,
        onEncodedSample: (EncodedVideoSample) -> Unit
    ): EncoderDrainReport {
        checkUsable()
        require(timeoutUs >= 0L) { "Output timeout must not be negative" }
        if (outputEosReached) return EncoderDrainReport(false, 0, true)

        val info = MediaCodec.BufferInfo()
        return when (val outputIndex = codec.dequeueOutputBuffer(info, timeoutUs)) {
            MediaCodec.INFO_TRY_AGAIN_LATER ->
                EncoderDrainReport(false, 0, false)
            MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                onOutputFormat(codec.outputFormat)
                EncoderDrainReport(true, 0, false)
            }
            MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED ->
                EncoderDrainReport(false, 0, false)
            else -> {
                if (outputIndex < 0) return EncoderDrainReport(false, 0, false)
                var delivered = 0
                try {
                    if (info.size > 0) {
                        val outputBuffer: ByteBuffer = codec.getOutputBuffer(outputIndex)
                            ?: throw IllegalStateException("Encoder output buffer is unavailable")
                        val data = EncodedVideoOutputBufferCopier.copy(
                            outputBuffer, info.offset, info.size
                        )
                        onEncodedSample(
                            EncodedVideoSample(info.presentationTimeUs, info.flags, data)
                        )
                        delivered = 1
                    }
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputEosReached = true
                    }
                } finally {
                    codec.releaseOutputBuffer(outputIndex, false)
                }
                EncoderDrainReport(false, delivered, outputEosReached)
            }
        }
    }

    fun isInputEosSignaled(): Boolean = inputEosSignaled
    fun isOutputEosReached(): Boolean = outputEosReached

    private fun checkUsable() {
        check(!closed) { "Encoder session is closed" }
    }

    private fun closeAfterFailure(original: Throwable) {
        try {
            close()
        } catch (closeError: Throwable) {
            original.addSuppressed(closeError)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            codec.stop()
        } catch (_: Exception) {
            // Codec may no longer be stoppable after a failed operation.
        } finally {
            codec.release()
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_US = 10_000L

        fun create(
            snapshot: VideoEncoderCapabilitySnapshot,
            config: VideoExportConfig,
            preferredColorFormats: List<Int> = listOf(
                android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
        ): MediaCodecVideoEncoderSession {
            val decision = EncoderInputFormatPolicy.select(
                snapshot = snapshot,
                config = config,
                adapters = EncoderInputAdapterRegistry.available(),
                preferredColorFormats = preferredColorFormats
            )
            val selected = decision as? EncoderInputFormatDecision.Selected
                ?: throw IllegalArgumentException(
                    "No supported encoder input adapter for ${snapshot.codecName}: $decision"
                )

            val codec = MediaCodec.createByCodecName(snapshot.codecName)
            try {
                val format = MediaFormat.createVideoFormat(
                    config.mimeType, config.width, config.height
                ).apply {
                    setInteger(MediaFormat.KEY_BIT_RATE, config.bitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, config.frameRate)
                    setInteger(
                        MediaFormat.KEY_I_FRAME_INTERVAL,
                        config.iFrameIntervalSeconds
                    )
                    setInteger(
                        MediaFormat.KEY_COLOR_FORMAT,
                        selected.adapter.colorFormat
                    )
                }
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                return MediaCodecVideoEncoderSession(codec, config, selected.adapter)
            } catch (error: Throwable) {
                try {
                    codec.release()
                } catch (releaseError: Throwable) {
                    error.addSuppressed(releaseError)
                }
                throw error
            }
        }
    }
}
