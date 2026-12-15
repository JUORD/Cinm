package com.cinm.enhance

/**
 * Small, deterministic CPU diagnostics for a sampled luma plane.
 * Scores are diagnostics, not a definitive motion-blur classifier.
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
}
