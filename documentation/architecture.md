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

## Planned native modules
- core: frame types, pixel formats, shared utilities
- analysis: motion, blur, edges, exposure
- deblur: single-frame and multi-frame restoration
- temporal: alignment and temporal fusion
- resolution: resampling and edge-aware enhancement
- interpolation: motion-compensated frame synthesis
- memory: bounded frame queues and reusable buffers

## First milestone
Import a video, inspect metadata, decode a small bounded sequence, estimate motion blur, visualize diagnostics, and export a report without modifying the source.

## Non-goals for milestone one
- No AI models or cloud upload.
- No claim of changing recorded shutter speed.
- No destructive overwrite of the original video.
