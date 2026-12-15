# Algorithms and Validation

## Implemented frame diagnostics

The app downsamples each decoded Y (luma) plane to at most 160x90. It calculates mean luma, Laplacian variance, and mean gradient magnitude. These are diagnostic signals, not a standalone blur detector.

## Motion analysis

A coarse native block matcher compares adjacent samples using 8x8 blocks, a four-pixel search radius, SAD, low-texture rejection, and best-versus-second-best uniqueness. It reports median displacement, matching error, valid blocks, and a valid-block ratio. The ratio is not calibrated probability.

OpenCV Farneback dense flow calculates forward and backward flow at up to 160x90. The app reports median vectors, magnitude, high-motion fraction, forward/backward consistency, and valid pixel count. These measurements are diagnostics; they are not yet used for warping or output-frame synthesis.

## Blur analysis

Two advisory estimators run on sampled frames:

1. Motion evidence fusion combines Farneback flow, spatial edge coherence/density, and softness measures. Its score is a heuristic agreement score, not a probability.
2. Directional edge-spread estimation samples edge profiles in four gradient-normal orientations (0, 45, 90, 135 degrees), measures approximate 10%-to-90% transition widths, and compares perpendicular populations.

The directional estimator reports a candidate direction, excess edge-spread width, anisotropy ratio, and sample counts. Excess spread is not a recovered shutter duration or confirmed physical PSF length. Synthetic tests do not establish accuracy on natural footage, camera shake, rolling shutter, or mixed object/camera motion.

## Single-frame deconvolution — experimental primitive

DirectionalRichardsonLucy is a CPU-only Richardson-Lucy primitive for an assumed straight-line uniform motion PSF. It uses bilinear sampling and its scatter adjoint, sensitivity normalization, bounded updates, optional caller-supplied residual soft-thresholding, and output clamping. It is not connected to MediaCodec, UI, or video export. Incorrect PSF assumptions can amplify noise, ringing, halos, or false texture. It cannot recover information never recorded.

## Luma noise estimation — experimental, not connected

LumaNoiseEstimator estimates additive luma noise from locally flat regions using a four-neighbour prediction residual and MAD. It rejects strong gradients and excessive local range. The reported support score is heuristic, not calibrated probability. It remains disconnected from deconvolution. Compression, demosaicing, sharpening, texture and spatially varying noise can bias the estimate.

## Resolution and sharpening primitives — experimental, not connected

LumaEnhancer provides two CPU-only luma resamplers: bicubic (Catmull-Rom) and Lanczos-3. It performs separable horizontal and vertical sampling, widens the reconstruction footprint for downscaling, clamps output to 8-bit range, and limits output allocation to 16,777,216 pixels.

The separable resize now chooses horizontal-first or vertical-first processing based on the smaller intermediate plane. Intermediate samples use FloatArray rather than DoubleArray, and the intermediate plane is independently limited to 16,777,216 pixels. This bounds the intermediate element storage to at most 64 MiB (excluding array/object overhead and the input/output buffers). Requests exceeding either pixel limit fail before allocating the intermediate or output. The selected pass order can change floating-point rounding slightly; both orders are covered by constant-field tests and deterministic pixel-by-pixel comparisons against an independent horizontal-first Double-precision reference (tolerance: one luma level) for bicubic and Lanczos-3, including mixed up/down-scaling.

Resampling changes dimensions but cannot guarantee recovery of true missing detail. The current implementation still allocates the complete input, intermediate plane, and output; it is not a streaming or tiled video-frame pipeline, and its memory budget must be profiled on target devices before production use.

The same class provides a conservative 5-point unsharp-mask primitive with caller-supplied amount, noise threshold and edge threshold. It leaves image borders unchanged, and does not automatically estimate noise or adapt its parameters per scene. Sharpening can create halos and amplify compression artifacts; the thresholds are controls, not a learned or calibrated edge/noise classifier.

JVM tests cover constant-field preservation for both pass orders, output dimensions/range, same-size copying, edge response, flat-field stability, zero-strength identity, output allocation limits, and invalid inputs. These are algorithm unit tests only. Neither resampling nor sharpening is connected to MediaCodec, the UI, or export. Before integration, benchmark quality on natural reference images and profile CPU time and memory on target Android devices.

## Frame interpolation — planned

Candidate methods: dense optical flow, forward/backward warping, occlusion handling, and motion-vector consistency checks.

## Quality evaluation

Use PSNR and SSIM where a reference exists, plus temporal consistency, edge preservation, artifact rate, processing time, peak memory, and thermal behavior.


Additional synthetic frequency/geometry checks cover checkerboard anti-aliasing during strong downscaling, black/white constant-field behavior at borders, and approximate symmetry of a centered impulse response for both resamplers. These tests probe sampling behavior and boundary handling; they do not replace evaluation on natural reference images or device profiling.
