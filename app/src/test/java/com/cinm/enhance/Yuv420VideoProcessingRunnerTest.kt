package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Yuv420VideoProcessingRunnerTest {
    private fun decoded(index: Int) = MediaCodecFrameDecoder.DecodedYuvVideoFrame(
        index = index,
        presentationTimeUs = index * 40_000L,
        frame = DecodedYuv420Frame(
            width = 2,
            height = 2,
            y = byteArrayOf(10, 20, 30, 40).map { it.toByte() }.toByteArray(),
            u = byteArrayOf(90.toByte()),
            v = byteArrayOf(170.toByte())
        )
    )

    private val config = LumaProcessingConfig(targetWidth = 2, targetHeight = 2)
    private val color = YuvColorResolution(
        spec = YuvColorSpec(YuvColorStandard.BT709, YuvColorRange.LIMITED),
        unresolvedFields = emptySet(),
        colorTransfer = 3
    )

    @Test
    fun processesFramesInOrderAndForwardsColorMetadataAndTiming() {
        val delivered = mutableListOf<ProcessedYuv420VideoFrame>()
        val metadata = mutableListOf<YuvColorResolution>()
        val progress = mutableListOf<Int>()
        val report = MediaCodecFrameDecoder.YuvDecodeReport("test-decoder", "video/test", 2, true)

        val result = Yuv420VideoProcessingRunner().run(
            decodeFrames = { callback ->
                callback(decoded(0), color)
                callback(decoded(1), color)
                report
            },
            config = config,
            onProgress = { progress.add(it) },
            onProcessedFrame = { frame, resolution ->
                delivered.add(frame)
                metadata.add(resolution)
            }
        )

        assertEquals(2, result.framesSeen)
        assertEquals(2, result.framesProcessed)
        assertFalse(result.cancelled)
        assertEquals(listOf(1, 2), progress)
        assertEquals(listOf(0, 1), delivered.map { it.index })
        assertEquals(listOf(0L, 40_000L), delivered.map { it.presentationTimeUs })
        assertEquals(listOf(color, color), metadata)
        assertEquals(report, result.decodeReport)
        assertEquals(90.toByte(), delivered[0].frame.u[0])
        assertEquals(170.toByte(), delivered[0].frame.v[0])
    }

    @Test
    fun cancellationStopsBeforeProcessingNextFrame() {
        var cancel = false
        val delivered = mutableListOf<Int>()

        val result = Yuv420VideoProcessingRunner().run(
            decodeFrames = { callback ->
                callback(decoded(0), color)
                callback(decoded(1), color)
                callback(decoded(2), color)
                MediaCodecFrameDecoder.YuvDecodeReport("test-decoder", "video/test", 3, true)
            },
            config = config,
            shouldCancel = { cancel },
            onProcessedFrame = { frame, _ ->
                delivered.add(frame.index)
                cancel = true
            }
        )

        assertTrue(result.cancelled)
        assertEquals(2, result.framesSeen)
        assertEquals(1, result.framesProcessed)
        assertEquals(listOf(0), delivered)
        assertNull(result.decodeReport)
    }

    @Test
    fun consumerFailurePropagates() {
        var propagated = false
        try {
            Yuv420VideoProcessingRunner().run(
                decodeFrames = { callback ->
                    callback(decoded(0), color)
                    MediaCodecFrameDecoder.YuvDecodeReport("test-decoder", "video/test", 1, true)
                },
                config = config,
                onProcessedFrame = { _, _ -> throw IllegalStateException("consumer failed") }
            )
        } catch (error: IllegalStateException) {
            propagated = error.message == "consumer failed"
        }
        assertTrue(propagated)
    }

    @Test
    fun completeDecodeModeRejectsFrameLimitTruncation() {
        var rejected = false
        try {
            Yuv420VideoProcessingRunner().run(
                decodeFrames = { callback ->
                    callback(decoded(0), color)
                    MediaCodecFrameDecoder.YuvDecodeReport(
                        "test-decoder", "video/test", 1, false
                    )
                },
                config = config,
                requireEndOfStream = true,
                onProcessedFrame = { _, _ -> }
            )
        } catch (error: java.io.IOException) {
            rejected = error.message?.contains("end-of-stream") == true
        }
        assertTrue(rejected)
    }

    @Test
    fun completeDecodeModeAcceptsActualEndOfStream() {
        val result = Yuv420VideoProcessingRunner().run(
            decodeFrames = { callback ->
                callback(decoded(0), color)
                MediaCodecFrameDecoder.YuvDecodeReport(
                    "test-decoder", "video/test", 1, true
                )
            },
            config = config,
            requireEndOfStream = true,
            onProcessedFrame = { _, _ -> }
        )
        assertEquals(1, result.framesProcessed)
        assertTrue(result.decodeReport?.reachedEndOfStream == true)
    }

}
