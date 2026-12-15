package com.cinm.enhance

import android.graphics.ImageFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo

/**
 * Writes a canonical YUV420 frame into a dequeued MediaCodec flexible-image
 * input buffer and queues that buffer.
 *
 * The caller must configure and start the encoder in ByteBuffer mode, then
 * obtain [inputIndex] from dequeueInputBuffer() or onInputBufferAvailable().
 * This adapter never owns the codec lifecycle.
 */
internal object MediaCodecYuv420ImageInputAdapter {

    val descriptor = EncoderInputAdapterDescriptor(
        id = "mediacodec-flexible-yuv420-image",
        colorFormat = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
    )

    /**
     * Returns the full input-buffer capacity submitted to MediaCodec.
     *
     * Android's MediaCodec CTS follows this sequence for flexible YUV input:
     * getInputImage(), fill its planes, getInputBuffer() to obtain the queued
     * input size, then queueInputBuffer(). Calling getInputBuffer() invalidates
     * the previously returned Image for this input index, so it must not be
     * accessed afterwards.
     *
     * If validation or plane writing fails, the input index has not been
     * queued. The caller must abort and release the encoder rather than reuse
     * that outstanding input index.
     */
    fun queueFrame(
        codec: MediaCodec,
        inputIndex: Int,
        frame: DecodedYuv420Frame,
        presentationTimeUs: Long,
        flags: Int = 0
    ): Int {
        require(inputIndex >= 0) { "Encoder input index must not be negative" }
        require(presentationTimeUs >= 0L) {
            "Presentation timestamp must not be negative"
        }

        val image = codec.getInputImage(inputIndex)
            ?: throw UnsupportedOperationException(
                "Encoder did not provide a writable input Image for this buffer"
            )

        try {
            require(image.format == ImageFormat.YUV_420_888) {
                "Encoder input Image must use YUV_420_888"
            }
            require(image.width == frame.width && image.height == frame.height) {
                "Encoder input Image dimensions do not match the frame"
            }

            val planes = image.planes
            require(planes.size == 3) {
                "YUV_420_888 encoder input must expose exactly three planes"
            }

            Yuv420ImagePlaneWriter.write(
                frame = frame,
                yPlane = EncoderImagePlane(
                    planes[0].buffer,
                    planes[0].rowStride,
                    planes[0].pixelStride
                ),
                uPlane = EncoderImagePlane(
                    planes[1].buffer,
                    planes[1].rowStride,
                    planes[1].pixelStride
                ),
                vPlane = EncoderImagePlane(
                    planes[2].buffer,
                    planes[2].rowStride,
                    planes[2].pixelStride
                )
            )
        } catch (error: Throwable) {
            try {
                image.close()
            } catch (closeError: Throwable) {
                error.addSuppressed(closeError)
            }
            throw error
        }

        // This call invalidates the Image returned above for this input index.
        val inputBuffer = codec.getInputBuffer(inputIndex)
            ?: throw IllegalStateException(
                "Encoder input ByteBuffer became unavailable after Image writing"
            )
        val inputSize = inputBuffer.capacity()
        check(inputSize > 0) { "Encoder input buffer has no capacity" }

        codec.queueInputBuffer(
            inputIndex,
            0,
            inputSize,
            presentationTimeUs,
            flags
        )
        return inputSize
    }
}
