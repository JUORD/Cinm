package com.cinm.enhance

/**
 * Central registry of encoder input writers that are implemented by CINM.
 *
 * Keep this list explicit: a MediaCodec color-format advertisement alone
 * must never be treated as proof that CINM can populate its input buffer.
 */
object EncoderInputAdapterRegistry {

    fun available(): List<EncoderInputAdapterDescriptor> = listOf(
        MediaCodecYuv420ImageInputAdapter.descriptor
    )
}
