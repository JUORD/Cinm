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

## Input-format compatibility policy

`EncoderInputFormatPolicy` intersects the codec's advertised color formats
with explicitly registered `EncoderInputAdapterDescriptor` instances. It
chooses the first exact match in the caller-provided preference order and
rejects the request if the codec configuration is not confirmed.

An advertised color format is not itself an input adapter. In particular,
`COLOR_FormatYUV420Flexible` is not treated as planar or semiplanar byte
packing. A future flexible-format adapter must use the appropriate Android
Image input path and be tested on devices before it is registered.

CINM currently has no production encoder input writer registered. Therefore,
the safe current outcome is rejection rather than pretending that a listed
format can be fed to the encoder. The policy is an independently tested
boundary for adding real adapters later.

## Deliberate limits

- The probe is read-only: it does not configure or start a codec.
- It does not select an encoder or silently switch MIME types.
- No YUV420 input-buffer writing, encoder draining, muxing, audio passthrough,
  or output-file creation is implemented here.
- Vendor capability declarations can still be wrong; configuration must be
  attempted with explicit error handling on the actual device.
- A capability inspection failure for one codec is recorded and does not hide
  other matching encoders.

## Next implementation boundary

Implement and test one concrete input adapter for a specific MediaCodec input
mode. Only after its byte layout and lifecycle are explicit should CINM
configure/start an encoder, submit bounded frames, drain encoded output, and
then introduce muxing and audio handling.
