# Luma video processing runner

LumaVideoProcessingRunner composes the full-resolution luma decoder callback with
LumaFrameProcessor. It processes one frame synchronously, forwards the processed
frame to a caller-owned consumer, and reports progress only after that consumer
returns. It does not own a frame queue or retain prior frames.

Cancellation is checked at each decoded-frame callback. Cancellation throws an
internal sentinel through the decoder call; MediaCodecFrameDecoder's existing
finally cleanup closes the current Image, releases its output buffer, stops
and releases the codec, and releases the extractor. A cancellation report has
no completed decode report because the decoder call was intentionally interrupted.
The frame delivered at the cancellation boundary is counted as seen but is not
processed.

The consumer is synchronous. A UI caller must invoke the runner from a worker
thread, and its consumer must not accumulate an unbounded list of output frames.
This stage remains luma-only: it does not process chroma, encode video, preserve
audio, or export a playable file. Cancellation latency is bounded by the decoder's
current output callback; it cannot interrupt a codec call already blocked inside
the platform API.
