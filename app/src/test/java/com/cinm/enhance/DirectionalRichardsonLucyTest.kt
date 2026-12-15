package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class DirectionalRichardsonLucyTest {
    private val width = 64
    private val height = 64

    private fun sharpEdge(): ByteArray = ByteArray(width * height) { index ->
        if (index % width >= width / 2) 220.toByte() else 30.toByte()
    }

    private fun meanAbsoluteError(a: ByteArray, b: ByteArray): Double {
        var sum = 0.0
        var count = 0
        for (y in 8 until height - 8) {
            for (x in 8 until width - 8) {
                val index = y * width + x
                sum += abs((a[index].toInt() and 0xff) - (b[index].toInt() and 0xff))
                count++
            }
        }
        return sum / count
    }

    private fun syntheticDirectionalEdge(angleDegrees: Double): ByteArray {
        val angle = Math.toRadians(angleDegrees)
        val dx = cos(angle)
        val dy = sin(angle)
        val midpoint = (width * dx + height * dy) / 2.0
        return ByteArray(width * height) { index ->
            val x = index % width
            val y = index / width
            if (x * dx + y * dy >= midpoint) 220.toByte() else 30.toByte()
        }
    }

    private fun blurWithKnownPsf(input: ByteArray, angleDegrees: Double): ByteArray {
        val angle = Math.toRadians(angleDegrees)
        val offsets = DoubleArray(9) { it - 4.0 }
        val weights = DoubleArray(9) { 1.0 / 9.0 }
        val source = DoubleArray(input.size) {
            (input[it].toInt() and 0xff).toDouble()
        }
        val blurred = DirectionalRichardsonLucy.applyForward(
            source, width, height, cos(angle), sin(angle), offsets, weights
        )
        return ByteArray(blurred.size) { blurred[it].toInt().coerceIn(0, 255).toByte() }
    }

    @Test
    fun horizontalRichardsonLucyImprovesSyntheticEdgeError() {
        val reference = sharpEdge()
        val blurred = blurWithKnownPsf(reference, 0.0)
        val restored = DirectionalRichardsonLucy.restore(
            blurred, width, height, 0.0, 9.0, iterations = 8
        )
        assertTrue(
            "Horizontal restoration should reduce synthetic edge MAE",
            meanAbsoluteError(restored, reference) < meanAbsoluteError(blurred, reference)
        )
    }

    @Test
    fun verticalAndDiagonalRestorationImproveSyntheticEdgeError() {
        for (angle in listOf(90.0, 37.0)) {
            val reference = syntheticDirectionalEdge(angle)
            val blurred = blurWithKnownPsf(reference, angle)
            val restored = DirectionalRichardsonLucy.restore(
                blurred, width, height, angle, 9.0, iterations = 8
            )
            assertTrue(
                "Restoration at $angle degrees should reduce synthetic edge MAE",
                meanAbsoluteError(restored, reference) < meanAbsoluteError(blurred, reference)
            )
        }
    }

    @Test
    fun forwardAndAdjointSatisfyInnerProductIdentityForDiagonalPsf() {
        val testWidth = 17
        val testHeight = 13
        val size = testWidth * testHeight
        val x = DoubleArray(size) { index -> ((index * 17) % 29) / 29.0 }
        val y = DoubleArray(size) { index -> ((index * 11 + 3) % 31) / 31.0 }
        val offsets = doubleArrayOf(-3.0, -2.0, -1.0, 0.0, 1.0, 2.0, 3.0)
        val weights = DoubleArray(offsets.size) { 1.0 / offsets.size }
        val angle = Math.toRadians(37.0)
        val forward = DirectionalRichardsonLucy.applyForward(
            x, testWidth, testHeight, cos(angle), sin(angle), offsets, weights
        )
        val adjoint = DirectionalRichardsonLucy.applyAdjoint(
            y, testWidth, testHeight, cos(angle), sin(angle), offsets, weights
        )
        val left = forward.indices.sumOf { forward[it] * y[it] }
        val right = x.indices.sumOf { x[it] * adjoint[it] }
        assertEquals("A and A^T must satisfy <Ax,y> = <x,A^Ty>", left, right, 1e-9)
    }

    private fun varianceInInterior(image: ByteArray): Double {
        val values = ArrayList<Double>()
        for (y in 8 until height - 8) {
            for (x in 8 until width - 8) {
                values += (image[y * width + x].toInt() and 0xff).toDouble()
            }
        }
        val mean = values.average()
        return values.sumOf { (it - mean) * (it - mean) } / values.size
    }

    @Test
    fun noiseDampingLimitsAmplificationOfSmallAlternatingResiduals() {
        val noisyFlat = ByteArray(width * height) { index ->
            if ((index % width + index / width) % 2 == 0) 131.toByte() else 125.toByte()
        }
        val undamped = DirectionalRichardsonLucy.restore(
            noisyFlat, width, height, 0.0, 9.0, iterations = 8, noiseSigma = 0.0
        )
        val damped = DirectionalRichardsonLucy.restore(
            noisyFlat, width, height, 0.0, 9.0, iterations = 8, noiseSigma = 4.0
        )
        assertTrue(
            "Noise damping should not amplify small residual noise",
            varianceInInterior(damped) <= varianceInInterior(undamped) + 0.01
        )
    }

    @Test
    fun invalidNoiseSigmaIsRejected() {
        try {
            DirectionalRichardsonLucy.restore(
                sharpEdge(), width, height, 0.0, 5.0, noiseSigma = 40.0
            )
        } catch (_: IllegalArgumentException) {
            return
        }
        throw AssertionError("Expected out-of-range noise sigma to be rejected")
    }

    @Test
    fun invalidBufferDimensionsAreRejected() {
        try {
            DirectionalRichardsonLucy.restore(ByteArray(20), 8, 8, 0.0, 5.0)
        } catch (_: IllegalArgumentException) {
            return
        }
        throw AssertionError("Expected invalid buffer dimensions to be rejected")
    }

    @Test
    fun outputRemainsInUnsignedByteRange() {
        val restored = DirectionalRichardsonLucy.restore(
            blurWithKnownPsf(sharpEdge(), 0.0), width, height, 0.0, 7.0
        )
        assertEquals(width * height, restored.size)
        assertTrue(restored.all { (it.toInt() and 0xff) in 0..255 })
    }
}
