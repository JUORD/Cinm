# Algorithms and Validation

## Implemented frame diagnostics

For each decoded sample, the app downsamples the Y (luma) plane to at most 160x90 and sends only that small grayscale sample to native C++.

The native analyzer currently calculates:
- Mean luma: average brightness of the sampled image.
- Laplacian variance: a focus/sharpness-related high-frequency measure.
- Mean gradient magnitude: average local intensity change.

These are diagnostic signals, not a standalone motion-blur detector. Low Laplacian variance can also result from a naturally smooth scene, defocus, low resolution, noise reduction, or compression.

## Motion and blur analysis — planned

Candidate methods:
- Farneback dense optical flow for an initial CPU baseline.
- Pyramidal Lucas-Kanade for sparse point tracking.
- Sobel gradients and Canny edges for edge structure.
- Block matching as a secondary motion estimate.
- Directional blur-kernel estimation only when confidence is sufficient.

A long edge or color streak is not proof of motion blur. The classifier must consider local motion, edge orientation, texture, compression artifacts, and camera motion.

## Deblurring — planned

Candidate methods:
- Wiener deconvolution.
- Richardson-Lucy deconvolution with regularization and iteration limits.
- Multi-frame fusion after motion compensation and occlusion checks.

Fusion must reject inconsistent or occluded samples to limit ghosting. Temporal neighbors cannot guarantee recovery of detail lost during exposure.

## Resolution — planned

Initial methods: Lanczos and bicubic resampling, conservative unsharp masking, edge-aware sharpening, and noise-aware processing.

Upscaling increases pixel dimensions; it does not guarantee new real detail.

## Frame interpolation — planned

Candidate methods: dense optical flow, forward/backward warping, occlusion handling, and motion-vector consistency checks.

## Quality evaluation

Use PSNR and SSIM where a reference exists, plus temporal consistency, edge preservation, artifact rate, processing time, peak memory, and thermal behavior.
