package dev.codyncspot.ui.bot

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The visible circle in the page's own coordinates, and the line above which the page's content must end (the
 * page indicator of #22 lies below it). Defaults to the unshifted Spot circle (centre 240,240, radius 240) with the
 * bottom 30 px kept for the indicator; #22 passes the measured values (burn-in shift, real indicator edge).
 */
internal data class RoundViewport(
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
    val contentBottom: Float,
) {
    /**
     * Where the lowest text row ends: [contentBottom], but never so low that the row gets narrower than it is at the
     * default 30 px reserve (a page with no indicator, or an indicator measured at the frame's edge).
     */
    val lowestRowBottom: Float get() = min(contentBottom, centerY + radius * LOWEST_ROW)

    /** Half the circle's width at height [y]; 0 outside the circle. */
    fun halfChord(y: Float): Float {
        val dy = y - centerY
        val square = radius * radius - dy * dy
        return if (square <= 0f) 0f else sqrt(square)
    }

    /** The widest centred box from [top] to [bottom] whose four corners stay inside the circle, in whole px. */
    fun widthBetween(
        top: Float,
        bottom: Float,
    ): Int = floor(2 * (min(halfChord(top), halfChord(bottom)) - EDGE_PX)).toInt().coerceAtLeast(0)

    /**
     * The biggest square character centred on [centerX], its top touching the circle and its bottom at or above
     * [limit], with all four corners inside the circle. Size 0 when nothing fits.
     */
    fun character(limit: Float): CharacterBox {
        var low = 0
        var high = (2 * radius).toInt()
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (fits(mid, limit)) low = mid else high = mid - 1
        }
        return CharacterBox(low, if (low == 0) limit.toInt() else topFor(low))
    }

    private fun topFor(size: Int): Int {
        val half = size / 2f
        return ceil(centerY - sqrt((radius - EDGE_PX) * (radius - EDGE_PX) - half * half)).toInt()
    }

    private fun fits(
        size: Int,
        limit: Float,
    ): Boolean {
        val half = size / 2f
        if (half >= radius - EDGE_PX) return false
        val bottom = topFor(size) + size
        val below = (bottom - centerY).coerceAtLeast(0f)
        return bottom <= limit && half * half + below * below <= (radius - EDGE_PX) * (radius - EDGE_PX)
    }

    companion object {
        /** Kept between the circle and anything drawn, against anti-aliasing and rounding (not an inset). */
        const val EDGE_PX = 1f

        /** The default reserve's line (210 px below the centre of a radius-240 circle) as a share of the radius. */
        const val LOWEST_ROW = 0.875f

        val DEFAULT = RoundViewport(240f, 240f, 240f, 450f)
    }
}

/** A square character's size and top, in px. */
internal data class CharacterBox(
    val size: Int,
    val top: Int,
)
