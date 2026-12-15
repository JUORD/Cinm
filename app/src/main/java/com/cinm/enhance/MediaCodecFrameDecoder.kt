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


/** One full-resolution luma frame copied out of a decoder Image. */
data class DecodedLumaFrame(
    val index: Int,
    val presentationTimeUs: Long,
    val width: Int,
    val height: Int,
    val pixels: ByteArray
)

data class LumaDecodeReport(
    val decoderName: String,
    val mime: String,
    val framesDecoded: Int,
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
    companion object {
        /** 5,000 idle iterations at 10 ms dequeue timeouts bound a stalled decoder. */
        private const val MAX_CONSECUTIVE_STALLS = 5_000
    }

    /**
     * Streams full-resolution luma frames to the caller without retaining a frame list.
     * Each frame is copied while its MediaCodec Image is valid; the callback runs
     * synchronously and should not retain more frames than its memory budget allows.
     */
    fun decodeLumaFrames(
        uri: Uri,
        maxFrames: Int = 300,
        onFrame: (DecodedLumaFrame) -> Unit
    ): LumaDecodeReport {
        require(maxFrames in 1..10_000) { "maxFrames must be between 1 and 10000" }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var selectedFormat: MediaFormat? = null
            var selectedTrack = -1
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val trackMime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (trackMime.startsWith("video/")) {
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
            var framesDecoded = 0
            var inputEos = false
            var outputEos = false
            var iterations = 0

            while (!outputEos && framesDecoded < maxFrames && iterations < 100_000) {
                iterations++
                if (!inputEos) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                            ?: throw IOException("Decoder input buffer unavailable")
                        inputBuffer.clear()
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            val pts = extractor.sampleTime.coerceAtLeast(0L)
                            codec.queueInputBuffer(inputIndex, 0, sampleSize, pts,
                                extractor.sampleFlags)
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outputIndex >= 0 -> {
                        try {
                            if (info.size > 0) {
                                val image = codec.getOutputImage(outputIndex)
                                if (image != null) {
                                    try {
                                        if (image.planes.isEmpty()) {
                                            throw IOException("Decoded image has no planes")
                                        }
                                        val plane = image.planes[0]
                                        val crop = image.cropRect
                                        val cropWidth = crop.width()
                                        val cropHeight = crop.height()
                                        val frame = try {
                                            LumaPlaneSampler.sample(
                                                buffer = plane.buffer,
                                                rowStride = plane.rowStride,
                                                pixelStride = plane.pixelStride,
                                                cropLeft = crop.left,
                                                cropTop = crop.top,
                                                cropWidth = cropWidth,
                                                cropHeight = cropHeight,
                                                maxWidth = cropWidth,
                                                maxHeight = cropHeight
                                            )
                                        } catch (error: IllegalArgumentException) {
                                            throw IOException(
                                                "Decoded full-resolution luma plane is invalid or exceeds the memory limit",
                                                error
                                            )
                                        }
                                        onFrame(DecodedLumaFrame(
                                            index = framesDecoded,
                                            presentationTimeUs = info.presentationTimeUs,
                                            width = frame.width,
                                            height = frame.height,
                                            pixels = frame.pixels
                                        ))
                                        framesDecoded++
                                    } finally {
                                        image.close()
                                    }
                                }
                            }
                            outputEos =
                                (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        } finally {
                            // Release even when sampling or the downstream callback fails.
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        // Decoder output format may differ from the compressed input.
                    }
                }
            }
            if (iterations >= 100_000 && framesDecoded == 0) {
                throw IOException("Decoder did not produce a frame")
            }
            return LumaDecodeReport(decoderName, mime, framesDecoded, outputEos)
        } finally {
            try { codec?.stop() } catch (_: Exception) { }
            try { codec?.release() } catch (_: Exception) { }
            extractor.release()
        }
    }

    /** One full-resolution YUV420 frame copied while its decoder Image is valid. */
    data class DecodedYuvVideoFrame(
        val index: Int,
        val presentationTimeUs: Long,
        val frame: DecodedYuv420Frame
    )

    data class YuvDecodeReport(
        val decoderName: String,
        val mime: String,
        val framesDecoded: Int,
        val reachedEndOfStream: Boolean
    )

    /**
     * Streams 8-bit YUV_420_888 frames synchronously. The callback must consume
     * or release each frame before returning; this decoder retains no frame queue.
     */
    fun decodeYuv420Frames(
        uri: Uri,
        maxFrames: Int = Int.MAX_VALUE,
        onFrame: (DecodedYuvVideoFrame, YuvColorResolution) -> Unit
    ): YuvDecodeReport {
        require(maxFrames > 0) { "maxFrames must be positive" }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var selectedFormat: MediaFormat? = null
            var selectedTrack = -1
            for (index in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(index)
                val trackMime = trackFormat.getString(MediaFormat.KEY_MIME) ?: continue
                if (trackMime.startsWith("video/")) {
                    selectedFormat = trackFormat
                    selectedTrack = index
                    break
                }
            }
            val inputFormat = selectedFormat ?: throw IOException("No video track found")
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("Video MIME type is missing")
            extractor.selectTrack(selectedTrack)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val decoderName = codec.name
            // Prefer the decoder's negotiated output color keys; fall back to
            // the compressed input format only when an output key is absent.
            // Re-resolve on INFO_OUTPUT_FORMAT_CHANGED because some decoders only
            // publish their final color description after startup.
            fun resolveColorResolution(outputFormat: MediaFormat): YuvColorResolution {
                fun colorKey(key: String): Int? =
                    if (outputFormat.containsKey(key)) outputFormat.getInteger(key)
                    else if (inputFormat.containsKey(key)) inputFormat.getInteger(key)
                    else null
                return YuvColorMetadataResolver.resolve(
                    YuvColorMetadata(
                        colorStandard = colorKey(MediaFormat.KEY_COLOR_STANDARD),
                        colorRange = colorKey(MediaFormat.KEY_COLOR_RANGE),
                        colorTransfer = colorKey(MediaFormat.KEY_COLOR_TRANSFER)
                    )
                )
            }
            var colorResolution = resolveColorResolution(codec.outputFormat)
            val info = MediaCodec.BufferInfo()
            var framesDecoded = 0
            var inputEos = false
            var outputEos = false
            var consecutiveStalls = 0

            while (!outputEos && framesDecoded < maxFrames) {
                var madeProgress = false
                if (!inputEos) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                            ?: throw IOException("Decoder input buffer unavailable")
                        inputBuffer.clear()
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            val pts = extractor.sampleTime.coerceAtLeast(0L)
                            codec.queueInputBuffer(inputIndex, 0, sampleSize, pts, extractor.sampleFlags)
                            extractor.advance()
                        }
                        madeProgress = true
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outputIndex >= 0 -> {
                        madeProgress = true
                        try {
                            if (info.size > 0) {
                                val image = codec.getOutputImage(outputIndex)
                                    ?: throw IOException("Decoder does not expose an output Image")
                                try {
                                    if (image.format != android.graphics.ImageFormat.YUV_420_888) {
                                        throw IOException(
                                            "Unsupported decoded Image format: ${image.format}; " +
                                                "only 8-bit YUV_420_888 is supported"
                                        )
                                    }
                                    val planes = image.planes
                                    if (planes.size < 3) {
                                        throw IOException("YUV_420_888 image has fewer than three planes")
                                    }
                                    val crop = image.cropRect
                                    val sampled = try {
                                        Yuv420PlaneSampler.sample(
                                            yBuffer = planes[0].buffer,
                                            yRowStride = planes[0].rowStride,
                                            yPixelStride = planes[0].pixelStride,
                                            uBuffer = planes[1].buffer,
                                            uRowStride = planes[1].rowStride,
                                            uPixelStride = planes[1].pixelStride,
                                            vBuffer = planes[2].buffer,
                                            vRowStride = planes[2].rowStride,
                                            vPixelStride = planes[2].pixelStride,
                                            cropLeft = crop.left,
                                            cropTop = crop.top,
                                            cropWidth = crop.width(),
                                            cropHeight = crop.height()
                                        )
                                    } catch (error: IllegalArgumentException) {
                                        throw IOException(
                                            "Decoded YUV420 planes have invalid strides, crop, or dimensions",
                                            error
                                        )
                                    }
                                    onFrame(DecodedYuvVideoFrame(
                                        index = framesDecoded,
                                        presentationTimeUs = info.presentationTimeUs,
                                        frame = sampled
                                    ), colorResolution)
                                    framesDecoded++
                                } finally {
                                    image.close()
                                }
                            }
                            outputEos =
                                (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        } finally {
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        colorResolution = resolveColorResolution(codec.outputFormat)
                        madeProgress = true
                    }
                }
                consecutiveStalls = if (madeProgress) 0 else consecutiveStalls + 1
                if (consecutiveStalls >= MAX_CONSECUTIVE_STALLS) {
                    throw IOException(
                        "Decoder made no progress for too long before reaching YUV420 end-of-stream"
                    )
                }
            }
            return YuvDecodeReport(decoderName, mime, framesDecoded, outputEos)
        } finally {
            try { codec?.stop() } catch (_: Exception) { }
            try { codec?.release() } catch (_: Exception) { }
            extractor.release()
        }
    }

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
        val crop = image.cropRect
        val sampledPlane = try {
            LumaPlaneSampler.sample(
                buffer = plane.buffer,
                rowStride = plane.rowStride,
                pixelStride = plane.pixelStride,
                cropLeft = crop.left,
                cropTop = crop.top,
                cropWidth = crop.width().coerceAtLeast(1),
                cropHeight = crop.height().coerceAtLeast(1),
                maxWidth = 160,
                maxHeight = 90
            )
        } catch (error: IllegalArgumentException) {
            throw IOException("Decoded luma plane has an invalid stride or crop", error)
        }
        val sampled = sampledPlane.pixels
        val sampleWidth = sampledPlane.width
        val sampleHeight = sampledPlane.height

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
