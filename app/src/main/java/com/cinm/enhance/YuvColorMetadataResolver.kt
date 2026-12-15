package com.cinm.enhance

/**
 * Raw color description exposed by Android MediaFormat.
 *
 * Values are kept nullable because Android containers/decoders frequently omit
 * one or more color keys. A missing value is not a license to assume BT.709.
 */
data class YuvColorMetadata(
    val colorStandard: Int?,
    val colorRange: Int?,
    val colorTransfer: Int?
)

/** Result of resolving the matrix and quantization range needed for YUV->RGB. */
data class YuvColorResolution(
    val spec: YuvColorSpec?,
    val unresolvedFields: Set<String>,
    /** Raw Android transfer characteristic is preserved; this stage does not process it. */
    val colorTransfer: Int?
) {
    val isUsableForSdrMatrixConversion: Boolean
        get() = spec != null && unresolvedFields.isEmpty()
}

/**
 * Maps Android MediaFormat color metadata values without depending on Android
 * classes, so the mapping is covered by local JVM tests.
 *
 * Android MediaFormat constants:
 * COLOR_STANDARD_BT709=1, BT601_PAL=2, BT601_NTSC=4, BT2020=6.
 * COLOR_RANGE_FULL=1, COLOR_RANGE_LIMITED=2.
 *
 * Unknown/missing values remain unresolved. Transfer characteristics are
 * retained for later SDR/HDR policy but are deliberately not interpreted here.
 */
internal object YuvColorMetadataResolver {
    fun resolve(metadata: YuvColorMetadata): YuvColorResolution {
        val standard = when (metadata.colorStandard) {
            1 -> YuvColorStandard.BT709
            2, 4 -> YuvColorStandard.BT601
            6 -> YuvColorStandard.BT2020
            else -> null
        }
        val range = when (metadata.colorRange) {
            1 -> YuvColorRange.FULL
            2 -> YuvColorRange.LIMITED
            else -> null
        }
        val unresolved = buildSet {
            if (standard == null) add("colorStandard")
            if (range == null) add("colorRange")
        }
        return YuvColorResolution(
            spec = if (unresolved.isEmpty()) YuvColorSpec(standard!!, range!!) else null,
            unresolvedFields = unresolved,
            colorTransfer = metadata.colorTransfer
        )
    }
}
