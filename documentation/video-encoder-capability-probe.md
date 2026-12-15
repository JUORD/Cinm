# Flexible YUV420 encoder Image-plane writer

`Yuv420ImagePlaneWriter` copies a canonical planar Y/U/V frame into three
writable encoder input Image planes. It is designed for a MediaCodec encoder
configured with `COLOR_FormatYUV420Flexible`, where the actual plane buffers,
row strides, and pixel strides are obtained from `Image.Plane`.

The writer:
- validates all three planes before writing any samples;
- uses each plane's current buffer position, row stride, and pixel stride;
- supports odd luma dimensions and ceil-divided chroma dimensions;
- handles interleaved chroma views when U/V plane buffers expose pixel stride 2;
- preserves ByteBuffer positions and writes without a frame-sized allocation;
- rejects read-only, undersized, or internally inconsistent plane layouts.

This is a tested plane-copy primitive, not yet a MediaCodec encoder adapter.
No codec is configured or started, no input Image is dequeued, and no encoded
output is produced. A runtime adapter must still verify that the configured
encoder actually accepts flexible YUV420 input and returns a writable
`getInputImage(index)` with matching dimensions. Device/vendor behavior must
be validated on physical hardware before enabling export.
