package com.cinm.enhance

/** One processed YUV420 frame with original timing and unchanged chroma geometry. */
data class ProcessedYuv420VideoFrame(
    val index: Int,
    val presentationTimeUs: Long,
    val frame: DecodedYuv420Frame
)

/**
 * Applies the existing luma processor to a decoded YUV420 frame while preserving
 * its chroma planes. This first bridge intentionally requires unchanged dimensions:
 * resizing Y without a matching chroma resampler would misalign color.
 *
 * The result owns independent Y/U/V arrays. Only one input and one output frame
 * should be retained by a streaming caller at a time.
 */
object Yuv420FrameProcessor {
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
        require(lumaCount <= Int.MAX_VALUE.toLong() && frame.y.size.toLong() == lumaCount) {
            "Y plane size does not match frame dimensions"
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
        require(config.targetWidth == frame.width &&
            config.targetHeight == frame.height
        ) {
            "YUV420 frame processing currently requires unchanged dimensions; chroma resampling is not implemented"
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
        return ProcessedYuv420VideoFrame(
            index = index,
            presentationTimeUs = presentationTimeUs,
            frame = DecodedYuv420Frame(
                width = frame.width,
                height = frame.height,
                y = processedLuma.pixels,
                u = frame.u.copyOf(),
                v = frame.v.copyOf()
            )
        )
    }
}
