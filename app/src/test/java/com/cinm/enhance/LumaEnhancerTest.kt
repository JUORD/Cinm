package com.cinm.enhance

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class LumaEnhancerTest {
    @Test
    fun sameSizeResizeReturnsIndependentCopy() {
        val input = byteArrayOf(0.toByte(), 64.toByte(), 128.toByte(), 255.toByte())
        val output = LumaEnhancer.resize(input, 2, 2, 2, 2)
        assertArrayEquals(input, output)
        assertTrue(input !== output)
    }

    @Test
    fun bothResamplersPreserveConstantFieldsInHorizontalFirstPath() {
        val input = ByteArray(8 * 6) { 117.toByte() }
        for (method in LumaResampling.values()) {
            val output = LumaEnhancer.resize(input, 8, 6, 13, 11, method)
            assertTrue(output.all { (it.toInt() and 0xff) == 117 })
        }
    }

    @Test
    fun bothResamplersPreserveConstantFieldsInVerticalFirstPath() {
        val input = ByteArray(6 * 8) { 93.toByte() }
        for (method in LumaResampling.values()) {
            val output = LumaEnhancer.resize(input, 6, 8, 11, 13, method)
            assertTrue(output.all { (it.toInt() and 0xff) == 93 })
        }
    }

    @Test
    fun resizeProducesRequestedDimensionsAndValidRange() {
        val input = ByteArray(5 * 4) { index -> (index * 13).toByte() }
        for (method in LumaResampling.values()) {
            val output = LumaEnhancer.resize(input, 5, 4, 9, 7, method)
            assertEquals(63, output.size)
            assertTrue(output.all { (it.toInt() and 0xff) in 0..255 })
        }
    }

    @Test
    fun sharpeningDoesNotChangeFlatImage() {
        val input = ByteArray(16 * 16) { 90.toByte() }
        assertArrayEquals(input, LumaEnhancer.sharpen(input, 16, 16))
    }

    @Test
    fun sharpeningEnhancesAnEdgeWithoutChangingItsFlatRegions() {
        val input = ByteArray(9 * 9) { index ->
            if (index % 9 < 4) 40.toByte() else 180.toByte()
        }
        val output = LumaEnhancer.sharpen(
            input, 9, 9, amount = 1.0, noiseSigma = 0.0, edgeThreshold = 0.0
        )
        assertEquals(40, output[4 * 9 + 2].toInt() and 0xff)
        assertEquals(180, output[4 * 9 + 6].toInt() and 0xff)
        assertTrue(output.any { (it.toInt() and 0xff) !in 40..180 })
    }

    @Test
    fun zeroSharpenAmountIsIdentity() {
        val input = ByteArray(7 * 7) { (it * 7).toByte() }
        assertArrayEquals(input, LumaEnhancer.sharpen(input, 7, 7, amount = 0.0))
    }

    @Test
    fun rejectsOutputBeyondPixelLimitBeforeAllocation() {
        expectFailure { LumaEnhancer.resize(byteArrayOf(42), 1, 1, 4097, 4097) }
    }

    @Test
    fun rejectsInvalidBuffersAndParameters() {
        expectFailure { LumaEnhancer.resize(ByteArray(4), 2, 2, 0, 2) }
        expectFailure { LumaEnhancer.resize(ByteArray(4), 2, 3, 4, 4) }
        expectFailure { LumaEnhancer.sharpen(ByteArray(4), 2, 2, amount = 2.0) }
        expectFailure { LumaEnhancer.sharpen(ByteArray(4), 2, 2, noiseSigma = -1.0) }
    }


    @Test
    fun downscalingCheckerboardSuppressesHighFrequencyPattern() {
        val input = ByteArray(64 * 64) { index ->
            val x = index % 64
            val y = index / 64
            if ((x + y) % 2 == 0) 0.toByte() else 255.toByte()
        }
        for (method in LumaResampling.values()) {
            val output = LumaEnhancer.resize(input, 64, 64, 8, 8, method)
            val mean = output.map { it.toInt() and 0xff }.average()
            assertTrue("$method mean=$mean", kotlin.math.abs(mean - 127.5) <= 1.0)
            assertTrue(output.all { (it.toInt() and 0xff) in 120..135 })
        }
    }

    @Test
    fun resizePreservesBlackAndWhiteConstantFieldsAtImageBoundaries() {
        for (value in listOf(0, 255)) {
            val input = ByteArray(17 * 13) { value.toByte() }
            for (method in LumaResampling.values()) {
                val enlarged = LumaEnhancer.resize(input, 17, 13, 29, 21, method)
                val reduced = LumaEnhancer.resize(input, 17, 13, 5, 3, method)
                assertTrue(enlarged.all { (it.toInt() and 0xff) == value })
                assertTrue(reduced.all { (it.toInt() and 0xff) == value })
            }
        }
    }

    @Test
    fun centeredImpulseRemainsApproximatelySymmetricAfterResize() {
        val input = ByteArray(9 * 9)
        input[4 * 9 + 4] = 255.toByte()
        for (method in LumaResampling.values()) {
            val output = LumaEnhancer.resize(input, 9, 9, 17, 17, method)
            for (y in 0 until 17) {
                for (x in 0 until 17) {
                    val value = output[y * 17 + x].toInt() and 0xff
                    val horizontal = output[y * 17 + (16 - x)].toInt() and 0xff
                    val vertical = output[(16 - y) * 17 + x].toInt() and 0xff
                    assertTrue("$method horizontal symmetry at ($x,$y)", kotlin.math.abs(value - horizontal) <= 1)
                    assertTrue("$method vertical symmetry at ($x,$y)", kotlin.math.abs(value - vertical) <= 1)
                }
            }
        }
    }


    @Test
    fun horizontalFirstTiledMatchesReferenceForTileHeightsAndFilters() {
        val cases = listOf(
            intArrayOf(37, 29, 43, 31),
            intArrayOf(53, 41, 27, 23),
            intArrayOf(31, 47, 35, 19),
            intArrayOf(64, 48, 64, 32)
        )
        val random = java.util.Random(7341L)
        for (dimensions in cases) {
            val sw = dimensions[0]
            val sh = dimensions[1]
            val tw = dimensions[2]
            val th = dimensions[3]
            // Exercise only geometries where the reference selects horizontal-first.
            if (tw.toLong() * sh.toLong() > sw.toLong() * th.toLong()) continue
            val input = ByteArray(sw * sh)
            random.nextBytes(input)
            for (method in LumaResampling.values()) {
                val expected = LumaEnhancer.resize(input, sw, sh, tw, th, method)
                for (tileHeight in listOf(8, 16, 31, 64)) {
                    val actual = LumaEnhancer.resizeHorizontalFirstTiled(
                        input, sw, sh, tw, th, method, tileHeight, 1_048_576L
                    )
                    assertEquals("size $sw x $sh -> $tw x $th, $method, tile $tileHeight",
                        expected.size, actual.size)
                    for (i in expected.indices) {
                        assertTrue(
                            "pixel $i differs for $method tile=$tileHeight",
                            kotlin.math.abs((expected[i].toInt() and 0xff) -
                                (actual[i].toInt() and 0xff)) <= 1
                        )
                    }
                }
            }
        }
    }

    @Test
    fun horizontalFirstTiledRespectsScratchBudgetAndFailsIfOneRowCannotFit() {
        val input = ByteArray(20 * 40) { (it * 17).toByte() }
        val expected = LumaEnhancer.resize(input, 20, 40, 10, 20, LumaResampling.LANCZOS3)
        val actual = LumaEnhancer.resizeHorizontalFirstTiled(
            input, 20, 40, 10, 20, LumaResampling.LANCZOS3,
            tileHeight = 16, maxScratchElements = 160L
        )
        assertArrayEquals(expected, actual)
        expectFailure {
            LumaEnhancer.resizeHorizontalFirstTiled(
                input, 20, 40, 10, 20, LumaResampling.LANCZOS3,
                tileHeight = 16, maxScratchElements = 1L
            )
        }
    }

    @Test
    fun verticalFirstTiledMatchesReferenceForTileSizesAndFilters() {
        val cases = listOf(
            intArrayOf(29, 37, 23, 43),
            intArrayOf(41, 53, 23, 27),
            intArrayOf(47, 31, 19, 35),
            intArrayOf(48, 64, 32, 64)
        )
        val random = java.util.Random(91827L)
        for (dimensions in cases) {
            val sw = dimensions[0]
            val sh = dimensions[1]
            val tw = dimensions[2]
            val th = dimensions[3]
            if (sw.toLong() * th.toLong() >= tw.toLong() * sh.toLong()) continue
            val input = ByteArray(sw * sh)
            random.nextBytes(input)
            for (method in LumaResampling.values()) {
                val expected = LumaEnhancer.resize(input, sw, sh, tw, th, method)
                for (tileWidth in listOf(7, 16, 31, 64)) {
                    for (tileHeight in listOf(5, 13, 32, 64)) {
                        val actual = LumaEnhancer.resizeVerticalFirstTiled(
                            input, sw, sh, tw, th, method, tileWidth, tileHeight, 1_048_576L
                        )
                        assertEquals(expected.size, actual.size)
                        for (i in expected.indices) {
                            assertTrue(
                                "pixel $i differs for $sw x $sh -> $tw x $th, $method, tile $tileWidth x $tileHeight",
                                kotlin.math.abs((expected[i].toInt() and 0xff) -
                                    (actual[i].toInt() and 0xff)) <= 1
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun verticalFirstTiledAdaptsToScratchBudgetAndRejectsImpossibleBudget() {
        val input = ByteArray(48 * 64) { (it * 29).toByte() }
        // This geometry selects vertical-first in the reference implementation:
        // sourceWidth * targetHeight < targetWidth * sourceHeight.
        val expected = LumaEnhancer.resize(input, 48, 64, 64, 32, LumaResampling.LANCZOS3)
        val actual = LumaEnhancer.resizeVerticalFirstTiled(
            input, 48, 64, 64, 32, LumaResampling.LANCZOS3,
            tileWidth = 32, tileHeight = 32, maxScratchElements = 160L
        )
        assertArrayEquals(expected, actual)
        expectFailure {
            LumaEnhancer.resizeVerticalFirstTiled(
                input, 48, 64, 64, 32, LumaResampling.LANCZOS3,
                tileWidth = 32, tileHeight = 32, maxScratchElements = 1L
            )
        }
    }


    @Test
    fun tiledResizeMatchesReferenceAcrossDeterministicRandomGeometries() {
        val random = java.util.Random(602151L)
        repeat(40) { caseIndex ->
            val sw = 9 + random.nextInt(32)
            val sh = 9 + random.nextInt(32)
            val verticalFirst = caseIndex % 2 == 0
            val tw = if (verticalFirst) sw + 1 + random.nextInt(24)
                else maxOf(1, sw / 2)
            val th = if (verticalFirst) maxOf(1, sh / 2)
                else sh + 1 + random.nextInt(24)
            val input = ByteArray(sw * sh)
            random.nextBytes(input)

            for (method in LumaResampling.values()) {
                val expected = LumaEnhancer.resize(input, sw, sh, tw, th, method)
                val actual = if (verticalFirst) {
                    LumaEnhancer.resizeVerticalFirstTiled(
                        input, sw, sh, tw, th, method,
                        tileWidth = 3 + random.nextInt(13),
                        tileHeight = 3 + random.nextInt(13),
                        maxScratchElements = 1_048_576L
                    )
                } else {
                    LumaEnhancer.resizeHorizontalFirstTiled(
                        input, sw, sh, tw, th, method,
                        tileHeight = 3 + random.nextInt(17),
                        maxScratchElements = 1_048_576L
                    )
                }
                assertEquals("case=$caseIndex dimensions=$sw x $sh -> $tw x $th",
                    expected.size, actual.size)
                for (pixel in expected.indices) {
                    assertTrue(
                        "case=$caseIndex method=$method pixel=$pixel",
                        kotlin.math.abs((expected[pixel].toInt() and 0xff) -
                            (actual[pixel].toInt() and 0xff)) <= 1
                    )
                }
            }
        }
    }

    @Test
    fun tiledResizePreservesAsymmetricFeaturesAcrossTileBoundaries() {
        val sw = 73
        val sh = 59
        val input = ByteArray(sw * sh) { index ->
            val x = index % sw
            val y = index / sw
            when {
                x == 16 && y in 5..53 -> 255.toByte()
                y == 24 && x in 4..68 -> 180.toByte()
                x in 30..34 && y in 27..31 -> 0.toByte()
                (x * 7 + y * 11) % 19 < 3 -> 230.toByte()
                else -> 37.toByte()
            }
        }
        val geometries = listOf(
            intArrayOf(73, 59, 91, 43), // horizontal-first
            intArrayOf(73, 59, 43, 91)  // vertical-first
        )
        for (dimensions in geometries) {
            val tw = dimensions[2]
            val th = dimensions[3]
            for (method in LumaResampling.values()) {
                val expected = LumaEnhancer.resize(input, sw, sh, tw, th, method)
                val actual = if (tw.toLong() * sh <= sw.toLong() * th) {
                    LumaEnhancer.resizeHorizontalFirstTiled(
                        input, sw, sh, tw, th, method, tileHeight = 11,
                        maxScratchElements = 1_048_576L
                    )
                } else {
                    LumaEnhancer.resizeVerticalFirstTiled(
                        input, sw, sh, tw, th, method, tileWidth = 13,
                        tileHeight = 9, maxScratchElements = 1_048_576L
                    )
                }
                for (pixel in expected.indices) {
                    assertTrue(
                        "geometry=$tw x $th method=$method pixel=$pixel",
                        kotlin.math.abs((expected[pixel].toInt() and 0xff) -
                            (actual[pixel].toInt() and 0xff)) <= 1
                    )
                }
            }
        }
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }
}
