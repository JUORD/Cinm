# Android video encoder capability inspection

`MediaCodecVideoEncoderCapabilityProbe` enumerates encoders advertising the
exact requested MIME type and captures their advertised video capability
ranges, width/height alignment, bitrate range, frame-rate range, color formats,
and profile/level pairs.

For the exact requested dimensions and frame rate it also calls
`VideoCapabilities.areSizeAndRateSupported`. A snapshot's
`supports(config)` returns true only when all recorded range/alignment checks
pass and that exact platform check returned true. A null exact-check result is
not treated as support.

## Deliberate limits

- The probe is read-only: it does not configure or start a codec.
- It does not select an encoder or silently switch MIME types.
- A listed color format is not yet proof that CINM can feed it correctly.
- No YUV420 plane packing, input-buffer writing, encoder draining, muxing,
  audio passthrough, or output-file creation is implemented here.
- Vendor capability declarations can still be wrong; configuration must be
  attempted with explicit error handling on the actual device.
- A capability inspection failure for one codec is recorded and does not hide
  other matching encoders.

The next implementation step is a separately tested input-format compatibility
policy. It must match a reported color format to a concrete CINM input adapter
before encoder configuration is attempted.
