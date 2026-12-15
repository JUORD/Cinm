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

## MPEG-4 audio/video track registration

`MediaMuxerVideoTrackWriter` creates an MPEG-4 container at the requested
output path. Register the video format received after encoder
`INFO_OUTPUT_FORMAT_CHANGED` with `addVideoTrack`. If the source contains an
audio track, register its extractor format with `addAudioTrack` as well.
Call `start` only after every desired track has been registered; Android
`MediaMuxer` does not allow adding tracks after startup. Video is mandatory
and audio is optional.

Write encoded video samples with `writeVideoSample` and compressed source
audio samples with `writeAudioSample`. Both preserve supplied presentation
timestamps and flags; codec-configuration and empty buffers are skipped.
The legacy `addVideoTrackAndStart` and `writeSample` methods remain available
for video-only callers.

This is the muxer-side foundation for audio passthrough, not yet a complete
audio/video export pipeline: an audio extractor reader, interleaved scheduling
of audio/video samples, cancellation, and end-to-end orchestration remain
separate work. Finalize with `finish`; on failure, close the writer and treat
the partial output as invalid.

## Compressed source audio reader

`MediaExtractorAudioTrackReader` selects the first source audio track and
exposes its `MediaFormat` for muxer registration. `readNext` copies one
compressed access unit at a time, returns its source presentation timestamp,
and advances the extractor. It does not decode or re-encode audio, so the
source audio codec must be supported by the target MP4 muxer.

The sample buffer is bounded (16 MiB maximum by default). The reader uses
`KEY_MAX_INPUT_SIZE` when present and otherwise uses a 1 MiB initial bound.
Inputs declaring a larger sample size are rejected explicitly rather than
allocating unbounded memory. Encrypted samples are rejected because DRM
decryption is not implemented. MediaExtractor sample flags are not copied
directly into MediaCodec BufferInfo flags.

The reader is streaming infrastructure only. A coordinator must still
interleave audio samples and encoded video samples by presentation timestamp,
register both formats before muxer startup, and handle cancellation and
partial-file cleanup. Some MP4 muxers reject unsupported source audio MIME
types; this must be reported rather than silently dropping audio.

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
