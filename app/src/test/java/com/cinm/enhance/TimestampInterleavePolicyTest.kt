package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimestampInterleavePolicyTest {
    @Test
    fun waitsUntilEveryActiveStreamHasLookahead() {
        val policy = TimestampInterleavePolicy()
        policy.offerAudio(10_000L)
        assertNull(policy.peekNext())

        policy.offerVideo(20_000L)
        assertEquals(MuxerSampleOrder(MuxerSampleTrack.AUDIO, 10_000L), policy.peekNext())
    }

    @Test
    fun writesSamplesInGlobalTimestampOrder() {
        val policy = TimestampInterleavePolicy()
        policy.offerAudio(30_000L)
        policy.offerVideo(20_000L)

        assertEquals(MuxerSampleTrack.VIDEO, policy.peekNext()?.track)
        policy.markWritten(MuxerSampleTrack.VIDEO)
        assertNull(policy.peekNext())

        // The video stream must provide its next timestamp before audio is safe.
        policy.offerVideo(40_000L)
        assertEquals(MuxerSampleTrack.AUDIO, policy.peekNext()?.track)
        policy.markWritten(MuxerSampleTrack.AUDIO)

        // Audio is still active, so it must also provide lookahead.
        assertNull(policy.peekNext())
        policy.offerAudio(60_000L)
        assertEquals(MuxerSampleTrack.VIDEO, policy.peekNext()?.track)
        policy.markWritten(MuxerSampleTrack.VIDEO)
        assertEquals(MuxerSampleTrack.AUDIO, policy.peekNext()?.track)
    }

    @Test
    fun resolvesEqualTimestampsVideoFirstWithoutBreakingOrder() {
        val policy = TimestampInterleavePolicy()
        policy.offerAudio(50_000L)
        policy.offerVideo(50_000L)

        assertEquals(MuxerSampleTrack.VIDEO, policy.peekNext()?.track)
        policy.markWritten(MuxerSampleTrack.VIDEO)

        // Video's next timestamp is needed before the equal-time audio is safe.
        assertNull(policy.peekNext())
        policy.offerVideo(60_000L)
        assertEquals(MuxerSampleTrack.AUDIO, policy.peekNext()?.track)
        policy.markWritten(MuxerSampleTrack.AUDIO)
        policy.markAudioEndOfStream()

        assertEquals(MuxerSampleOrder(MuxerSampleTrack.VIDEO, 60_000L), policy.peekNext())
        policy.markWritten(MuxerSampleTrack.VIDEO)
        assertNull(policy.peekNext())
    }

    @Test
    fun endedStreamNoLongerBlocksRemainingStream() {
        val policy = TimestampInterleavePolicy()
        policy.offerAudio(10_000L)
        policy.markVideoEndOfStream()

        assertEquals(MuxerSampleTrack.AUDIO, policy.peekNext()?.track)
        policy.markWritten(MuxerSampleTrack.AUDIO)
        assertNull(policy.peekNext())
    }

    @Test
    fun pendingSampleRemainsWritableAfterItsStreamEnds() {
        val policy = TimestampInterleavePolicy()
        policy.offerAudio(10_000L)
        policy.offerVideo(20_000L)
        policy.markAudioEndOfStream()

        assertEquals(MuxerSampleTrack.AUDIO, policy.peekNext()?.track)
        policy.markWritten(MuxerSampleTrack.AUDIO)
        assertEquals(MuxerSampleTrack.VIDEO, policy.peekNext()?.track)
    }

    @Test
    fun rejectsSecondPendingSampleAndOutOfOrderTimestamps() {
        val policy = TimestampInterleavePolicy()
        policy.offerAudio(20_000L)
        assertRejected { policy.offerAudio(30_000L) }
        policy.markVideoEndOfStream()
        policy.markWritten(MuxerSampleTrack.AUDIO)
        assertRejected { policy.offerAudio(19_000L) }
    }

    @Test
    fun rejectsNegativeTimestampsAndInvalidLifecycleTransitions() {
        val policy = TimestampInterleavePolicy()
        assertRejected { policy.offerAudio(-1L) }
        policy.markAudioEndOfStream()
        assertRejected { policy.offerAudio(0L) }
        assertRejected { policy.markAudioEndOfStream() }
        assertRejected { policy.markWritten(MuxerSampleTrack.VIDEO) }
    }

    @Test
    fun keepsOnlyOnePendingSamplePerTrack() {
        val policy = TimestampInterleavePolicy()
        policy.offerAudio(1L)
        policy.offerVideo(2L)
        assertTrue(policy.peekNext() != null)
        assertRejected { policy.offerAudio(3L) }
        assertRejected { policy.offerVideo(4L) }
    }

    private fun assertRejected(block: () -> Unit) {
        var rejected = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            rejected = true
        } catch (_: IllegalStateException) {
            rejected = true
        }
        assertTrue("Expected operation to be rejected", rejected)
    }
}
