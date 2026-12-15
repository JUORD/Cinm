package com.cinm.enhance

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException
import java.nio.ByteBuffer

/** Result of probing optional source audio for MP4 passthrough. */
sealed class AudioTrackReaderOpenResult {
    object NoAudioTrack : AudioTrackReaderOpenResult()
    data class Ready(val reader: MediaExtractorAudioTrackReader) : AudioTrackReaderOpenResult()
    data class Unsupported(val reason: String) : AudioTrackReaderOpenResult()
}

/**
 * Streams compressed AAC access units from a source.
 * The reader owns its extractor and retains only one bounded sample at a time.
 */
class MediaExtractorAudioTrackReader private constructor(
    private val extractor: MediaExtractor,
    val format: MediaFormat,
    maxSampleBytes: Int
) : AutoCloseable {
    private val sampleBuffer: ByteBuffer =
        ByteBuffer.allocate(resolveInitialCapacity(format, maxSampleBytes))
    private var closed = false
    private var endOfStream = false

    companion object {
        /**
         * Opens the first audio track only when it is supported for MP4 passthrough.
         * A source without audio is a normal optional-audio result, not an error.
         * Every non-ready result releases the probe extractor.
         */
        @JvmStatic
        @JvmOverloads
        fun openIfSupported(
            context: Context,
            uri: Uri,
            maxSampleBytes: Int = AudioSampleBufferPolicy.DEFAULT_MAX_SAMPLE_BYTES
        ): AudioTrackReaderOpenResult {
            AudioSampleBufferPolicy.validateLimit(maxSampleBytes)
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                var selectedTrack = -1
                var selectedFormat: MediaFormat? = null
                for (index in 0 until extractor.trackCount) {
                    val candidate = extractor.getTrackFormat(index)
                    val mime = candidate.getString(MediaFormat.KEY_MIME)
                    if (mime?.startsWith("audio/") == true) {
                        selectedTrack = index
                        selectedFormat = candidate
                        break
                    }
                }

                if (selectedTrack < 0 || selectedFormat == null) {
                    extractor.release()
                    return AudioTrackReaderOpenResult.NoAudioTrack
                }

                when (val decision = AudioTrackPassthroughPolicy.evaluate(
                    hasAudioTrack = true,
                    mimeType = selectedFormat.getString(MediaFormat.KEY_MIME)
                )) {
                    AudioPassthroughDecision.NoAudioTrack -> {
                        extractor.release()
                        return AudioTrackReaderOpenResult.NoAudioTrack
                    }
                    is AudioPassthroughDecision.Unsupported -> {
                        extractor.release()
                        return AudioTrackReaderOpenResult.Unsupported(decision.reason)
                    }
                    is AudioPassthroughDecision.Supported -> Unit
                }

                val capacity = AudioSampleBufferPolicy.resolveCapacity(
                    if (selectedFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        selectedFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                    } else 0,
                    maxSampleBytes
                )
                extractor.selectTrack(selectedTrack)
                // Constructor allocation is bounded and prevalidated above.
                check(capacity > 0)
                return AudioTrackReaderOpenResult.Ready(
                    MediaExtractorAudioTrackReader(extractor, selectedFormat, maxSampleBytes)
                )
            } catch (error: Throwable) {
                try {
                    extractor.release()
                } catch (releaseError: Throwable) {
                    error.addSuppressed(releaseError)
                }
                throw error
            }
        }

        private fun resolveInitialCapacity(format: MediaFormat, maxSampleBytes: Int): Int {
            AudioSampleBufferPolicy.validateLimit(maxSampleBytes)
            val declaredMax = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else 0
            return AudioSampleBufferPolicy.resolveCapacity(declaredMax, maxSampleBytes)
        }
    }

    /** Returns the next copied compressed sample, or null at end of track. */
    fun readNext(): EncodedAudioSample? {
        check(!closed) { "Audio track reader is closed" }
        if (endOfStream) return null

        if (extractor.sampleTrackIndex < 0) {
            endOfStream = true
            return null
        }
        val sampleFlags = extractor.sampleFlags
        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0) {
            throw IOException("Encrypted audio samples are not supported")
        }
        val presentationTimeUs = extractor.sampleTime
        if (presentationTimeUs < 0L) {
            throw IOException("Audio sample has an invalid presentation timestamp")
        }

        sampleBuffer.clear()
        val size = try {
            extractor.readSampleData(sampleBuffer, 0)
        } catch (error: RuntimeException) {
            throw IOException("Audio sample exceeds or violates the bounded sample buffer", error)
        }
        if (size < 0) {
            endOfStream = true
            return null
        }
        if (size > sampleBuffer.capacity()) {
            throw IOException("Audio sample exceeds the configured sample buffer limit")
        }

        sampleBuffer.position(0)
        sampleBuffer.limit(size)
        val data = ByteArray(size)
        sampleBuffer.get(data)
        extractor.advance()
        // Extractor flags are not MediaCodec BufferInfo flags.
        return EncodedAudioSample(presentationTimeUs, 0, data)
    }

    override fun close() {
        if (closed) return
        closed = true
        extractor.release()
    }
}

/** Pure bounded-allocation policy for the compressed audio sample buffer. */
internal object AudioSampleBufferPolicy {
    const val DEFAULT_INITIAL_SAMPLE_BYTES = 1_048_576
    const val DEFAULT_MAX_SAMPLE_BYTES = 16_777_216

    fun validateLimit(maxSampleBytes: Int) {
        require(maxSampleBytes in 1..DEFAULT_MAX_SAMPLE_BYTES) {
            "Maximum audio sample size must be between 1 byte and 16 MiB"
        }
    }

    fun resolveCapacity(declaredMaxBytes: Int, maxSampleBytes: Int): Int {
        validateLimit(maxSampleBytes)
        require(declaredMaxBytes >= 0) { "Declared maximum sample size cannot be negative" }
        val requested = if (declaredMaxBytes == 0) DEFAULT_INITIAL_SAMPLE_BYTES else declaredMaxBytes
        require(requested <= maxSampleBytes) {
            "Declared audio sample size exceeds the configured memory limit"
        }
        return requested
    }
}
