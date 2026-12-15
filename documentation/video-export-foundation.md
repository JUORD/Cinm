# Video export foundation

CINM has codec and muxer primitives, a bounded payload interleaver, and a
pure completion gate. A complete end-to-end Android audio/video export
coordinator is still not implemented.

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
timestamps are preserved exactly when strictly increasing; duplicates or
regressions are rejected to avoid shifting video relative to passthrough audio.
Input EOS is signaled separately.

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

## MPEG-4 audio/video track registration

`MediaMuxerVideoTrackWriter` creates an MPEG-4 container at the requested
output path. Register the video format received after encoder
`INFO_OUTPUT_FORMAT_CHANGED` with `addVideoTrack`. If the source contains a
supported AAC audio track, register its extractor format with `addAudioTrack`
as well. Call `start` only after every desired track has been registered;
Android `MediaMuxer` does not allow adding tracks after startup. Video is
mandatory and audio is optional.

Write encoded video samples with `writeVideoSample` and compressed source
audio samples with `writeAudioSample`. Both preserve supplied presentation
timestamps; empty and codec-configuration buffers are skipped. Only the
key-frame flag is forwarded to the muxer.

## Compressed source audio reader

Use `MediaExtractorAudioTrackReader.openIfSupported(context, uri)` to probe
the source audio track. It returns one of three explicit outcomes:
`NoAudioTrack` (normal silent-video case), `Ready(reader)` (AAC passthrough
reader; caller must close it), or `Unsupported(reason)` (audio exists but
cannot safely be copied into the MP4 output). Unsupported audio is never
silently dropped. The factory owns the probe extractor on every path; ownership
transfers to the returned reader only for `Ready`.

The reader exposes the source `MediaFormat` for muxer registration.
`readNext` copies one compressed access unit at a time, returns its original
source presentation timestamp, and advances the extractor. It does not decode
or re-encode audio. Only `audio/mp4a-latm` is currently allowed by the
passthrough policy; other codecs are explicitly unsupported.

The sample buffer is bounded (16 MiB maximum by default). The reader uses
`KEY_MAX_INPUT_SIZE` when present and otherwise uses a 1 MiB initial bound.
Inputs declaring a larger sample size are rejected explicitly rather than
allocating unbounded memory. Encrypted samples are rejected because DRM
decryption is not implemented. MediaExtractor sample flags are not copied
directly into MediaCodec BufferInfo flags.

## Bounded timestamp interleaving

`TimestampInterleavePolicy` tracks one pending timestamp per active stream.
It does not retain payloads. `TimestampInterleavedSampleBuffer` couples that
policy to one pending encoded payload per stream, so the coordinator can
retain at most one audio access unit and one encoded video sample while
maintaining global presentation-time order.

The caller offers a payload, checks `peekNext`, writes the returned sample to
the muxer, and calls `markWritten` only after the muxer write succeeds. A
write failure therefore does not silently discard the pending payload. An
active stream must provide its next timestamp before the other stream can be
safely advanced; marking a stream ended removes that lookahead requirement.
Equal timestamps are resolved video-first. The buffer is single-thread-confined
and does not own codecs, extractors, or the muxer.

## Export completion gate

`VideoExportCompletionGate` is a pure, single-thread-confined lifecycle
validator for the future Android coordinator. It requires the video output
format, every selected audio format, muxer startup, at least one decoded and
queued video frame, decoder EOS, encoder input EOS, encoder output EOS, and
audio EOS when audio is selected. It also refuses finalization while either
track still has a pending sample, or after cancellation/failure.

The gate does not replace checking Android return values. The coordinator must
report a milestone only after the corresponding platform operation succeeds.
In particular, a decode report that stops at a frame limit without the actual
decoder EOS flag must not be treated as a complete source.

## Remaining export stages

1. Build the Android orchestration layer that feeds processed frames to the
   encoder while draining output and handling input backpressure.
2. Coordinate audio extraction, encoder output, format registration, muxer
   startup, and globally ordered writes using the bounded sample buffer and
   completion gate.
3. Add cancellation, decoder EOS validation, partial-file cleanup, and
   deterministic resource ownership.
4. Validate AAC passthrough and real MediaCodec behavior on physical devices;
   JVM tests cannot validate vendor codec behavior.

HDR remains unsupported by the current processing path. The decoder preserves
the transfer characteristic but does not perform transfer conversion, HDR
tone mapping, or primaries conversion. Export must not label processed SDR
samples as HDR.
