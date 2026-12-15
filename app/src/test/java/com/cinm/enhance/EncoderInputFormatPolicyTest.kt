package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class EncoderInputFormatPolicyTest {

    private val config = VideoExportConfig(
        mimeType = "video/avc",
        width = 1280,
        height = 720,
        bitrate = 5_000_000,
        frameRate = 30
    )

    private val planar = 19
    private val semiPlanar = 21
    private val flexible = 0x7F420888

    private fun snapshot(
        colorFormats: List<Int> = listOf(planar, semiPlanar, flexible),
        exactSizeAndRateSupported: Boolean? = true
    ) = VideoEncoderCapabilitySnapshot(
        codecName = "test.encoder",
        mimeType = "video/avc",
        minWidth = 16,
        maxWidth = 3840,
        minHeight = 16,
        maxHeight = 2160,
        widthAlignment = 2,
        heightAlignment = 2,
        minBitrate = 1_000,
        maxBitrate = 50_000_000,
        minFrameRate = 1.0,
        maxFrameRate = 60.0,
        colorFormats = colorFormats,
        profileLevels = emptyList(),
        requestedSizeAndRateSupported = exactSizeAndRateSupported
    )

    @Test
    fun selectsFirstPreferredFormatWithAnExactConcreteAdapter() {
        val planarAdapter = EncoderInputAdapterDescriptor("planar-writer", planar)
        val semiPlanarAdapter = EncoderInputAdapterDescriptor("semi-planar-writer", semiPlanar)

        val result = EncoderInputFormatPolicy.select(
            snapshot(),
            config,
            listOf(planarAdapter, semiPlanarAdapter),
            listOf(semiPlanar, planar)
        )

        assertEquals(
            EncoderInputFormatDecision.Selected(semiPlanarAdapter),
            result
        )
    }

    @Test
    fun doesNotTreatAdvertisedFlexibleFormatAsAnImplementedAdapter() {
        val result = EncoderInputFormatPolicy.select(
            snapshot(colorFormats = listOf(flexible)),
            config,
            emptyList(),
            listOf(flexible)
        )

        assertEquals(
            EncoderInputFormatDecision.Rejected(
                EncoderInputFormatRejection.NO_ADVERTISED_FORMAT_HAS_A_CONCRETE_ADAPTER
            ),
            result
        )
    }

    @Test
    fun selectsRegisteredFlexibleImageAdapterWhenCodecAdvertisesIt() {
        val registered = EncoderInputAdapterRegistry.available()
        val flexibleAdapter = registered.single()

        assertEquals("mediacodec-flexible-yuv420-image", flexibleAdapter.id)
        assertEquals(flexible, flexibleAdapter.colorFormat)

        val result = EncoderInputFormatPolicy.select(
            snapshot(colorFormats = listOf(flexible)),
            config,
            registered,
            listOf(flexible)
        )

        assertEquals(
            EncoderInputFormatDecision.Selected(flexibleAdapter),
            result
        )
    }

    @Test
    fun rejectsAdapterFormatNotAdvertisedByCodec() {
        val adapter = EncoderInputAdapterDescriptor("planar-writer", planar)

        val result = EncoderInputFormatPolicy.select(
            snapshot(colorFormats = listOf(semiPlanar)),
            config,
            listOf(adapter),
            listOf(planar)
        )

        assertEquals(
            EncoderInputFormatDecision.Rejected(
                EncoderInputFormatRejection.NO_ADVERTISED_FORMAT_HAS_A_CONCRETE_ADAPTER
            ),
            result
        )
    }

    @Test
    fun rejectsWhenExactCodecConfigurationIsNotConfirmed() {
        val adapter = EncoderInputAdapterDescriptor("planar-writer", planar)

        val result = EncoderInputFormatPolicy.select(
            snapshot(exactSizeAndRateSupported = null),
            config,
            listOf(adapter),
            listOf(planar)
        )

        assertEquals(
            EncoderInputFormatDecision.Rejected(
                EncoderInputFormatRejection.REQUESTED_CODEC_CONFIGURATION_UNSUPPORTED
            ),
            result
        )
    }

    @Test
    fun preservesTheSelectedAdapterInstance() {
        val adapter = EncoderInputAdapterDescriptor("semi-planar-writer", semiPlanar)

        val result = EncoderInputFormatPolicy.select(
            snapshot(),
            config,
            listOf(adapter),
            listOf(semiPlanar)
        )

        require(result is EncoderInputFormatDecision.Selected)
        assertSame(adapter, result.adapter)
    }
}
