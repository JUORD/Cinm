package com.cinm.enhance

import java.io.IOException

/**
 * Result of one synchronous YUV420 decode -> enhance -> consume pass.
 * A null decodeReport means cancellation interrupted the decoder callback.
 */
data class Yuv420VideoProcessingReport(
    val framesSeen: Int,
    val framesProcessed: Int,
    val cancelled: Boolean,
    val decodeReport: MediaCodecFrameDecoder.YuvDecodeReport?
)

/**
 * Streams decoded YUV420 frames through the luma processor without retaining a
 * video-sized queue. Color metadata is forwarded unchanged for a later encoder.
 *
 * The consumer is synchronous and must not retain an unbounded number of frames.
 * This runner does not encode, mux audio, or export a playable video.
 */
class Yuv420VideoProcessingRunner {
    private class ProcessingCancelled : RuntimeException()

    fun run(
        decodeFrames: (
            onFrame: (MediaCodecFrameDecoder.DecodedYuvVideoFrame, YuvColorResolution) -> Unit
        ) -> MediaCodecFrameDecoder.YuvDecodeReport,
        config: LumaProcessingConfig,
        shouldCancel: () -> Boolean = { false },
        onProgress: (processedFrames: Int) -> Unit = {},
        requireEndOfStream: Boolean = false,
        onProcessedFrame: (ProcessedYuv420VideoFrame, YuvColorResolution) -> Unit
    ): Yuv420VideoProcessingReport {
        var framesSeen = 0
        var framesProcessed = 0

        return try {
            val decodeReport = decodeFrames { decoded, colorResolution ->
                framesSeen++
                if (shouldCancel()) throw ProcessingCancelled()

                val processed = Yuv420FrameProcessor.process(
                    index = decoded.index,
                    presentationTimeUs = decoded.presentationTimeUs,
                    frame = decoded.frame,
                    config = config
                )
                onProcessedFrame(processed, colorResolution)
                framesProcessed++
                onProgress(framesProcessed)
            }
            if (requireEndOfStream && !decodeReport.reachedEndOfStream) {
                throw IOException("Video decoding stopped before the actual end-of-stream signal")
            }
            Yuv420VideoProcessingReport(
                framesSeen = framesSeen,
                framesProcessed = framesProcessed,
                cancelled = false,
                decodeReport = decodeReport
            )
        } catch (_: ProcessingCancelled) {
            Yuv420VideoProcessingReport(
                framesSeen = framesSeen,
                framesProcessed = framesProcessed,
                cancelled = true,
                decodeReport = null
            )
        }
    }
}
