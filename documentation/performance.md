# Performance and Memory Plan

## Memory
- Never decode an entire video into memory.
- Use a bounded temporal window; initial analysis target is five frames.
- Reuse frame buffers through a pool.
- Process large frames in tiles when supported by the algorithm.
- Release decoded buffers promptly.
- Keep pixel formats explicit and avoid unnecessary YUV/RGB conversions.

## CPU and GPU
The first correct implementation is CPU-based. OpenGL ES shaders may accelerate selected operations after profiling. OpenCV operations are not assumed to run on the GPU automatically.

## Thermal behavior
Measure sustained throughput and device temperature. Reduce concurrency or processing resolution when thermal throttling is detected. Do not promise real-time processing before device testing.

## Initial supported output
The first milestone targets reliable analysis and diagnostic export, not full-resolution enhancement or real-time processing.
