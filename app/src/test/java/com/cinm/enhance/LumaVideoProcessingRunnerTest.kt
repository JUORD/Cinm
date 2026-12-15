package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LumaVideoProcessingRunnerTest {
    private fun frame(index: Int) = DecodedLumaFrame(
        index = index,
        presentationTimeUs = index * 33_333L,
        width = 2,
        height = 2,
        pixels = byteArrayOf(10, 20, 30, 40)
    )

    private val config = LumaProcessingConfig(targetWidth = 2, targetHeight = 2)

    @Test
    fun processesFramesSynchronouslyAndPreservesOrderAndTimestamps() {
        val delivered = mutableListOf<ProcessedLumaFrame>()
        val progress = mutableListOf<Int>()
        val decodeReport = LumaDecodeReport("test-decoder", "video/test", 2, true)

        val result = LumaVideoProcessingRunner().run(
            decodeFrames = { callback ->
                callback(frame(0))
                callback(frame(1))
                decodeReport
            },
            config = config,
            onProgress = { progress.add(it) },
            onProcessedFrame = { delivered.add(it) }
        )

        assertEquals(2, result.framesSeen)
        assertEquals(2, result.framesProcessed)
        assertFalse(result.cancelled)
        assertEquals(listOf(1, 2), progress)
        assertEquals(listOf(0, 1), delivered.map { it.index })
        assertEquals(listOf(0L, 33_333L), delivered.map { it.presentationTimeUs })
        assertNotNull(result.decodeReport)
        assertEquals(decodeReport, result.decodeReport)
    }

    @Test
    fun cancellationStopsAtNextFrameWithoutProcessingIt() {
        var cancel = false
        val delivered = mutableListOf<Int>()

        val result = LumaVideoProcessingRunner().run(
            decodeFrames = { callback ->
                callback(frame(0))
                callback(frame(1))
                callback(frame(2))
                LumaDecodeReport("test-decoder", "video/test", 3, true)
            },
            config = config,
            shouldCancel = { cancel },
            onProcessedFrame = {
                delivered.add(it.index)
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
    fun consumerFailurePropagatesToCaller() {
        var propagated = false
        try {
            LumaVideoProcessingRunner().run(
                decodeFrames = { callback ->
                    callback(frame(0))
                    LumaDecodeReport("test-decoder", "video/test", 1, true)
                },
                config = config,
                onProcessedFrame = { throw IllegalStateException("consumer failed") }
            )
        } catch (error: IllegalStateException) {
            propagated = error.message == "consumer failed"
        }
        assertTrue(propagated)
    }
}
