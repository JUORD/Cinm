# CINM Enhance — Architecture

## Product constraints
- Android application.
- Traditional computer vision only; no AI inference.
- Offline, on-device processing.
- Preserve source media and audio.
- Bounded-memory streaming architecture.

## Pipeline
1. Media input through Android Storage Access Framework.
2. Media inspection and metadata extraction.
3. Video decode through Android MediaCodec.
4. Frame analysis and motion/blur estimation.
5. Optional enhancement stages.
6. Video encode through MediaCodec.
7. Output validation and export.

## Native boundary
Kotlin owns Android lifecycle, file access, UI, permissions, and job orchestration. C++ owns pixel processing and computationally intensive vision algorithms. JNI is the narrow boundary.

## Implemented foundation
- Native C++ library loaded through JNI.
- Video selection through Android Storage Access Framework.
- Basic video track metadata inspection through MediaExtractor.
- Bounded decode sample through MediaCodec.
- Stride-aware decoded Y-plane sampling that handles row padding, pixel stride, and crop origin; each Image is closed immediately.
- Native C++ luminance, Laplacian-variance, and mean-gradient diagnostics.
- Adjacent-frame coarse block matching on downsampled luma samples.
- OpenCV 4.14.0 Android AAR integration and Farneback forward/backward dense-flow diagnostics on sampled luma frames.
- Diagnostic decode samples up to five frames and retains only the previous small luma sample for motion comparison.
- A separate full-resolution luma decode API copies one bounded frame at a time and delivers it synchronously to a callback; it does not accumulate a frame list. The callback controls downstream processing and must respect its own memory budget.
- Full-resolution luma plane copies are capped at 16,777,216 pixels per frame (about 16 MiB), before allocation. This is a safety ceiling, not a guarantee that every device can process such a frame comfortably.
- A pure Kotlin Y-plane sampler validates strided buffer offsets with Long arithmetic and is covered by JVM tests for padded rows, non-unit pixel stride, crop offsets, and truncated buffers.

## Planned native modules
- core: frame types, pixel formats, shared utilities
- analysis: motion, blur, edges, exposure
- deblur: single-frame and multi-frame restoration
- temporal: alignment and temporal fusion
- resolution: resampling and edge-aware enhancement
- interpolation: motion-compensated frame synthesis
- memory: bounded frame queues and reusable buffers

## Next milestone
Connect the streaming full-resolution luma callback to a bounded frame-processing stage, then profile memory and latency on representative Android devices. Preserve the current small-sample diagnostic path independently. After that, pass decoded frame planes into native C++ and implement measurable per-frame diagnostics:
- luminance statistics
- gradient/edge strength
- local sharpness estimate
- motion estimate between adjacent frames
- confidence score for blur classification

## Non-goals for the first milestone
- No AI models or cloud upload.
- No claim of changing recorded shutter speed.
- No destructive overwrite of the original video.


## First per-frame processing stage
- `LumaFrameProcessor` applies one frame at a time, preserves frame index and presentation timestamp, and returns one processed luma buffer.
- It uses the exact tiled resize path with an explicit scratch-element budget; it does not enqueue or retain video frames.
- Optional unsharp masking is disabled by default and accepts explicit noise/edge parameters. It is not automatically driven by the experimental noise estimator or blur detector.
- This is a luma-only processing stage. It does not preserve chroma, encode a video, mux audio, or export a playable enhanced file.
- The decoder releases each MediaCodec output buffer in a `finally` block, including when the downstream callback fails.
