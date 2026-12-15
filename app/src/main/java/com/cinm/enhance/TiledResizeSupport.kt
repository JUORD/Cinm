package com.cinm.enhance

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Exact support calculations shared by the experimental tiled resize path.
 * Coordinates and clipping intentionally mirror LumaEnhancer's reference sampler.
 */
internal object TiledResizeSupport {
    data class Range(val first: Int, val lastInclusive: Int) {
        init { require(first >= 0 && lastInclusive >= first) }
        val size: Int get() = lastInclusive - first + 1
    }

    fun requiredSourceRange(
        sourceLength: Int,
        destinationStart: Int,
        destinationEndExclusive: Int,
        sourcePerOutput: Double,
        method: LumaResampling
    ): Range {
        require(sourceLength > 0)
        require(destinationStart >= 0 && destinationEndExclusive > destinationStart)
        require(sourcePerOutput.isFinite() && sourcePerOutput > 0.0)
        val footprint = max(1.0, sourcePerOutput)
        val baseRadius = if (method == LumaResampling.BICUBIC) 2.0 else 3.0
        val radius = baseRadius * footprint
        var firstRequired = sourceLength - 1
        var lastRequired = 0
        for (destination in destinationStart until destinationEndExclusive) {
            val coordinate = (destination + 0.5) * sourcePerOutput - 0.5
            val first = max(0, floor(coordinate - radius + 1.0).toInt())
            val last = min(sourceLength - 1, ceil(coordinate + radius).toInt())
            firstRequired = min(firstRequired, first)
            lastRequired = max(lastRequired, last)
        }
        return Range(firstRequired, lastRequired)
    }

    /** Maximum exact filter-support span for any single destination sample. */
    fun maxRequiredSourceSpan(
        sourceLength: Int,
        destinationLength: Int,
        sourcePerOutput: Double,
        method: LumaResampling
    ): Int {
        require(sourceLength > 0 && destinationLength > 0)
        require(sourcePerOutput.isFinite() && sourcePerOutput > 0.0)
        var maximum = 0
        for (destination in 0 until destinationLength) {
            val range = requiredSourceRange(
                sourceLength, destination, destination + 1, sourcePerOutput, method
            )
            maximum = max(maximum, range.size)
        }
        return maximum
    }

    /** Computes a bounded tile end without overflowing Int addition. */
    fun boundedEnd(start: Int, span: Int, limit: Int): Int {
        require(start >= 0 && span > 0 && limit > 0 && start < limit)
        return min(limit.toLong(), start.toLong() + span.toLong()).toInt()
    }

    /** Checked element count for a tile-local Float32 intermediate. */
    fun scratchElements(firstPassOutputLength: Int, requiredSourceSpan: Int): Long {
        require(firstPassOutputLength > 0 && requiredSourceSpan > 0)
        return firstPassOutputLength.toLong() * requiredSourceSpan.toLong()
    }

    fun fitsScratchBudget(elements: Long, maxElements: Long): Boolean {
        require(elements >= 0L && maxElements > 0L)
        return elements <= maxElements
    }
}
