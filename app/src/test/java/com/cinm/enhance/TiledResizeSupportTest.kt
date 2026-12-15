package com.cinm.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TiledResizeSupportTest {
    @Test
    fun fullDestinationRangeMatchesWholeSourceSupport() {
        for (method in LumaResampling.values()) {
            val range = TiledResizeSupport.requiredSourceRange(
                sourceLength = 37,
                destinationStart = 0,
                destinationEndExclusive = 19,
                sourcePerOutput = 37.0 / 19.0,
                method = method
            )
            assertEquals(0, range.first)
            assertEquals(36, range.lastInclusive)
            assertEquals(37, range.size)
        }
    }

    @Test
    fun adjacentDestinationTilesHaveContinuousSupportCoverage() {
        for (method in LumaResampling.values()) {
            val scale = 83.0 / 47.0
            val left = TiledResizeSupport.requiredSourceRange(83, 0, 16, scale, method)
            val right = TiledResizeSupport.requiredSourceRange(83, 16, 31, scale, method)
            val combined = TiledResizeSupport.requiredSourceRange(83, 0, 31, scale, method)
            assertEquals(combined.first, minOf(left.first, right.first))
            assertEquals(combined.lastInclusive, maxOf(left.lastInclusive, right.lastInclusive))
            assertTrue(left.lastInclusive >= right.first - 1)
        }
    }

    @Test
    fun supportUsesClippingOnlyAtRealImageBoundaries() {
        val left = TiledResizeSupport.requiredSourceRange(
            100, 0, 4, 1.0, LumaResampling.LANCZOS3
        )
        val middle = TiledResizeSupport.requiredSourceRange(
            100, 40, 44, 1.0, LumaResampling.LANCZOS3
        )
        val right = TiledResizeSupport.requiredSourceRange(
            100, 96, 100, 1.0, LumaResampling.LANCZOS3
        )
        assertEquals(0, left.first)
        assertTrue(middle.first > 0)
        assertEquals(99, right.lastInclusive)
    }

    @Test
    fun scratchElementCalculationUsesLongAndBudgetIsInclusive() {
        val elements = TiledResizeSupport.scratchElements(16_777_216, 6)
        assertEquals(100_663_296L, elements)
        assertTrue(!TiledResizeSupport.fitsScratchBudget(elements, 16_777_216L))
        assertTrue(TiledResizeSupport.fitsScratchBudget(1024L, 1024L))
    }

    @Test
    fun maximumSupportSpanCoversEveryDestinationSample() {
        val cases = listOf(intArrayOf(37, 19), intArrayOf(100, 7), intArrayOf(9, 41))
        for (method in LumaResampling.values()) {
            for (dimensions in cases) {
                val sourceLength = dimensions[0]
                val destinationLength = dimensions[1]
                val scale = sourceLength.toDouble() / destinationLength
                val expected = (0 until destinationLength).maxOf { destination ->
                    TiledResizeSupport.requiredSourceRange(
                        sourceLength, destination, destination + 1, scale, method
                    ).size
                }
                assertEquals(expected, TiledResizeSupport.maxRequiredSourceSpan(
                    sourceLength, destinationLength, scale, method
                ))
            }
        }
    }

    @Test
    fun boundedTileEndDoesNotOverflowIntAddition() {
        assertEquals(
            Int.MAX_VALUE,
            TiledResizeSupport.boundedEnd(Int.MAX_VALUE - 8, Int.MAX_VALUE, Int.MAX_VALUE)
        )
        assertEquals(23, TiledResizeSupport.boundedEnd(7, 16, 23))
        expectFailure { TiledResizeSupport.boundedEnd(23, 1, 23) }
        expectFailure { TiledResizeSupport.boundedEnd(0, 0, 23) }
    }

    @Test
    fun rejectsInvalidRangesAndDimensions() {
        expectFailure {
            TiledResizeSupport.requiredSourceRange(0, 0, 1, 1.0, LumaResampling.BICUBIC)
        }
        expectFailure {
            TiledResizeSupport.requiredSourceRange(10, 4, 4, 1.0, LumaResampling.BICUBIC)
        }
        assertEquals(Int.MAX_VALUE.toLong() * Int.MAX_VALUE.toLong(), TiledResizeSupport.scratchElements(Int.MAX_VALUE, Int.MAX_VALUE))
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }
}
