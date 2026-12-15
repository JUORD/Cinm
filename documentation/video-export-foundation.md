# Video export foundation

The export foundation includes codec-independent validation, encoder
capability inspection, explicit input-adapter selection, a flexible YUV420
MediaCodec input adapter, a bounded encoder session, and an MPEG-4 video-track
muxer writer. A complete audio/video export pipeline is still not implemented.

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

## Encoder input selection

`EncoderInputAdapterRegistry` lists only implemented input writers.
`EncoderInputFormatPolicy` selects an adapter only when its exact color format
is advertised by the selected codec and the codec snapshot confirms the
requested size and frame rate. CINM currently registers the flexible
YUV420_888 Image-plane writer. Runtime input Image availability and plane
compatibility are checked for each queued frame.

## MediaCodec encoder session

`MediaCodecVideoEncoderSession.create` validates the capability snapshot,
selects the concrete adapter, creates the named encoder, configures bitrate,
frame rate, I-frame interval, dimensions, and input color format, then starts
the codec.

The session is single-thread-confined. `queueFrame` obtains an available
input index and writes one processed YUV420 frame. If no input slot is ready,
it returns false without consuming the source timestamp. Source presentation
timestamps are preserved when strictly increasing; duplicates or regressions
are advanced by one nominal frame duration. Input EOS is signaled separately.

`drain` dequeues at most one output event per call. On
`INFO_OUTPUT_FORMAT_CHANGED`, the caller receives the encoder output format;
this includes codec-specific data needed by a muxer. For each non-empty output
buffer, CINM copies only the reported offset/size range before releasing the
MediaCodec buffer, and forwards the presentation timestamp and flags. The
caller must continue draining until output EOS is observed.

The session owns and releases the codec. It does not own a file descriptor or
muxer and does not preserve audio. Call `close` on every terminal path. If
input Image writing fails after an input index is dequeued, the session is
closed; that outstanding input index must not be reused.

## MPEG-4 video track

`MediaMuxerVideoTrackWriter` creates an MPEG-4 container at the requested
output path. The caller supplies the encoder output format after
`INFO_OUTPUT_FORMAT_CHANGED`; the writer adds the video track and starts the
muxer only then. Encoded samples are written with their presentation timestamps.
Codec-configuration buffers are skipped because codec-specific data belongs
to the output format, not the media sample stream.

The writer finalizes the container with `stop` and releases the muxer. It is
single-track at this stage: audio track registration and coordinated muxer
startup are a separate stage. A muxer that fails during writing or finalization
must be closed, and its partial output must be treated as invalid.

## Presentation timestamps

`ExportTimestampSequencer` preserves source presentation timestamps whenever
they are strictly increasing. Duplicate or regressing values are replaced with
the previous output timestamp plus one nominal frame duration. Negative source
timestamps are rejected. Arithmetic overflow is surfaced rather than wrapped.

This is a defensive encoder-input policy, not a frame-rate converter. It does
not synthesize or drop frames, infer variable frame rate, or change the
decoder's source timestamps.

## Remaining export stages

1. Connect the streaming decoder/processor runner to this encoder session.
2. Add audio-track passthrough and coordinated muxer startup ordering.
3. Define cancellation, partial-file cleanup, and finalization semantics.
4. Validate on physical devices and codecs; JVM tests cannot validate vendor
   MediaCodec behavior.

HDR remains unsupported by the current processing path. The decoder preserves
the transfer characteristic but does not perform transfer conversion, HDR
tone mapping, or primaries conversion. Export must not label processed SDR
samples as HDR.
