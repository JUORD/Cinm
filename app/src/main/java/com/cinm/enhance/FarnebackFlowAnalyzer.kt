package com.cinm.enhance

import org.opencv.android.OpenCVLoader
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.video.Video
import kotlin.math.hypot
import kotlin.math.roundToInt

data class DenseFlowDiagnostics(
    val medianDx: Double,
    val medianDy: Double,
    val medianMagnitude: Double,
    val meanMagnitude: Double,
    val highMotionPercent: Double,
    val consistencyPercent: Double,
    val validPixels: Int
)

/**
 * CPU Farneback dense optical flow over small, downsampled luma frames.
 * The independent native block matcher remains available as a baseline.
 */
object FarnebackFlowAnalyzer {
    @Volatile private var initAttempted = false
    @Volatile private var initialized = false

    private fun ensureOpenCv(): Boolean {
        if (!initAttempted) {
            synchronized(this) {
                if (!initAttempted) {
                    initialized = try {
                        OpenCVLoader.initLocal()
                    } catch (_: Throwable) {
                        false
                    }
                    initAttempted = true
                }
            }
        }
        return initialized
    }

    fun analyze(
        previous: ByteArray,
        current: ByteArray,
        width: Int,
        height: Int
    ): DenseFlowDiagnostics? {
        if (width < 24 || height < 24 ||
            previous.size != width * height ||
            current.size != width * height ||
            !ensureOpenCv()
        ) return null

        val previousMat = Mat(height, width, CvType.CV_8UC1)
        val currentMat = Mat(height, width, CvType.CV_8UC1)
        val forward = Mat()
        val backward = Mat()

        try {
            previousMat.put(0, 0, previous)
            currentMat.put(0, 0, current)

            val pyramidScale = 0.5
            val levels = 3
            val windowSize = 15
            val iterations = 3
            val polynomialNeighborhood = 5
            val polynomialSigma = 1.2
            val flags = 0

            Video.calcOpticalFlowFarneback(
                previousMat, currentMat, forward,
                pyramidScale, levels, windowSize, iterations,
                polynomialNeighborhood, polynomialSigma, flags
            )
            Video.calcOpticalFlowFarneback(
                currentMat, previousMat, backward,
                pyramidScale, levels, windowSize, iterations,
                polynomialNeighborhood, polynomialSigma, flags
            )

            val forwardData = FloatArray(width * height * 2)
            val backwardData = FloatArray(width * height * 2)
            if (forward.get(0, 0, forwardData) <= 0 ||
                backward.get(0, 0, backwardData) <= 0
            ) return null

            val dxValues = ArrayList<Double>()
            val dyValues = ArrayList<Double>()
            val magnitudes = ArrayList<Double>()
            var magnitudeSum = 0.0
            var highMotionCount = 0
            var consistentCount = 0

            for (y in 1 until height - 1) {
                for (x in 1 until width - 1) {
                    val index = (y * width + x) * 2
                    val dx = forwardData[index].toDouble()
                    val dy = forwardData[index + 1].toDouble()
                    val magnitude = hypot(dx, dy)
                    if (!dx.isFinite() || !dy.isFinite() ||
                        !magnitude.isFinite() || magnitude > 80.0
                    ) continue

                    dxValues.add(dx)
                    dyValues.add(dy)
                    magnitudes.add(magnitude)
                    magnitudeSum += magnitude
                    if (magnitude >= 1.5) highMotionCount++

                    val targetX = (x + dx).roundToInt()
                    val targetY = (y + dy).roundToInt()
                    if (targetX in 0 until width && targetY in 0 until height) {
                        val reverseIndex = (targetY * width + targetX) * 2
                        val reverseDx = backwardData[reverseIndex].toDouble()
                        val reverseDy = backwardData[reverseIndex + 1].toDouble()
                        val error = hypot(dx + reverseDx, dy + reverseDy)
                        if (error.isFinite() && error <= 1.5) consistentCount++
                    }
                }
            }

            val valid = magnitudes.size
            if (valid == 0) return null

            fun median(values: List<Double>): Double {
                val sorted = values.sorted()
                val middle = sorted.size / 2
                return if (sorted.size % 2 == 0) {
                    (sorted[middle - 1] + sorted[middle]) / 2.0
                } else {
                    sorted[middle]
                }
            }

            val consistencyDenominator = valid
            return DenseFlowDiagnostics(
                medianDx = median(dxValues),
                medianDy = median(dyValues),
                medianMagnitude = median(magnitudes),
                meanMagnitude = magnitudeSum / valid.toDouble(),
                highMotionPercent = highMotionCount * 100.0 / valid.toDouble(),
                consistencyPercent = consistentCount * 100.0 /
                    consistencyDenominator.toDouble(),
                validPixels = valid
            )
        } catch (_: Throwable) {
            return null
        } finally {
            previousMat.release()
            currentMat.release()
            forward.release()
            backward.release()
        }
    }
}
