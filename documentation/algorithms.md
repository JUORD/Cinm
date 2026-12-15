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

The directional estimator reports a candidate direction, excess edge-spread width, anisotropy ratio, and sample counts. Excess spread is not a recovered shutter duration or confirmed physical PSF length. Synthetic tests cover horizontal, vertical and diagonal box blur, approximately isotropic Gaussian-like softening, sharp-edge evidence, and invalid dimensions. They do not establish accuracy on natural footage, camera shake, rolling shutter, or mixed object/camera motion.

## Single-frame deconvolution — experimental primitive

DirectionalRichardsonLucy is an initial CPU-only Richardson-Lucy implementation for an assumed straight-line, uniform motion point-spread function (PSF). It accepts an 8-bit grayscale plane, a caller-supplied direction and kernel length, and a bounded iteration count (1–12). It uses bilinear sampling for non-axis-aligned directions, a scatter-based mathematical adjoint of that exact forward sampler, sensitivity normalization at image boundaries, optional residual soft-thresholding controlled by a caller-supplied noise sigma, bounded correction ratios, relaxed updates, and output clamping.

Important limitations:
- It is not connected to MediaCodec, the UI, or video export; it is an algorithm primitive only.
- It requires a plausible PSF direction and length. The current edge-spread heuristic is not accurate enough to drive it automatically.
- A wrong PSF can amplify noise and create ringing, halos, or false texture. Residual soft-thresholding (`noiseSigma`) is an optional damping heuristic, not an automatic noise estimator or a full statistical/TV prior. Too large a value can suppress weak real detail; conservative updates do not eliminate artifacts.
- It is single-frame and cannot recover information that was never recorded.
- Current JVM tests use a controlled synthetic step edge and compare interior mean absolute error. This is a smoke test, not a perceptual benchmark or proof of real-video improvement.

JVM validation checks the forward/adjoint inner-product identity for a diagonal PSF, synthetic restoration error for horizontal, vertical, and diagonal motion, and whether residual damping limits amplification of a small alternating-noise pattern. These are controlled operator tests, not evidence of robust natural-video restoration. Before production integration, add noise-aware regularization and natural-image test clips, measure PSNR/SSIM and temporal artifacts, and profile actual devices. Multi-frame restoration must separately handle motion compensation and occlusions.

## Resolution enhancement — planned

Initial candidates: Lanczos and bicubic resampling, conservative unsharp masking, edge-aware sharpening, and noise-aware processing. Upscaling changes pixel dimensions; it does not guarantee new real detail.

## Frame interpolation — planned

Candidate methods: dense optical flow, forward/backward warping, occlusion handling, and motion-vector consistency checks.

## Quality evaluation

Use PSNR and SSIM where a reference exists, plus temporal consistency, edge preservation, artifact rate, processing time, peak memory, and thermal behavior.
