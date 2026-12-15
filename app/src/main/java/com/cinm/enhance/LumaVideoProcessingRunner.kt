package com.cinm.enhance

/**
 * Result of one synchronous decode -> process -> consume pass.
 * A null decodeReport means cancellation interrupted the decoder callback.
 */
data class LumaVideoProcessingReport(
    val framesSeen: Int,
    val framesProcessed: Int,
    val cancelled: Boolean,
    val decodeReport: LumaDecodeReport?
)

/**
 * Orchestrates a bounded-memory luma pipeline. The supplied decoder must invoke
 * its frame callback synchronously and release decoder resources in finally blocks.
 * The consumer must not retain an unbounded number of output frames.
 */
class LumaVideoProcessingRunner {
    private class ProcessingCancelled : RuntimeException()

    fun run(
        decodeFrames: (onFrame: (DecodedLumaFrame) -> Unit) -> LumaDecodeReport,
        config: LumaProcessingConfig,
        shouldCancel: () -> Boolean = { false },
        onProgress: (processedFrames: Int) -> Unit = {},
        onProcessedFrame: (ProcessedLumaFrame) -> Unit
    ): LumaVideoProcessingReport {
        var framesSeen = 0
        var framesProcessed = 0

        return try {
            val decodeReport = decodeFrames { decoded ->
                framesSeen++
                if (shouldCancel()) throw ProcessingCancelled()

                val processed = LumaFrameProcessor.process(decoded, config)
                onProcessedFrame(processed)
                framesProcessed++
                onProgress(framesProcessed)
            }
            LumaVideoProcessingReport(
                framesSeen = framesSeen,
                framesProcessed = framesProcessed,
                cancelled = false,
                decodeReport = decodeReport
            )
        } catch (_: ProcessingCancelled) {
            LumaVideoProcessingReport(
                framesSeen = framesSeen,
                framesProcessed = framesProcessed,
                cancelled = true,
                decodeReport = null
            )
        }
    }
}
