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

## Farneback dense optical flow — first integration

The Android app now includes the official OpenCV 4.14.0 Android AAR from Maven Central. For adjacent sampled luma frames, the CPU Farneback implementation calculates forward and backward dense flow at the existing maximum 160x90 analysis size.

Current reported measurements:
- Median horizontal and vertical flow.
- Median flow magnitude.
- Percentage of valid pixels above the current high-motion threshold.
- Forward/backward consistency percentage, using a warped reverse-flow check.
- Number of valid pixels.

Forward/backward consistency is a diagnostic, not a complete occlusion mask or calibrated confidence probability. Flow is not yet used to deblur, warp, or synthesize output frames. The existing block matcher remains available as an independent baseline. If OpenCV cannot initialize or flow calculation fails, the dense-flow result is omitted rather than stopping basic decoding.

## Motion and blur analysis — planned

Candidate methods:
- Farneback dense optical flow for a denser CPU motion field after OpenCV integration.
- Pyramidal Lucas-Kanade for sparse point tracking.
- Sobel gradients and Canny edges for edge structure.
- Block matching as a secondary motion estimate.
- Directional blur-kernel estimation only when confidence is sufficient.

A long edge or color streak is not proof of motion blur. The classifier must consider local motion, edge orientation, texture, compression artifacts, and camera motion.

## Initial motion-blur signal fusion — implemented, not calibrated

A conservative Kotlin analyzer now combines three groups of signals on the downsampled luma frame:
- Farneback motion evidence (median magnitude, high-motion pixel fraction, and forward/backward consistency).
- Spatial gradient structure-tensor coherence and edge density.
- Existing Laplacian variance and mean gradient as softness indicators.

It reports one of: motion-blur candidate, soft/defocused image without sufficient motion evidence, or insufficient evidence. The current 40/35/25 score is a heuristic signal-agreement score, NOT a probability or calibrated confidence. Thresholds are provisional and resolution/content dependent. Camera motion, moving subjects, directional scene structure, low texture, compression and defocus can cause false positives or negatives. This analyzer does not modify pixels and is not yet a deblurring stage. Calibration requires labeled clips and controlled synthetic blur tests.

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
