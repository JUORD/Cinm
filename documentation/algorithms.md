# Algorithms and Validation

## Implemented frame diagnostics

For each decoded sample, the app downsamples the Y (luma) plane to at most 160x90 and sends only that small grayscale sample to native C++.

The native analyzer currently calculates:
- Mean luma: average brightness of the sampled image.
- Laplacian variance: a focus/sharpness-related high-frequency measure.
- Mean gradient magnitude: average local intensity change.

These are diagnostic signals, not a standalone motion-blur detector. Low Laplacian variance can also result from a naturally smooth scene, defocus, low resolution, noise reduction, or compression.

## Motion analysis — initial baseline implemented

A coarse block-matching estimator now compares adjacent sampled luma frames:
- 8x8 pixel blocks.
- Search radius of 4 sampled pixels in each direction.
- Sum of absolute differences (SAD) selects the best local displacement.
- Rejects low-texture blocks and ambiguous matches using a best-versus-second-best uniqueness test.
- Uses median displacement vectors to reduce the influence of outlier blocks.
- Reports median horizontal/vertical displacement, median magnitude, mean matching error, valid block count, and a valid-block confidence ratio.

The confidence ratio is the fraction of sampled blocks that passed the current texture and match-quality filters. It is not a calibrated probability that the motion estimate is correct.

This is a coarse motion diagnostic, not dense optical flow. Low-texture areas, repeated patterns, occlusions, camera motion, and large displacements can produce ambiguous vectors. The matching error must be considered alongside the estimated motion.

## Motion and blur analysis — planned

Candidate methods:
- Farneback dense optical flow for a denser CPU motion field after OpenCV integration.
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
