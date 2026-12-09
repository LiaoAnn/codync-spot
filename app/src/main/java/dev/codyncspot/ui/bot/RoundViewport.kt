package dev.codyncspot.ui.bot

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The physical circle in page coordinates. Content keeps its nominal centre (the radius in a square page);
 * the shifted circle limits its size, never re-centres it against the shell's burn-in translation.
 */
internal data class RoundViewport(
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
    val contentBottom: Float,
) {
    /** Keep the nominal last row; the shell's measured indicator boundary can only move it inward. */
    val lowestRowBottom: Float get() = min(contentBottom, radius + radius * LOWEST_ROW)

    fun halfChord(y: Float): Float {
        val dy = y - centerY
        val square = radius * radius - dy * dy
        return if (square <= 0f) 0f else sqrt(square)
    }

    /** Rows stay centred on the nominal x, so reserve the distance from it to the physical circle's centre. */
    fun widthBetween(top: Float, bottom: Float): Int =
        floor(2 * (min(halfChord(top), halfChord(bottom)) - abs(centerX - radius) - EDGE_PX))
            .toInt().coerceAtLeast(0)

    /**
     * First find the original, unshifted character box. Shrink about that box's nominal centre only as much
     * as the moved physical circle requires. Recomputing its top from the moved circle would cancel burn-in.
     */
    fun character(limit: Float): CharacterBox {
        val idealSize = largest((2 * radius).toInt()) { nominalFits(it, limit) }
        if (idealSize == 0) return CharacterBox(0, limit.toInt())
        val idealTop = nominalTop(idealSize)
        val anchorY = idealTop + idealSize / 2f
        val size = largest(idealSize) { fitsAt(it, anchorY, limit) }
        return CharacterBox(size, ceil(anchorY - size / 2f).toInt())
    }

    private inline fun largest(max: Int, fits: (Int) -> Boolean): Int {
        var low = 0
        var high = max
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (fits(mid)) low = mid else high = mid - 1
        }
        return low
    }

    private fun nominalTop(size: Int): Int {
        val half = size / 2f
        return ceil(radius - sqrt((radius - EDGE_PX) * (radius - EDGE_PX) - half * half)).toInt()
    }

    private fun nominalFits(size: Int, limit: Float): Boolean {
        val half = size / 2f
        if (half >= radius - EDGE_PX) return false
        val bottom = nominalTop(size) + size
        val below = (bottom - radius).coerceAtLeast(0f)
        return bottom <= limit && half * half + below * below <= (radius - EDGE_PX) * (radius - EDGE_PX)
    }

    private fun fitsAt(size: Int, anchorY: Float, limit: Float): Boolean {
        val half = size / 2f
        val top = ceil(anchorY - half)
        val bottom = top + size
        val dx = half + abs(radius - centerX)
        val dy = maxOf(abs(top - centerY), abs(bottom - centerY))
        return bottom <= limit && dx * dx + dy * dy <= (radius - EDGE_PX) * (radius - EDGE_PX)
    }

    companion object {
        /** One pixel for antialiasing and rounding, not a global inset. */
        const val EDGE_PX = 1f
        const val LOWEST_ROW = 0.875f
        val DEFAULT = RoundViewport(240f, 240f, 240f, 450f)
    }
}

internal data class CharacterBox(
    val size: Int,
    val top: Int,
)
