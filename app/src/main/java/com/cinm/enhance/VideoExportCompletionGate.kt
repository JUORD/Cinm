package com.cinm.enhance

/**
 * Pure lifecycle gate for a complete audio/video export.
 *
 * The Android coordinator reports milestones only after the corresponding
 * MediaCodec/MediaMuxer operation has succeeded. This gate prevents a partial
 * decode, missing encoder EOS, unregistered track, or pending muxer payload
 * from being treated as a finalized export.
 *
 * Single-thread-confined. It does not own Android resources or sample payloads.
 */
class VideoExportCompletionGate(
    private val audioExpected: Boolean
) {
    private var videoFormatReady = false
    private var audioFormatReady = !audioExpected
    private var muxerStarted = false
    private var decodedFrames = 0
    private var queuedFrames = 0
    private var decoderEos = false
    private var encoderInputEos = false
    private var encoderOutputEos = false
    private var audioEos = !audioExpected
    private var pendingAudio = false
    private var pendingVideo = false
    private var terminalFailure = false
    private var cancelled = false

    fun markVideoFormatReady() {
        checkActive()
        check(!videoFormatReady) { "Video output format was already registered" }
        videoFormatReady = true
    }

    fun markAudioFormatReady() {
        checkActive()
        check(audioExpected) { "Audio was not selected for this export" }
        check(!audioFormatReady) { "Audio output format was already registered" }
        audioFormatReady = true
    }

    fun markMuxerStarted() {
        checkActive()
        check(!muxerStarted) { "Muxer has already started" }
        check(videoFormatReady) { "Video output format is not ready" }
        check(audioFormatReady) { "Expected audio format is not ready" }
        muxerStarted = true
    }

    fun markFrameDecoded() {
        checkActive()
        check(!decoderEos) { "Decoder EOS has already been reached" }
        decodedFrames = Math.addExact(decodedFrames, 1)
    }

    fun markFrameQueued() {
        checkActive()
        check(!encoderInputEos) { "Encoder input EOS has already been signaled" }
        check(queuedFrames < decodedFrames) {
            "Cannot queue more frames than have been decoded"
        }
        queuedFrames = Math.addExact(queuedFrames, 1)
    }

    /** Must be called only when the decoder reports its actual output EOS flag. */
    fun markDecoderEndOfStream() {
        checkActive()
        check(!decoderEos) { "Decoder EOS has already been recorded" }
        check(decodedFrames > 0) { "Cannot export a video with no decoded frames" }
        check(queuedFrames == decodedFrames) {
            "Every decoded frame must be queued before decoder EOS is accepted"
        }
        decoderEos = true
    }

    fun markEncoderInputEndOfStream() {
        checkActive()
        check(decoderEos) { "Decoder must reach EOS before encoder input EOS" }
        check(!encoderInputEos) { "Encoder input EOS has already been recorded" }
        check(queuedFrames > 0) { "Cannot signal encoder EOS without video frames" }
        encoderInputEos = true
    }

    /** Must be called only after MediaCodec emits its output EOS flag. */
    fun markEncoderOutputEndOfStream() {
        checkActive()
        check(encoderInputEos) { "Encoder input EOS must be signaled first" }
        check(!encoderOutputEos) { "Encoder output EOS has already been recorded" }
        encoderOutputEos = true
    }

    fun markAudioEndOfStream() {
        checkActive()
        check(audioExpected) { "Audio was not selected for this export" }
        check(!audioEos) { "Audio EOS has already been recorded" }
        audioEos = true
    }

    /** Mirrors the bounded sample buffer after every offer/write operation. */
    fun updatePendingSamples(audio: Boolean, video: Boolean) {
        checkActive()
        pendingAudio = audio
        pendingVideo = video
    }

    fun markCancelled() {
        if (terminalFailure) return
        cancelled = true
    }

    fun markFailed() {
        terminalFailure = true
    }

    fun canFinalize(): Boolean {
        return !terminalFailure && !cancelled &&
            videoFormatReady && audioFormatReady && muxerStarted &&
            decodedFrames > 0 && queuedFrames == decodedFrames &&
            decoderEos && encoderInputEos && encoderOutputEos && audioEos &&
            !pendingAudio && !pendingVideo
    }

    fun requireCanFinalize() {
        check(canFinalize()) {
            "Export is incomplete: decoder, encoder, audio, muxer, or pending samples remain"
        }
    }

    private fun checkActive() {
        check(!terminalFailure) { "Export has failed" }
        check(!cancelled) { "Export has been cancelled" }
    }
}
