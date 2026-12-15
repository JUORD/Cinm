# YUV420 video processing runner

Yuv420VideoProcessingRunner composes MediaCodecFrameDecoder.decodeYuv420Frames
with Yuv420FrameProcessor. It processes one decoded frame synchronously, passes
the processed YUV420 frame and its resolved color metadata to a caller-owned
consumer, and reports progress only after that consumer returns.

The runner preserves frame index, presentation timestamp, and color metadata.
The existing processor enhances only the Y plane and passes U/V through at the
same dimensions. The consumer must not retain an unbounded number of frames.
Cancellation is checked at each decoded-frame callback; its sentinel propagates
through the decoder so the decoder's finally blocks close the Image, release the
codec output slot, stop/release the codec, and release the extractor.

The color resolution is forwarded, not applied. Missing/unknown matrix or range
metadata remains unresolved and must not be guessed by a future RGB conversion
or encoding stage. The current runner does not encode video, preserve/mux audio,
write a container, or export a playable file. HDR transfer processing, chroma
resampling, and Android device validation remain outstanding.
