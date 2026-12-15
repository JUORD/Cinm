package com.cinm.enhance

import android.media.MediaCodecList
import android.media.MediaCodecInfo
import java.io.IOException

/** Read-only snapshot of one device encoder's advertised video capabilities. */
data class VideoEncoderCapabilitySnapshot(
    val codecName: String,
    val mimeType: String,
    val minWidth: Int,
    val maxWidth: Int,
    val minHeight: Int,
    val maxHeight: Int,
    val widthAlignment: Int,
    val heightAlignment: Int,
    val minBitrate: Int,
    val maxBitrate: Int,
    val minFrameRate: Double,
    val maxFrameRate: Double,
    val colorFormats: List<Int>,
    val profileLevels: List<EncoderProfileLevel>,
    /** Null means the platform's exact size/rate check threw or was unavailable. */
    val requestedSizeAndRateSupported: Boolean?
) {
    fun supports(config: VideoExportConfig): Boolean {
        return mimeType.equals(config.mimeType, ignoreCase = true) &&
            config.width in minWidth..maxWidth &&
            config.height in minHeight..maxHeight &&
            config.width % widthAlignment == 0 &&
            config.height % heightAlignment == 0 &&
            config.bitrate in minBitrate..maxBitrate &&
            config.frameRate.toDouble() in minFrameRate..maxFrameRate &&
            requestedSizeAndRateSupported == true
    }
}

data class EncoderProfileLevel(val profile: Int, val level: Int)

data class VideoEncoderCapabilityReport(
    val requestedMimeType: String,
    val encoders: List<VideoEncoderCapabilitySnapshot>,
    /** Per-codec failures are reported instead of aborting the full inventory. */
    val inspectionFailures: List<String>
)

/**
 * Enumerates Android video encoders and records their advertised capabilities.
 *
 * This class does not configure or start a codec, allocate output buffers,
 * select an encoder, or create a file. Callers must still choose an input
 * color format that the subsequent encoder input adapter can actually write.
 */
class MediaCodecVideoEncoderCapabilityProbe {

    fun inspect(config: VideoExportConfig): VideoEncoderCapabilityReport {
        val encoders = ArrayList<VideoEncoderCapabilitySnapshot>()
        val failures = ArrayList<String>()

        val codecInfos = try {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
        } catch (error: Exception) {
            throw IOException("Unable to enumerate Android media codecs", error)
        }

        for (codecInfo in codecInfos) {
            if (!codecInfo.isEncoder) continue

            val matchingType = codecInfo.supportedTypes.firstOrNull {
                it.equals(config.mimeType, ignoreCase = true)
            } ?: continue

            try {
                val capabilities = codecInfo.getCapabilitiesForType(matchingType)
                val video = capabilities.videoCapabilities ?: continue
                val widths = video.supportedWidths
                val heights = video.supportedHeights
                val bitrates = video.bitrateRange
                val frameRates = video.supportedFrameRates

                val exactSizeAndRate = try {
                    video.areSizeAndRateSupported(
                        config.width,
                        config.height,
                        config.frameRate.toDouble()
                    )
                } catch (_: RuntimeException) {
                    null
                }

                encoders.add(
                    VideoEncoderCapabilitySnapshot(
                        codecName = codecInfo.name,
                        mimeType = matchingType,
                        minWidth = widths.lower,
                        maxWidth = widths.upper,
                        minHeight = heights.lower,
                        maxHeight = heights.upper,
                        widthAlignment = video.widthAlignment,
                        heightAlignment = video.heightAlignment,
                        minBitrate = bitrates.lower,
                        maxBitrate = bitrates.upper,
                        minFrameRate = frameRates.lower,
                        maxFrameRate = frameRates.upper,
                        colorFormats = capabilities.colorFormats.toList(),
                        profileLevels = capabilities.profileLevels.map {
                            EncoderProfileLevel(it.profile, it.level)
                        },
                        requestedSizeAndRateSupported = exactSizeAndRate
                    )
                )
            } catch (error: Exception) {
                failures.add("${codecInfo.name}: ${error.javaClass.simpleName}")
            }
        }

        return VideoEncoderCapabilityReport(
            requestedMimeType = config.mimeType,
            encoders = encoders,
            inspectionFailures = failures
        )
    }
}
