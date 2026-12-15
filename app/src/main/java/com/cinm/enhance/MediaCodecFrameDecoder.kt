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
    val meanLuma: Double,
    val laplacianVariance: Double,
    val meanGradient: Double,
    val motionDx: Double?,
    val motionDy: Double?,
    val motionMagnitude: Double?,
    val motionSad: Double?,
    val motionValidBlocks: Int?,
    val motionConfidence: Double?,
    val denseFlow: DenseFlowDiagnostics?,
    val blurAssessment: MotionBlurAssessment?,
    val directionalBlur: DirectionalBlurEstimate?
)

data class DecodeReport(
    val decoderName: String,
    val mime: String,
    val frames: List<DecodedFrameSample>,
    val reachedEndOfStream: Boolean
)

private data class LumaDiagnostics(
    val mean: Double,
    val laplacianVariance: Double,
    val meanGradient: Double,
    val sampledLuma: ByteArray,
    val sampleWidth: Int,
    val sampleHeight: Int
)

/**
 * Decodes a small bounded sample using Android MediaCodec.
 * Images are sampled and closed immediately; the whole video is never retained in RAM.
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
            var previousLuma: ByteArray? = null
            var previousWidth = 0
            var previousHeight = 0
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
                            codec.queueInputBuffer(
                                inputIndex, 0, sampleSize, presentationTimeUs,
                                extractor.sampleFlags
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
                                    val diagnostics = analyzeImageLuma(image)
                                    val prior = previousLuma
                                    val sameSize = prior != null &&
                                        previousWidth == diagnostics.sampleWidth &&
                                        previousHeight == diagnostics.sampleHeight
                                    val motion = if (sameSize) {
                                        NativeFrameAnalyzer.analyzeMotion(
                                            prior!!,
                                            diagnostics.sampledLuma,
                                            diagnostics.sampleWidth,
                                            diagnostics.sampleHeight
                                        )
                                    } else {
                                        null
                                    }
                                    val denseFlow = if (sameSize) {
                                        FarnebackFlowAnalyzer.analyze(
                                            prior!!,
                                            diagnostics.sampledLuma,
                                            diagnostics.sampleWidth,
                                            diagnostics.sampleHeight
                                        )
                                    } else {
                                        null
                                    }
                                    val blurAssessment = MotionBlurDetector.analyze(
                                        luma = diagnostics.sampledLuma,
                                        width = diagnostics.sampleWidth,
                                        height = diagnostics.sampleHeight,
                                        laplacianVariance = diagnostics.laplacianVariance,
                                        meanGradient = diagnostics.meanGradient,
                                        flow = denseFlow
                                    )
                                    val directionalBlur = DirectionalBlurEstimator.analyze(
                                        diagnostics.sampledLuma,
                                        diagnostics.sampleWidth,
                                        diagnostics.sampleHeight
                                    )
                                    samples.add(
                                        DecodedFrameSample(
                                            presentationTimeUs = info.presentationTimeUs,
                                            width = image.width,
                                            height = image.height,
                                            meanLuma = diagnostics.mean,
                                            laplacianVariance = diagnostics.laplacianVariance,
                                            meanGradient = diagnostics.meanGradient,
                                            motionDx = motion?.getOrNull(0),
                                            motionDy = motion?.getOrNull(1),
                                            motionMagnitude = motion?.getOrNull(2),
                                            motionSad = motion?.getOrNull(3),
                                            motionValidBlocks = motion?.getOrNull(4)?.toInt(),
                                            motionConfidence = motion?.getOrNull(5),
                                            denseFlow = denseFlow,
                                            blurAssessment = blurAssessment,
                                            directionalBlur = directionalBlur
                                        )
                                    )
                                    previousLuma = diagnostics.sampledLuma
                                    previousWidth = diagnostics.sampleWidth
                                    previousHeight = diagnostics.sampleHeight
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
                        // Decoder output format may differ from the compressed input format.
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

    private fun analyzeImageLuma(image: android.media.Image): LumaDiagnostics {
        require(image.planes.isNotEmpty()) { "Decoded image has no planes" }
        val plane = image.planes[0]
        val buffer = plane.buffer
        val crop = image.cropRect
        val sourceWidth = crop.width().coerceAtLeast(1)
        val sourceHeight = crop.height().coerceAtLeast(1)

        // Downsample to at most 160x90 before crossing JNI.
        val scale = minOf(
            1.0,
            160.0 / sourceWidth.toDouble(),
            90.0 / sourceHeight.toDouble()
        )
        val sampleWidth = (sourceWidth * scale).toInt().coerceAtLeast(3)
        val sampleHeight = (sourceHeight * scale).toInt().coerceAtLeast(3)
        val sampled = ByteArray(sampleWidth * sampleHeight)

        for (sampleY in 0 until sampleHeight) {
            val sourceY = crop.top +
                (sampleY.toDouble() * sourceHeight / sampleHeight).toInt()
            for (sampleX in 0 until sampleWidth) {
                val sourceX = crop.left +
                    (sampleX.toDouble() * sourceWidth / sampleWidth).toInt()
                val offset = sourceY * plane.rowStride + sourceX * plane.pixelStride
                if (offset < 0 || offset >= buffer.limit()) {
                    throw IOException("Decoded luma plane has an invalid stride")
                }
                sampled[sampleY * sampleWidth + sampleX] = buffer.get(offset)
            }
        }

        val values = NativeFrameAnalyzer.analyzeLuma(
            sampled, sampleWidth, sampleHeight
        )
        if (values.size < 3) {
            throw IOException("Native frame diagnostics returned incomplete data")
        }
        return LumaDiagnostics(
            mean = values[0],
            laplacianVariance = values[1],
            meanGradient = values[2],
            sampledLuma = sampled,
            sampleWidth = sampleWidth,
            sampleHeight = sampleHeight
        )
    }
}
