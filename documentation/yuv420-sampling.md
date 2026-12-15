# YUV 4:2:0 plane sampling

Yuv420PlaneSampler copies Android Image YUV planes into tightly packed planar
Y, U, and V arrays. It reads each plane independently and honors that plane's
rowStride and pixelStride, so planar and semiplanar chroma layouts are both
representable without assuming U/V adjacency.

The output luma dimensions match the crop. Chroma dimensions are ceil(width/2)
by ceil(height/2), including odd frame dimensions. Crop left/top must be even:
odd-origin crops change chroma siting and need an explicit resampling policy;
this implementation rejects them rather than silently shifting color.

The luma plane is capped at 16,777,216 samples and total Y+U+V storage at
25,165,824 samples before allocation. These caps bound copied arrays only;
they do not include decoder buffers, source Image storage, encoder buffers,
or temporary conversion memory.

This is a pure Kotlin sampling primitive with synthetic JVM tests. It is not
yet connected to MediaCodecFrameDecoder, color conversion, frame processing,
MediaCodec encoding, audio muxing, or export. Android device validation is
still required because vendor decoders can expose different valid stride and
buffer layouts.

## MediaCodec streaming integration

The sampler is connected to MediaCodecFrameDecoder through `decodeYuv420Frames`.
The decoder accepts only 8-bit `YUV_420_888` output Images, validates the three
planes, copies each frame synchronously, and preserves its presentation
timestamp. The Image is closed and the codec output slot is released in
`finally` blocks, including when sampling or the consumer callback fails.
Unsupported Image formats and unavailable output Images fail explicitly.
The callback must not retain an unbounded number of frames.

## Row-streaming YUV-to-RGB conversion

`Yuv420ColorConverter` converts canonical planar 8-bit 4:2:0 data to RGB24
one row at a time. It supports BT.601, BT.709, and BT.2020 luma/chroma matrix
coefficients and full or limited quantization range. It uses nearest-neighbor
2x2 chroma reconstruction and reuses a single RGB row buffer, avoiding a
second full-resolution RGB allocation.

The caller must provide the color standard and range from reliable stream or
decoder metadata. The converter intentionally does not guess missing metadata.
Transfer characteristics, HDR tone mapping, primaries conversion, and
chroma-siting variants are not implemented; this is not a complete HDR pipeline.

## Color metadata resolution

`YuvColorMetadataResolver` maps Android MediaFormat numeric color-standard
and color-range values to explicit converter configuration. BT.601 PAL and
NTSC map to the same matrix family; BT.709 and BT.2020 remain distinct.
Missing or unknown standard/range values produce an unresolved result.
The raw transfer characteristic is preserved but not processed by this SDR
matrix-conversion stage.

## MediaCodec color metadata integration

The YUV420 decoder reads color standard, range, and transfer values from
the negotiated decoder output format, refreshing the resolution whenever
MediaCodec reports `INFO_OUTPUT_FORMAT_CHANGED`. For keys absent there, it
falls back to the compressed input track format. Current metadata accompanies
each decoded frame. Unknown values remain unresolved.

## YUV420 frame processing and chroma resampling

`Yuv420FrameProcessor` applies the existing tiled luma resize/enhancement and
resamples U and V onto the corresponding target 4:2:0 sampling grid. Chroma
dimensions use ceil(targetWidth/2) by ceil(targetHeight/2), including odd
target sizes. The chroma resampler uses center-aligned bilinear interpolation
on unsigned 8-bit samples and clamps edge coordinates. Same-size operations
still return independent plane copies.

This stage now supports resolution changes without resizing luma alone and
misaligning chroma. It remains a synchronous single-frame primitive. It does
not encode, mux audio, or export a playable video.

## YUV420 video processing runner

`Yuv420VideoProcessingRunner` composes streaming decode with per-frame
processing, forwards color metadata, preserves timestamps, reports progress,
and supports callback-boundary cancellation without retaining a frame queue.
