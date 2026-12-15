package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoExportConfigTest {
    @Test
    fun acceptsValidCodecIndependentRequestIncludingOddDimensions() {
        val config = VideoExportConfig(
            mimeType = "video/avc",
            width = 1279,
            height = 719,
            bitrate = 8_000_000,
            frameRate = 30
        )
        assertEquals(1279, config.width)
        assertEquals(719, config.height)
    }

    @Test
    fun rejectsInvalidMimeDimensionsPixelBudgetAndRate() {
        assertRejected { VideoExportConfig("audio/mp4a-latm", 640, 480, 1_000_000, 30) }
        assertRejected { VideoExportConfig("video/avc", 0, 480, 1_000_000, 30) }
        assertRejected { VideoExportConfig("video/avc", 8193, 2049, 1_000_000, 30) }
        assertRejected { VideoExportConfig("video/avc", 640, 480, 0, 30) }
        assertRejected { VideoExportConfig("video/avc", 640, 480, 1_000_000, 0) }
        assertRejected { VideoExportConfig("video/avc", 640, 480, 1_000_000, 30, 0) }
    }

    @Test
    fun preservesIncreasingSourceTimestampsExactly() {
        val sequencer = ExportTimestampSequencer(30)
        assertEquals(0L, sequencer.next(0L))
        assertEquals(33_333L, sequencer.next(33_333L))
        assertEquals(80_000L, sequencer.next(80_000L))
    }

    @Test
    fun rejectsDuplicateAndRegressingTimestampsInsteadOfShiftingVideoAgainstAudio() {
        val sequencer = ExportTimestampSequencer(25)
        assertEquals(10_000L, sequencer.next(10_000L))
        assertRejected { sequencer.next(10_000L) }
        assertRejected { sequencer.next(9_000L) }
        assertEquals(130_000L, sequencer.next(130_000L))
    }

    @Test
    fun validatesWithoutConsumingTimestampState() {
        val sequencer = ExportTimestampSequencer(30)
        sequencer.validateNext(10_000L)
        assertEquals(10_000L, sequencer.next(10_000L))
        assertRejected { sequencer.validateNext(10_000L) }
        assertEquals(20_000L, sequencer.next(20_000L))
    }

    @Test
    fun rejectsNegativeTimestampsAndInvalidFrameRates() {
        assertRejected { ExportTimestampSequencer(0) }
        assertRejected { ExportTimestampSequencer(121) }
        val sequencer = ExportTimestampSequencer(30)
        assertRejected { sequencer.next(-1L) }
    }

    private fun assertRejected(block: () -> Unit) {
        var rejected = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }
}
