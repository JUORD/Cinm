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
