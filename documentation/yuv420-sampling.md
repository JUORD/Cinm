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

Color conversion, color-range/primaries handling, enhancement, encoding, audio
muxing, and export are not implemented. Android device validation remains
necessary because vendor decoders expose different valid stride layouts and
some decoders may not expose an output Image.


## Row-streaming YUV-to-RGB conversion

`Yuv420ColorConverter` converts canonical planar 8-bit 4:2:0 data to RGB24
one row at a time. It supports BT.601, BT.709, and BT.2020 luma/chroma matrix
coefficients and full or limited quantization range. It uses nearest-neighbor
2x2 chroma reconstruction and reuses a single RGB row buffer, avoiding a
second full-resolution RGB allocation.

The caller must provide the color standard and range from reliable stream or
decoder metadata. The converter intentionally does not guess missing metadata.
The current implementation is a mathematical conversion stage only: transfer
characteristics, HDR tone mapping, primaries conversion, chroma siting variants,
and decoder metadata extraction are not yet implemented. Do not treat it as a
complete color-managed HDR pipeline.


## Color metadata resolution

`YuvColorMetadataResolver` maps Android MediaFormat numeric color-standard
and color-range values to the explicit converter configuration. BT.601 PAL and
NTSC map to the same BT.601 matrix family; BT.709 and BT.2020 remain distinct.
Missing or unknown standard/range values produce an unresolved result and do
not silently select a default. The raw transfer-characteristic value is
preserved but not processed by this SDR matrix-conversion stage.

The resolver is currently a pure mapping primitive with JVM tests. Reading
metadata from MediaFormat and applying a transfer/HDR policy are separate
integration tasks. A known matrix/range alone does not establish that an HDR
frame can safely be converted to display-ready SDR RGB.


## MediaCodec color metadata integration

The YUV420 decoder reads color standard, range, and transfer values from
the negotiated decoder output format, and refreshes the resolution whenever
MediaCodec reports `INFO_OUTPUT_FORMAT_CHANGED`. For individual keys absent
there, it falls back to the compressed input track format. It passes the
current resolved metadata alongside each decoded frame to the synchronous
consumer callback.
Missing/unknown matrix or range values remain explicitly unresolved; callers
must not invoke the RGB converter until they have a usable resolution and a
separate policy for the transfer characteristic.


## Same-resolution YUV420 frame processing bridge

`Yuv420FrameProcessor` now connects decoded planar YUV420 frames to the existing
`LumaFrameProcessor`. It enhances the full-resolution Y plane and carries the
U/V chroma planes through unchanged in geometry, while copying them into
independent output arrays. Frame index and presentation timestamp are preserved.

This bridge deliberately rejects output dimension changes. Resizing luma alone
while leaving chroma at its original sampling grid would produce misaligned
color; chroma resampling must be implemented before resolution enhancement can
be enabled in this YUV path. The bridge is a synchronous single-frame primitive,
not yet a complete video runner, encoder, audio muxer, or export pipeline.


## YUV420 video processing runner

`Yuv420VideoProcessingRunner` now composes the streaming YUV decoder with the
same-resolution YUV frame processor. It forwards each processed frame and its
resolved color metadata synchronously to a consumer, preserves frame timing,
reports progress, and supports callback-boundary cancellation. It does not
retain a frame queue. The runner still does not encode, mux audio, or export a
playable file; unresolved color metadata remains unresolved.
