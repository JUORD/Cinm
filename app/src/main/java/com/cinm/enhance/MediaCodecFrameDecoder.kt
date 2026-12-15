package com.cinm.enhance

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException

data class DecodedFrameSample(
    val presentationTimeUs: Long,
    val width: Int,
    val height: Int,
    val meanLuma: Double
)

data class DecodeReport(
    val decoderName: String,
    val mime: String,
    val frames: List<DecodedFrameSample>,
    val reachedEndOfStream: Boolean
)

/**
 * Decodes a small bounded sample using Android MediaCodec.
 * Images are inspected and closed immediately; the whole video is never retained in RAM.
 */
class MediaCodecFrameDecoder(private val context: Context) {

    fun decodeSample(uri: Uri, maxFrames: Int = 5): DecodeReport {
        require(maxFrames in 1..30) { "maxFrames must be between 1 and 30" }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        try {
            extractor.setDataSource(context, uri, null)

            var selectedFormat: MediaFormat? = null
            var selectedTrack = -1

            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    selectedFormat = format
                    selectedTrack = index
                    break
                }
            }

            val format = selectedFormat ?: throw IOException("No video track found")
            val mime = format.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("Video MIME type is missing")

            extractor.selectTrack(selectedTrack)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val decoderName = codec.name
            val info = MediaCodec.BufferInfo()
            val samples = ArrayList<DecodedFrameSample>(maxFrames)
            var inputEos = false
            var outputEos = false
            var iterations = 0

            while (!outputEos && samples.size < maxFrames && iterations < 20_000) {
                iterations++

                if (!inputEos) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                            ?: throw IOException("Decoder input buffer unavailable")
                        inputBuffer.clear()

                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, 0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEos = true
                        } else {
                            val presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                            val flags = extractor.sampleFlags
                            codec.queueInputBuffer(
                                inputIndex, 0, sampleSize, presentationTimeUs, flags
                            )
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outputIndex >= 0 -> {
                        if (info.size > 0) {
                            val image = codec.getOutputImage(outputIndex)
                            if (image != null) {
                                try {
                                    samples.add(
                                        DecodedFrameSample(
                                            presentationTimeUs = info.presentationTimeUs,
                                            width = image.width,
                                            height = image.height,
                                            meanLuma = calculateMeanLuma(image)
                                        )
                                    )
                                } finally {
                                    image.close()
                                }
                            }
                        }

                        outputEos =
                            (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        // The decoder may report its actual output format here.
                    }
                }
            }

            if (iterations >= 20_000 && samples.isEmpty()) {
                throw IOException("Decoder did not produce a frame")
            }

            return DecodeReport(
                decoderName = decoderName,
                mime = mime,
                frames = samples.toList(),
                reachedEndOfStream = outputEos
            )
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
                // A codec that failed during configure/start may not be stoppable.
            }
            try {
                codec?.release()
            } catch (_: Exception) {
                // Continue releasing the extractor.
            }
            extractor.release()
        }
    }

    private fun calculateMeanLuma(image: android.media.Image): Double {
        require(image.planes.isNotEmpty()) { "Decoded image has no planes" }
        val plane = image.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val crop = image.cropRect

        val width = crop.width().coerceAtLeast(1)
        val height = crop.height().coerceAtLeast(1)
        val targetSamples = 4096
        val step = kotlin.math.sqrt(
            (width.toDouble() * height.toDouble()) / targetSamples
        ).toInt().coerceAtLeast(1)

        var total = 0L
        var count = 0L
        var y = crop.top
        while (y < crop.bottom) {
            var x = crop.left
            while (x < crop.right) {
                val offset = y * rowStride + x * pixelStride
                if (offset >= 0 && offset < buffer.limit()) {
                    total += (buffer.get(offset).toInt() and 0xFF)
                    count++
                }
                x += step
            }
            y += step
        }
        return if (count == 0L) 0.0 else total.toDouble() / count.toDouble()
    }
}
