package com.cinm.enhance

/**
 * Per-frame CPU enhancement stage. It accepts and returns one frame at a time;
 * it never owns a video-sized frame queue.
 */
data class LumaProcessingConfig(
    val targetWidth: Int,
    val targetHeight: Int,
    val resampling: LumaResampling = LumaResampling.LANCZOS3,
    val sharpenAmount: Double = 0.0,
    val noiseSigma: Double = 0.0,
    val edgeThreshold: Double = 0.0,
    val maxScratchElements: Long = 262_144L
)

data class ProcessedLumaFrame(
    val index: Int,
    val presentationTimeUs: Long,
    val width: Int,
    val height: Int,
    val pixels: ByteArray
)

object LumaFrameProcessor {
    private const val MAX_FRAME_PIXELS = 16_777_216L

    fun process(
        frame: DecodedLumaFrame,
        config: LumaProcessingConfig
    ): ProcessedLumaFrame {
        require(frame.width > 0 && frame.height > 0) { "Frame dimensions must be positive" }
        val sourcePixels = frame.width.toLong() * frame.height.toLong()
        require(sourcePixels <= MAX_FRAME_PIXELS && sourcePixels <= Int.MAX_VALUE.toLong()) {
            "Source frame exceeds the safe pixel limit"
        }
        require(frame.pixels.size.toLong() == sourcePixels) {
            "Frame buffer size does not match its dimensions"
        }
        require(config.targetWidth > 0 && config.targetHeight > 0) {
            "Target dimensions must be positive"
        }
        require(config.maxScratchElements > 0L) { "Scratch budget must be positive" }
        require(config.sharpenAmount in 0.0..1.5) { "Sharpen amount must be in 0..1.5" }
        require(config.noiseSigma in 0.0..32.0) { "Noise sigma must be in 0..32" }
        require(config.edgeThreshold in 0.0..64.0) { "Edge threshold must be in 0..64" }

        val outputPixels = config.targetWidth.toLong() * config.targetHeight.toLong()
        require(outputPixels <= MAX_FRAME_PIXELS && outputPixels <= Int.MAX_VALUE.toLong()) {
            "Target frame exceeds the safe pixel limit"
        }

        var pixels = if (frame.width == config.targetWidth &&
            frame.height == config.targetHeight
        ) {
            frame.pixels.copyOf()
        } else {
            val horizontalFirst =
                config.targetWidth.toLong() * frame.height.toLong() <=
                    frame.width.toLong() * config.targetHeight.toLong()
            if (horizontalFirst) {
                LumaEnhancer.resizeHorizontalFirstTiled(
                    frame.pixels, frame.width, frame.height,
                    config.targetWidth, config.targetHeight,
                    config.resampling,
                    maxScratchElements = config.maxScratchElements
                )
            } else {
                LumaEnhancer.resizeVerticalFirstTiled(
                    frame.pixels, frame.width, frame.height,
                    config.targetWidth, config.targetHeight,
                    config.resampling,
                    maxScratchElements = config.maxScratchElements
                )
            }
        }

        if (config.sharpenAmount > 0.0) {
            pixels = LumaEnhancer.sharpen(
                pixels, config.targetWidth, config.targetHeight,
                amount = config.sharpenAmount,
                noiseSigma = config.noiseSigma,
                edgeThreshold = config.edgeThreshold
            )
        }

        return ProcessedLumaFrame(
            index = frame.index,
            presentationTimeUs = frame.presentationTimeUs,
            width = config.targetWidth,
            height = config.targetHeight,
            pixels = pixels
        )
    }
}
