package com.cinm.enhance

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EncodedVideoOutputBufferCopierTest {
    @Test
    fun copiesOnlyRequestedOffsetAndSize() {
        val buffer = ByteBuffer.wrap(byteArrayOf(10, 11, 12, 13, 14, 15))
        assertArrayEquals(
            byteArrayOf(12, 13, 14),
            EncodedVideoOutputBufferCopier.copy(buffer, 2, 3)
        )
    }

    @Test
    fun honorsBufferPositionAndLimitWithoutChangingOriginalState() {
        val buffer = ByteBuffer.wrap(byteArrayOf(0, 1, 2, 3, 4, 5))
        buffer.position(1)
        buffer.limit(5)
        assertArrayEquals(
            byteArrayOf(2, 3),
            EncodedVideoOutputBufferCopier.copy(buffer, 2, 2)
        )
        assertEquals(1, buffer.position())
        assertEquals(5, buffer.limit())
    }

    @Test
    fun acceptsEmptyOutputRange() {
        assertArrayEquals(
            byteArrayOf(),
            EncodedVideoOutputBufferCopier.copy(ByteBuffer.wrap(byteArrayOf(1, 2)), 2, 0)
        )
    }

    @Test
    fun rejectsNegativeOffset() {
        assertThrows(IllegalArgumentException::class.java) {
            EncodedVideoOutputBufferCopier.copy(ByteBuffer.allocate(4), -1, 1)
        }
    }

    @Test
    fun rejectsNegativeSize() {
        assertThrows(IllegalArgumentException::class.java) {
            EncodedVideoOutputBufferCopier.copy(ByteBuffer.allocate(4), 0, -1)
        }
    }

    @Test
    fun rejectsRangeBeyondLimit() {
        val buffer = ByteBuffer.allocate(8)
        buffer.limit(5)
        assertThrows(IllegalArgumentException::class.java) {
            EncodedVideoOutputBufferCopier.copy(buffer, 4, 2)
        }
    }
}
