package com.cinm.enhance

/**
 * Deterministic CPU diagnostics for sampled luma planes.
 * Motion uses coarse block matching as a baseline, not dense optical flow.
 */
object NativeFrameAnalyzer {
    init {
        System.loadLibrary("cinm_native")
    }

    external fun analyzeLuma(
        luma: ByteArray,
        width: Int,
        height: Int
    ): DoubleArray

    external fun analyzeMotion(
        previousLuma: ByteArray,
        currentLuma: ByteArray,
        width: Int,
        height: Int
    ): DoubleArray
}
