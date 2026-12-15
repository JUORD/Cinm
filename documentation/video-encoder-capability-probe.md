# Encoder input buffer packing

`Yuv420EncoderBufferPacker` is a pure, bounded packing primitive for a
caller-owned byte-buffer input. It accepts the canonical planar Y/U/V frame
and an explicit `Yuv420EncoderBufferLayout` containing Y stride, slice height,
chroma stride, and chroma storage order (planar U-then-V, interleaved UV, or
interleaved VU).

The layout is mandatory and is never inferred from frame dimensions or a
MediaCodec color-format integer. The caller must obtain it from a verified
codec-specific adapter after successful encoder configuration. Advertising
a color format alone is not enough to establish row strides, slice height,
or chroma byte order.

The packer:
- supports odd frame dimensions using ceil(width/2) by ceil(height/2) chroma;
- validates source plane sizes, all strides, total destination capacity, and
  arithmetic bounds before writing;
- writes active samples only, leaving padding bytes untouched;
- uses absolute ByteBuffer writes relative to the destination's current
  position, and preserves that position;
- allocates no additional frame-sized output buffer.

It does not configure/start MediaCodec, discover a codec's input layout, queue
input buffers, or handle EOS. It must not be registered as a production
adapter until a device-specific configuration path supplies and validates the
layout. The next integration step is a codec adapter that configures a real
encoder, determines a supported input layout, checks the actual input buffer
capacity, packs a frame, and verifies encoded output on physical devices.
