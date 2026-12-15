# Flexible YUV420 encoder Image-plane input

CINM now has a MediaCodec adapter that connects the tested
`Yuv420ImagePlaneWriter` to an actual dequeued encoder input buffer:
`MediaCodecYuv420ImageInputAdapter`.

## Contract

The caller must:
1. Configure the selected encoder in ByteBuffer mode with
   `COLOR_FormatYUV420Flexible`.
2. Start the codec.
3. Obtain an input index from `dequeueInputBuffer()` or
   `onInputBufferAvailable()`.
4. Call `queueFrame(codec, inputIndex, frame, presentationTimeUs, flags)`.

The adapter then:
- obtains the writable input image using `getInputImage(inputIndex)`;
- rejects a null image, any format other than `YUV_420_888`, mismatched
  dimensions, or a plane count other than three;
- maps each Android `Image.Plane` buffer, row stride, and pixel stride to
  the tested plane writer without inferring memory layout;
- obtains `getInputBuffer(inputIndex)` after writing to retrieve the full
  input-buffer capacity, then queues that full capacity with the requested
  timestamp and flags.

Calling `getInputBuffer()` invalidates the Image previously returned for
that input index. CINM does not access the Image after that call. This
ordering and the full-capacity queue size follow the Android Compatibility
Test Suite's flexible-YUV encoder path.

If image validation or plane writing fails, the input index is not queued.
The caller must abort and release that encoder instance; it must not reuse
the outstanding input index. The adapter does not configure, start, stop, or
release the codec, drain encoded output, create a muxer, preserve audio, or
write an export file.

## Adapter registration and selection

`EncoderInputAdapterRegistry.available()` is the explicit production list
of implemented encoder input writers. It currently exposes
`MediaCodecYuv420ImageInputAdapter.descriptor` for
`COLOR_FormatYUV420Flexible`. The format policy can select it only when
the codec snapshot advertises the same color format and the requested codec
configuration is confirmed supported.

A capability advertisement is not a runtime guarantee: a null or
incompatible input Image is a hard rejection for that encoder instance.
The registry must be updated whenever another fully implemented writer is
added; do not infer support from codec color-format constants alone.

The existing writer validates all three planes before copying, honors
independent row/pixel strides and buffer positions, and supports odd frame
dimensions. The adapter requires the encoder Image dimensions to exactly
match the processed frame dimensions.

This is the first MediaCodec input bridge, not a complete export pipeline.
Encoded-output draining, output-format/CSD handling, MediaMuxer integration,
audio passthrough, cancellation, partial-file cleanup, and physical-device
validation remain outstanding. CI verifies compilation and JVM tests only;
it does not establish that a particular vendor codec accepts this path.
