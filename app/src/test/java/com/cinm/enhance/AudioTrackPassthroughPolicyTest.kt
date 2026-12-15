package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioTrackPassthroughPolicyTest {
    @Test
    fun noAudioTrackIsExplicitlyOptional() {
        assertEquals(
            AudioPassthroughDecision.NoAudioTrack,
            AudioTrackPassthroughPolicy.evaluate(false, null)
        )
    }

    @Test
    fun acceptsAacMp4Audio() {
        assertEquals(
            AudioPassthroughDecision.Supported(AudioTrackPassthroughPolicy.AAC_MIME),
            AudioTrackPassthroughPolicy.evaluate(true, "audio/mp4a-latm")
        )
    }

    @Test
    fun normalizesMimeCaseAndWhitespace() {
        assertEquals(
            AudioPassthroughDecision.Supported(AudioTrackPassthroughPolicy.AAC_MIME),
            AudioTrackPassthroughPolicy.evaluate(true, " AUDIO/MP4A-LATM ")
        )
    }

    @Test
    fun rejectsUnsupportedAudioCodec() {
        val decision = AudioTrackPassthroughPolicy.evaluate(true, "audio/opus")
        assertTrue(decision is AudioPassthroughDecision.Unsupported)
    }

    @Test
    fun rejectsAudioTrackWithMissingMime() {
        val decision = AudioTrackPassthroughPolicy.evaluate(true, null)
        assertTrue(decision is AudioPassthroughDecision.Unsupported)
    }
}
