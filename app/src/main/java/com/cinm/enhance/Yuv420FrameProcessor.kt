package com.cinm.enhance

/** One processed YUV420 frame with original timing and target chroma geometry. */
data class ProcessedYuv420VideoFrame(
    val index: Int,
    val presentationTimeUs: Long,
    val frame: DecodedYuv420Frame
)

/**
 * Applies luma enhancement and resamples both chroma planes to the same target
 * sampling grid. Each result owns independent Y/U/V arrays; only one input and
 * one output frame should be retained by a streaming caller at a time.
 */
object Yuv420FrameProcessor {
    private const val MAX_FRAME_PIXELS = 16_777_216L

    fun process(
        index: Int,
        presentationTimeUs: Long,
        frame: DecodedYuv420Frame,
        config: LumaProcessingConfig
    ): ProcessedYuv420VideoFrame {
        require(frame.width > 0 && frame.height > 0) {
            "YUV frame dimensions must be positive"
        }
        val lumaCount = frame.width.toLong() * frame.height.toLong()
        require(lumaCount <= MAX_FRAME_PIXELS && frame.y.size.toLong() == lumaCount) {
            "Y plane size does not match frame dimensions or exceeds the safe limit"
        }
        val chromaWidth = (frame.width.toLong() + 1L) / 2L
        val chromaHeight = (frame.height.toLong() + 1L) / 2L
        val chromaCount = chromaWidth * chromaHeight
        require(chromaCount <= Int.MAX_VALUE.toLong() &&
            frame.u.size.toLong() == chromaCount &&
            frame.v.size.toLong() == chromaCount
        ) {
            "U/V plane sizes do not match 4:2:0 frame dimensions"
        }
        require(config.targetWidth > 0 && config.targetHeight > 0) {
            "Target dimensions must be positive"
        }
        val targetPixels = config.targetWidth.toLong() * config.targetHeight.toLong()
        require(targetPixels <= MAX_FRAME_PIXELS) {
            "Target frame exceeds the safe pixel limit"
        }

        val processedLuma = LumaFrameProcessor.process(
            DecodedLumaFrame(
                index = index,
                presentationTimeUs = presentationTimeUs,
                width = frame.width,
                height = frame.height,
                pixels = frame.y
            ),
            config
        )
        val targetU = Yuv420ChromaResampler.resize(
            frame.u, frame.width, frame.height, config.targetWidth, config.targetHeight
        )
        val targetV = Yuv420ChromaResampler.resize(
            frame.v, frame.width, frame.height, config.targetWidth, config.targetHeight
        )

        return ProcessedYuv420VideoFrame(
            index = index,
            presentationTimeUs = presentationTimeUs,
            frame = DecodedYuv420Frame(
                width = config.targetWidth,
                height = config.targetHeight,
                y = processedLuma.pixels,
                u = targetU,
                v = targetV
            )
        )
    }
}
