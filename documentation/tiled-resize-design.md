# Tiled Luma Resize — Design and Correctness Contract

## Status

Experimental tiled implementations are being validated. The production `LumaEnhancer.resize` implementation remains unchanged; the current full-frame implementation is the reference oracle.

## Objective

Bound temporary resize scratch memory independently of full image dimensions while preserving the existing bicubic and Lanczos-3 sampling behavior. The input luma buffer and final output buffer remain full-frame in this stage. This is a frame-level memory improvement, not yet a streaming video pipeline.

## Existing behavior that must remain invariant

- Pixel-center mapping: `(destination + 0.5) * sourcePerOutput - 0.5`.
- `footprint = max(1.0, sourcePerOutput)`.
- Bicubic uses Catmull-Rom with base radius 2; Lanczos-3 uses base radius 3.
- Effective support radius is `baseRadius * footprint`.
- Support indices are clipped to the source axis bounds; no new border mode may be introduced.
- Weights are normalized by their sum; retain the existing near-zero-sum fallback.
- Pass order remains selected by the smaller full-frame intermediate:
  - horizontal-first: `targetWidth * sourceHeight`
  - vertical-first: `sourceWidth * targetHeight`
- Intermediate precision remains Float32 and final conversion remains round-to-nearest integer, clamped to 0..255.
- Same-size resize continues to return an independent copy.

## Tile model

Tiles are rectangles in destination coordinates. A tile is never allowed to approximate the filter support or truncate a kernel at an internal tile boundary.

For each destination interval on the second-pass axis, calculate the exact union of source indices touched by the existing sampling rule. For each destination coordinate (d):

1. Compute the same pixel-center source coordinate as the reference.
2. Compute the same footprint and radius.
3. Compute the same first and last support indices, clipped only to the real image boundary.
4. Record the minimum and maximum source indices required by the tile.

The first pass is evaluated only for the destination coordinates covered by the tile and for the exact source rows/columns required by the second pass. The second pass reads those cached first-pass values using original source-axis indices. Tile-local storage must never change the coordinate system or the sampling weights.

### Horizontal-first

- Destination tile covers `x = [x0, x1)`, `y = [y0, y1)`.
- Determine the exact source-row union required by the vertical second pass for destination rows `[y0, y1)`.
- Compute horizontal resampling only for destination columns `[x0, x1)` and those required source rows.
- Apply the vertical second pass for each destination pixel in the tile.
- Cache indexing is relative to the first required source row, but support lookup and weights use the original source row indices.

### Vertical-first

- Destination tile covers the same destination rectangle.
- Determine the exact source-column union required by the horizontal second pass for destination columns `[x0, x1)`.
- Compute vertical resampling only for destination rows `[y0, y1)` and those required source columns.
- Apply the horizontal second pass for each destination pixel in the tile.
- Cache indexing is relative to the first required source column, while sampling coordinates and weights remain global.

## Scratch-memory budget and tile sizing

- Introduce a documented maximum scratch-element budget; do not infer safety solely from tile width/height.
- Estimate each candidate tile's exact scratch dimensions using its required source support span.
- Shrink the destination tile (preferably splitting the axis that reduces the scratch product most) until the scratch estimate is within budget.
- Check all products and offsets using `Long` before converting to `Int` or allocating.
- Reject impossible configurations before allocation with a clear argument/state error.
- Keep one scratch buffer per invocation and reuse it across tiles; do not allocate a new array for every tile.
- The output remains bounded by the existing 16,777,216-pixel limit.
- The input and output coexist with scratch memory. Document the total working-set estimate; do not describe scratch limits as total process-memory limits.

A pathological reduction ratio can make one tile's exact support span large even when the destination tile is small. The implementation must not silently exceed the scratch budget. If adaptive two-dimensional splitting cannot satisfy the budget, use a bounded direct-evaluation fallback or fail explicitly; do not truncate support. The fallback choice must be tested and documented before implementation.

## Numerical parity contract

The current full-frame `LumaEnhancer.resize` is the oracle. For every supported method, pass order, and test geometry:

- Tiled output dimensions must match exactly.
- Pixel values must match the oracle within one luma level.
- Constant fields must remain constant, including all image edges and tile boundaries.
- No seams may appear at tile boundaries.
- Reordering tiles must not change output.
- Every output pixel must be written exactly once.

Do not loosen the tolerance to conceal a support-indexing or border-handling defect.

## Required test matrix

1. Both `BICUBIC` and `LANCZOS3`.
2. Horizontal-first and vertical-first pass-order cases.
3. Upscale, downscale, and mixed-axis scaling.
4. Non-integer scale ratios and odd image dimensions.
5. Destination tile sizes including 8, 16, 31, and 64 pixels.
6. Tiles touching each of the four real image boundaries.
7. Constant black, mid-gray, and white fields.
8. Centered impulse and asymmetric patterns near tile boundaries.
9. Checkerboards and high-frequency patterns during strong downscaling.
10. Very small images and the largest supported output dimensions that can be tested safely.
11. Scratch-budget assertions, overflow guards, and allocation-failure behavior.
12. Randomized deterministic geometries compared pixel-by-pixel against the full-frame oracle.

## Current implementation status

The experimental `resizeHorizontalFirstTiled` path performs horizontal-first row-band tiling. The experimental `resizeVerticalFirstTiled` path performs vertical-first rectangular tiling: it computes the exact source-column support for each destination tile, reuses Float32 scratch, preserves global coordinates and reference weights, and adaptively splits tile rows or columns until the caller's budget is met. Both paths preflight the maximum exact support required by any single output row (horizontal-first) or output pixel (vertical-first) before allocating the output buffer, then fail explicitly if the caller's scratch budget cannot hold that minimum. The scratch budget is not a total-memory limit: input, output, and other application allocations remain additional. The public/reference `resize` path remains unchanged. Deterministic parity tests cover both filters, multiple tile dimensions, and scratch-budget rejection. Both paths remain experimental; broader randomized geometry coverage, profiling, and natural-image validation remain outstanding.

## Implementation sequence

1. Extract or share sampling-support calculations without changing the existing reference implementation's behavior.
2. Add a separate experimental tiled entry point; keep `resize` unchanged.
3. Add support-span and tile-memory estimators with overflow tests.
4. Implement horizontal-first tiled processing and establish parity.
5. Implement vertical-first tiled processing and establish parity.
6. Add adaptive tile splitting and scratch reuse.
7. Add seam-focused and randomized parity tests.
8. Run the complete JVM suite and Android debug build in CI.
9. Only after correctness is established, benchmark CPU time, allocations, peak heap, and sustained thermal behavior on representative Android hardware.
10. Consider switching the public resize path only after profiling demonstrates a real benefit and all parity tests pass.

## Non-goals

- This design does not add RGB or chroma processing.
- It does not restore details absent from the source.
- It does not integrate resize with MediaCodec, deblurring, sharpening, interpolation, or export.
- It does not claim real-time performance or a total-RAM guarantee.
- It does not replace natural-image/video quality evaluation.

## Acceptance gate

No production-path replacement until both pass orders and both filters satisfy the parity, seam, boundary, overflow, and scratch-budget tests, followed by a successful CI run. Natural-reference quality and Android-device profiling remain separate gates.
