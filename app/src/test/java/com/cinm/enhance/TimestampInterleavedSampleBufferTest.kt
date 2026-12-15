package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimestampInterleavedSampleBufferTest {
    @Test
    fun retainsPayloadUntilWriteIsConfirmed() {
        val buffer = TimestampInterleavedSampleBuffer()
        buffer.markAudioEndOfStream()
        buffer.offerVideo(video(10L))

        val next = buffer.peekNext() as InterleavedMuxerSample.Video
        assertEquals(10L, next.presentationTimeUs)
        assertTrue(buffer.hasPendingVideo())

        buffer.markWritten(MuxerSampleTrack.VIDEO)
        assertFalse(buffer.hasPendingVideo())
        assertTrue(buffer.isEmpty())
        assertNull(buffer.peekNext())
    }

    @Test
    fun ordersAudioAndVideoPayloadsBySourceTimestamp() {
        val buffer = TimestampInterleavedSampleBuffer()
        buffer.offerAudio(audio(30L))
        buffer.offerVideo(video(20L))

        assertTrue(buffer.peekNext() is InterleavedMuxerSample.Video)
        buffer.markWritten(MuxerSampleTrack.VIDEO)

        assertNull(buffer.peekNext())
        buffer.offerVideo(video(40L))
        assertTrue(buffer.peekNext() is InterleavedMuxerSample.Audio)
        buffer.markWritten(MuxerSampleTrack.AUDIO)

        assertNull(buffer.peekNext())
        buffer.offerAudio(audio(50L))
        assertTrue(buffer.peekNext() is InterleavedMuxerSample.Video)
    }

    @Test
    fun resolvesEqualTimestampVideoFirst() {
        val buffer = TimestampInterleavedSampleBuffer()
        buffer.offerAudio(audio(100L))
        buffer.offerVideo(video(100L))

        assertTrue(buffer.peekNext() is InterleavedMuxerSample.Video)
        buffer.markWritten(MuxerSampleTrack.VIDEO)
        assertNull(buffer.peekNext())

        buffer.offerVideo(video(110L))
        assertTrue(buffer.peekNext() is InterleavedMuxerSample.Audio)
    }

    @Test
    fun endedAudioDoesNotBlockVideoAndPendingAudioRemainsWritable() {
        val buffer = TimestampInterleavedSampleBuffer()
        buffer.offerAudio(audio(5L))
        buffer.offerVideo(video(8L))
        buffer.markAudioEndOfStream()

        assertTrue(buffer.peekNext() is InterleavedMuxerSample.Audio)
        buffer.markWritten(MuxerSampleTrack.AUDIO)
        assertTrue(buffer.peekNext() is InterleavedMuxerSample.Video)
    }

    @Test
    fun rejectsSecondPayloadForSameTrack() {
        val buffer = TimestampInterleavedSampleBuffer()
        buffer.offerAudio(audio(1L))
        assertRejected { buffer.offerAudio(audio(2L)) }
        buffer.offerVideo(video(3L))
        assertRejected { buffer.offerVideo(video(4L)) }
    }

    @Test
    fun rejectsWritingTrackOtherThanNextSample() {
        val buffer = TimestampInterleavedSampleBuffer()
        buffer.markAudioEndOfStream()
        buffer.offerVideo(video(1L))
        assertRejected { buffer.markWritten(MuxerSampleTrack.AUDIO) }
        assertTrue(buffer.hasPendingVideo())
    }

    @Test
    fun rejectsRegressingPerTrackTimestamps() {
        val buffer = TimestampInterleavedSampleBuffer()
        buffer.markVideoEndOfStream()
        buffer.offerAudio(audio(20L))
        buffer.markWritten(MuxerSampleTrack.AUDIO)
        assertRejected { buffer.offerAudio(audio(19L)) }
    }

    private fun audio(pts: Long) = EncodedAudioSample(pts, 0, byteArrayOf(1, 2))
    private fun video(pts: Long) = EncodedVideoSample(pts, 0, byteArrayOf(3, 4))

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
