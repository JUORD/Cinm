package com.cinm.enhance

/**
 * A concrete encoder input adapter that CINM can invoke to write one frame.
 *
 * Merely advertising a MediaCodec color format does not create an adapter.
 * Register a descriptor only when its writer has a tested byte-layout
 * implementation for that exact color format.
 */
data class EncoderInputAdapterDescriptor(
    val id: String,
    val colorFormat: Int
) {
    init {
        require(id.isNotBlank()) { "Adapter id must not be blank" }
        require(colorFormat > 0) { "Encoder color format must be positive" }
    }
}

enum class EncoderInputFormatRejection {
    REQUESTED_CODEC_CONFIGURATION_UNSUPPORTED,
    NO_ADVERTISED_FORMAT_HAS_A_CONCRETE_ADAPTER
}

sealed interface EncoderInputFormatDecision {
    data class Selected(
        val adapter: EncoderInputAdapterDescriptor
    ) : EncoderInputFormatDecision

    data class Rejected(
        val reason: EncoderInputFormatRejection
    ) : EncoderInputFormatDecision
}

/**
 * Selects only an exact color-format match between the codec snapshot and a
 * concrete CINM adapter. Preference order is explicit and deterministic.
 *
 * Flexible YUV420 is selectable only because the Image-based adapter is now
 * implemented and explicitly exposed by [EncoderInputAdapterRegistry].
 * Runtime Image availability and plane compatibility must still be checked
 * by that adapter for each configured encoder instance.
 */
object EncoderInputFormatPolicy {

    fun select(
        snapshot: VideoEncoderCapabilitySnapshot,
        config: VideoExportConfig,
        adapters: List<EncoderInputAdapterDescriptor>,
        preferredColorFormats: List<Int>
    ): EncoderInputFormatDecision {
        if (!snapshot.supports(config)) {
            return EncoderInputFormatDecision.Rejected(
                EncoderInputFormatRejection.REQUESTED_CODEC_CONFIGURATION_UNSUPPORTED
            )
        }

        val advertisedFormats = snapshot.colorFormats.toSet()
        for (preferredFormat in preferredColorFormats.distinct()) {
            if (preferredFormat !in advertisedFormats) continue
            val adapter = adapters.firstOrNull {
                it.colorFormat == preferredFormat
            } ?: continue
            return EncoderInputFormatDecision.Selected(adapter)
        }

        return EncoderInputFormatDecision.Rejected(
            EncoderInputFormatRejection.NO_ADVERTISED_FORMAT_HAS_A_CONCRETE_ADAPTER
        )
    }
}
