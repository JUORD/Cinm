package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YuvColorMetadataResolverTest {
    @Test
    fun mapsBt709FullRange() {
        val result = YuvColorMetadataResolver.resolve(YuvColorMetadata(1, 1, 3))
        assertEquals(YuvColorSpec(YuvColorStandard.BT709, YuvColorRange.FULL), result.spec)
        assertTrue(result.unresolvedFields.isEmpty())
        assertEquals(3, result.colorTransfer)
        assertTrue(result.isUsableForSdrMatrixConversion)
    }

    @Test
    fun mapsBothBt601VariantsToBt601Matrix() {
        assertEquals(
            YuvColorStandard.BT601,
            YuvColorMetadataResolver.resolve(YuvColorMetadata(2, 2, null)).spec?.standard
        )
        assertEquals(
            YuvColorStandard.BT601,
            YuvColorMetadataResolver.resolve(YuvColorMetadata(4, 2, null)).spec?.standard
        )
    }

    @Test
    fun mapsBt2020LimitedRange() {
        val result = YuvColorMetadataResolver.resolve(YuvColorMetadata(6, 2, 6))
        assertEquals(YuvColorSpec(YuvColorStandard.BT2020, YuvColorRange.LIMITED), result.spec)
        assertEquals(6, result.colorTransfer)
    }

    @Test
    fun missingMetadataDoesNotGuessDefaults() {
        val result = YuvColorMetadataResolver.resolve(YuvColorMetadata(null, null, null))
        assertNull(result.spec)
        assertEquals(setOf("colorStandard", "colorRange"), result.unresolvedFields)
        assertFalse(result.isUsableForSdrMatrixConversion)
    }

    @Test
    fun unknownStandardOrRangeIsRejectedExplicitly() {
        val result = YuvColorMetadataResolver.resolve(YuvColorMetadata(99, 77, 7))
        assertNull(result.spec)
        assertEquals(setOf("colorStandard", "colorRange"), result.unresolvedFields)
        assertEquals(7, result.colorTransfer)
    }

    @Test
    fun transferCharacteristicDoesNotBlockKnownMatrixAndRange() {
        val result = YuvColorMetadataResolver.resolve(YuvColorMetadata(1, 2, 999))
        assertEquals(YuvColorSpec(YuvColorStandard.BT709, YuvColorRange.LIMITED), result.spec)
        assertTrue(result.isUsableForSdrMatrixConversion)
        assertEquals(999, result.colorTransfer)
    }
}
