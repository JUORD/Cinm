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

## Motion and blur analysis — initial implementation

The current pipeline reports two separate heuristic analyses for each sampled frame:

1. **Motion evidence fusion:** combines adjacent-frame Farneback flow with spatial edge coherence/density and softness measures. Its score is a heuristic agreement score, not a probability.
2. **Directional edge-spread estimation:** analyzes the current downsampled luma frame independently. It samples edge profiles in four gradient-normal orientations (0, 45, 90, and 135 degrees), measures approximate 10%-to-90% edge transition widths, and compares perpendicular orientation populations. It reports a directional-motion candidate only when both populations have enough samples and their median spread difference and anisotropy pass provisional thresholds.

The directional estimator is now connected to the MediaCodec sample decoder and its result is displayed in the analysis screen. Reported values include the estimated direction, excess edge-spread width, anisotropy ratio, and sample counts. The excess spread is **not** a recovered physical shutter duration or a confirmed blur-kernel length.

Synthetic JVM tests currently cover horizontal and vertical box blur, approximately isotropic Gaussian-like softening, sharp-edge evidence, and invalid dimensions. These tests validate controlled patterns only; they do not establish accuracy on natural video, diagonal blur, camera shake, rolling-shutter distortion, or mixed object/camera motion.

Both analyses are advisory diagnostics. Edge geometry, directional textures, scene content, resampling, compression, noise reduction, defocus, and camera motion can bias them. A directional candidate does not prove that a long exposure caused the blur. Thresholds remain provisional and require a labeled real-video validation set before they can drive automatic restoration.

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
