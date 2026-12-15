package com.cinm.enhance

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoExportCompletionGateTest {
    @Test
    fun videoOnlyExportCanFinalizeAfterEveryStageCompletes() {
        val gate = VideoExportCompletionGate(audioExpected = false)
        gate.markVideoFormatReady()
        gate.markMuxerStarted()
        gate.markFrameDecoded()
        gate.markFrameQueued()
        gate.markDecoderEndOfStream()
        gate.markEncoderInputEndOfStream()
        gate.markEncoderOutputEndOfStream()

        assertTrue(gate.canFinalize())
        gate.requireCanFinalize()
    }

    @Test
    fun audioVideoExportWaitsForBothFormatsAndAudioEos() {
        val gate = VideoExportCompletionGate(audioExpected = true)
        gate.markVideoFormatReady()
        gate.markFrameDecoded()
        gate.markFrameQueued()
        gate.markDecoderEndOfStream()
        gate.markEncoderInputEndOfStream()
        gate.markEncoderOutputEndOfStream()
        gate.markAudioFormatReady()

        assertFalse(gate.canFinalize())
        gate.markMuxerStarted()
        assertFalse(gate.canFinalize())
        gate.markAudioEndOfStream()
        assertTrue(gate.canFinalize())
    }

    @Test
    fun pendingPayloadPreventsFinalizationUntilWritten() {
        val gate = completedVideoOnlyGate()
        gate.updatePendingSamples(audio = false, video = true)
        assertFalse(gate.canFinalize())

        gate.updatePendingSamples(audio = false, video = false)
        assertTrue(gate.canFinalize())
    }

    @Test
    fun incompleteDecoderOrEncoderCannotFinalize() {
        val gate = VideoExportCompletionGate(audioExpected = false)
        gate.markVideoFormatReady()
        gate.markMuxerStarted()
        gate.markFrameDecoded()
        gate.markFrameQueued()
        gate.markDecoderEndOfStream()
        gate.markEncoderInputEndOfStream()

        assertFalse(gate.canFinalize())
    }

    @Test
    fun cancellationAndFailureAreTerminal() {
        val cancelled = completedVideoOnlyGate()
        cancelled.markCancelled()
        assertFalse(cancelled.canFinalize())

        val failed = completedVideoOnlyGate()
        failed.markFailed()
        assertFalse(failed.canFinalize())
    }

    @Test(expected = IllegalStateException::class)
    fun decoderEosCannotBeAcceptedBeforeAllDecodedFramesAreQueued() {
        val gate = VideoExportCompletionGate(audioExpected = false)
        gate.markFrameDecoded()
        gate.markDecoderEndOfStream()
    }

    @Test(expected = IllegalStateException::class)
    fun encoderOutputEosRequiresInputEos() {
        val gate = VideoExportCompletionGate(audioExpected = false)
        gate.markEncoderOutputEndOfStream()
    }

    @Test(expected = IllegalStateException::class)
    fun muxerCannotStartBeforeExpectedAudioFormatIsReady() {
        val gate = VideoExportCompletionGate(audioExpected = true)
        gate.markVideoFormatReady()
        gate.markMuxerStarted()
    }

    @Test(expected = IllegalStateException::class)
    fun cannotMarkAudioFormatWhenAudioWasNotSelected() {
        completedVideoOnlyGate().markAudioFormatReady()
    }

    private fun completedVideoOnlyGate(): VideoExportCompletionGate {
        return VideoExportCompletionGate(audioExpected = false).apply {
            markVideoFormatReady()
            markMuxerStarted()
            markFrameDecoded()
            markFrameQueued()
            markDecoderEndOfStream()
            markEncoderInputEndOfStream()
            markEncoderOutputEndOfStream()
        }
    }
}
