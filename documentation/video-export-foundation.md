# Video export foundation

The export pipeline is not implemented yet. The current decoder and YUV420
processing runner can deliver one processed frame at a time, but there is no
MediaCodec encoder, MediaMuxer, audio passthrough, or playable-file export.

## Codec-independent export request

`VideoExportConfig` validates a requested video MIME type, positive dimensions,
a bounded frame pixel count, positive bitrate, frame rate (1–120 fps), and
I-frame interval. It intentionally does not require even dimensions: alignment
requirements differ by encoder and must be checked against the selected
MediaCodec capabilities before configuring an encoder or creating an output.

Passing this validation does not prove that a device supports the requested
codec, dimensions, bitrate, profile, level, or input color format. The encoder
stage must query and validate those capabilities and report unsupported
requests explicitly.

## Presentation timestamps

`ExportTimestampSequencer` preserves source presentation timestamps whenever
they are strictly increasing. Duplicate or regressing values are replaced with
the previous output timestamp plus one nominal frame duration. Negative source
timestamps are rejected. Arithmetic overflow is surfaced rather than wrapped.

This is a defensive encoder-input policy, not a frame-rate converter. It does
not synthesize or drop frames, infer variable frame rate, or change the
decoder's source timestamps.

## Required next stages

1. Query encoder capabilities and negotiate a supported input format, size,
   bitrate mode, profile/level, and color description.
2. Implement bounded YUV420 input writing with explicit plane strides and
   chroma layout handling.
3. Drain encoded output and wait for the encoder output-format change before
   starting MediaMuxer.
4. Preserve encoded presentation timestamps and mux the video track.
5. Add optional audio-track passthrough with independent extractor timing,
   track selection, and correct muxer startup ordering.
6. Define cancellation, partial-file cleanup, and finalization semantics.
7. Validate on physical devices and codecs; JVM tests cannot validate vendor
   MediaCodec behavior.

HDR remains unsupported by the current processing path. The decoder preserves
the transfer characteristic but does not perform transfer conversion, HDR
tone mapping, or primaries conversion. Export must not label processed SDR
samples as HDR.
