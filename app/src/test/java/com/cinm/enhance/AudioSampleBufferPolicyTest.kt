package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSampleBufferPolicyTest {
    @Test
    fun usesDeclaredMaximumSampleSize() {
        assertEquals(512_000, AudioSampleBufferPolicy.resolveCapacity(512_000, 2_000_000))
    }

    @Test
    fun usesBoundedDefaultWhenFormatOmitsMaximumSize() {
        assertEquals(
            AudioSampleBufferPolicy.DEFAULT_INITIAL_SAMPLE_BYTES,
            AudioSampleBufferPolicy.resolveCapacity(0, 2_000_000)
        )
    }

    @Test
    fun rejectsDeclaredSizeAboveConfiguredLimit() {
        assertRejected { AudioSampleBufferPolicy.resolveCapacity(2_000_001, 2_000_000) }
    }

    @Test
    fun rejectsInvalidLimits() {
        assertRejected { AudioSampleBufferPolicy.validateLimit(0) }
        assertRejected {
            AudioSampleBufferPolicy.validateLimit(AudioSampleBufferPolicy.DEFAULT_MAX_SAMPLE_BYTES + 1)
        }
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
