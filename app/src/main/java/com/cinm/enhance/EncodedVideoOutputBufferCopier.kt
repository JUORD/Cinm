package com.cinm.enhance

import java.nio.ByteBuffer

/** Copies one MediaCodec output range into an independently owned byte array. */
internal object EncodedVideoOutputBufferCopier {
    fun copy(buffer: ByteBuffer, offset: Int, size: Int): ByteArray {
        require(offset >= 0) { "Encoded output offset must not be negative" }
        require(size >= 0) { "Encoded output size must not be negative" }
        val end = offset.toLong() + size.toLong()
        require(end <= buffer.limit().toLong()) {
            "Encoded output range exceeds the buffer limit"
        }
        val result = ByteArray(size)
        val view = buffer.duplicate()
        view.position(offset)
        view.limit(end.toInt())
        view.get(result)
        return result
    }
}
