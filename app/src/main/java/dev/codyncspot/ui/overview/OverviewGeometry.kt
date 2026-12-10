package dev.codyncspot.ui.overview

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The visible circle in this page's own px and the lowest y the page may fill (#22's page dots sit below it). The
 * pager shell (#22) sends it through [OverviewPageView.setRoundViewport]; the page never moves itself.
 */
internal data class RoundViewport(
    val cx: Float,
    val cy: Float,
    val radius: Float,
    val contentBottom: Float,
) {
    init {
        require(cx.isFinite() && cy.isFinite() && contentBottom.isFinite()) { "viewport must be finite" }
        require(radius.isFinite() && radius > 0f) { "radius must be positive" }
    }

    /** Half the circle's width at height [y]; 0 outside it. */
    fun halfChord(y: Float): Float {
        val d = abs(y - cy)
        return if (d >= radius) 0f else sqrt(radius * radius - d * d)
    }

    /** Half the width usable over the whole band [top]..[bottom], [margin] in from the circle. */
    fun halfSpan(
        top: Float,
        bottom: Float,
        margin: Float,
    ): Float = max(0f, min(halfChord(top), halfChord(bottom)) - margin)

    /** True when the box's four corners are at least [margin] inside the circle. */
    fun holds(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        margin: Float,
    ): Boolean =
        listOf(left to top, right to top, left to bottom, right to bottom).all { (x, y) ->
            hypot(x - cx, y - cy) <= radius - margin
        }

    companion object {
        /** The unshifted 480 px circle, page dots assumed 30 px high until #22 measures them. */
        val DEFAULT = RoundViewport(240f, 240f, 240f, 450f)
    }
}

/**
 * One cell: its nominal centre line and top, its half width (the touch target), and the span its name row may use
 * ([labelLo]..[labelHi], page px): toward the middle when the circle's edge is near.
 */
internal data class CellSlot(
    val centerX: Float,
    val top: Float,
    val cellHalf: Float,
    val labelLo: Float,
    val labelHi: Float,
)

/** Where the 1 to 4 cells of a page go, and how big the characters are. */
internal data class GridPlan(
    val avatarPx: Int,
    val cellHeight: Float,
    val slots: List<CellSlot>,
)

/**
 * Lays every page out as the same 2×2 grid, filling its first 1 to 4 slots in row order and leaving the rest blank,
 * around the page's nominal centre ([anchorX], [anchorY]: the middle of the page, the circle's widest part) and
 * as big as the circle allows. A burn-in shifted viewport only narrows or shrinks things; the cells keep their nominal
 * places (the shell moves the whole page). A plan fits when every character is inside the circle and every name gets
 * at least [MIN_LABEL] px; if none fits (huge fonts, a very low content bottom) the [MIN_AVATAR] plan is used anyway.
 */
internal object OverviewGeometry {
    // Only reached when nothing bigger fits (large system fonts under the mixed header): the text keeps its size and
    // the character gives way. Noto Sans CJK's taller line box (#68) needs a little more room there than Roboto did.
    const val MIN_AVATAR = 88

    // Design 2c (#68): a slightly smaller character and tighter cells. LABEL_GAP and ROW_GAP are the study's 6 and 24
    // px less half of how much taller the name's box is on Android (34 px at 23 sp) than the CSS line box (28 px), so
    // the ink sits where the study put it.
    const val MAX_AVATAR = 120
    const val LABEL_GAP = 3f
    const val ROW_GAP = 21f

    const val EDGE = 2f

    // 64, not 40: each name may use half the 184 px pitch less 10, so "● Code Review" (16 + 6 + 139 px) fits whole.
    const val COL_GAP = 64f
    const val MIN_LABEL = 120f
    private const val CELL_GAP = 10f
    private const val STEP = 2
    private const val MAX_CELLS = 4

    // #40 arrows occupy screen x8..34 / 446..472, y215..265 including their burn-in envelope.
    // Page content may also shift ±4px: nominal x40..440 leaves another 2px, only in y209..271.
    private const val ARROW_BAND_HALF = 31f
    private const val ARROW_CONTENT_HALF = 200f

    private val ROWS = listOf(2, 2)

    /** The biggest plan that fits between [top] and the viewport's content bottom, or the smallest one if none do. */
    @Suppress("LongParameterList") // The viewport, the nominal centre, and what the page measured.
    fun plan(
        viewport: RoundViewport,
        anchorX: Float,
        anchorY: Float,
        count: Int,
        top: Float,
        labelHeight: Float,
        minimumAvatar: Int = MIN_AVATAR,
    ): GridPlan {
        require(count in 1..MAX_CELLS)
        require(minimumAvatar in 1..MAX_AVATAR)
        val grid = Grid(viewport, anchorX, anchorY, ROWS, top, labelHeight)
        for (size in MAX_AVATAR downTo minimumAvatar step STEP) {
            grid.place(size, strict = true)?.let { return it.copy(slots = it.slots.take(count)) }
        }
        val fallback = checkNotNull(grid.place(minimumAvatar, strict = false))
        return fallback.copy(slots = fallback.slots.take(count))
    }

    private class Grid(
        val v: RoundViewport,
        val anchorX: Float,
        val anchorY: Float,
        val rows: List<Int>,
        val top: Float,
        val labelHeight: Float,
    ) {
        fun place(
            size: Int,
            strict: Boolean,
        ): GridPlan? {
            val cellHeight = size + LABEL_GAP + labelHeight
            val gridHeight = rows.size * cellHeight + (rows.size - 1) * ROW_GAP
            val firstTop = (anchorY - gridHeight / 2).coerceIn(top, max(top, v.contentBottom - gridHeight))
            val pitch = size + COL_GAP
            val slots = mutableListOf<CellSlot>()
            var fits = top + gridHeight <= v.contentBottom
            rows.forEachIndexed { row, inRow ->
                val rowTop = firstTop + row * (cellHeight + ROW_GAP)
                val cellHalf = pitch / 2 - CELL_GAP
                for (i in 0 until inRow) {
                    val x = anchorX + (i - (inRow - 1) / 2f) * pitch
                    val slot = slot(x, rowTop, size, cellHalf)
                    val half = size / 2f
                    fits = fits &&
                        v.holds(x - half, rowTop, x + half, rowTop + size, EDGE) &&
                        slot.labelHi - slot.labelLo >= MIN_LABEL &&
                        clearsArrows(x - half, rowTop, x + half, rowTop + size) &&
                        clearsArrows(slot.labelLo, rowTop + size + LABEL_GAP, slot.labelHi, rowTop + cellHeight)
                    slots += slot
                }
            }
            return if (fits || !strict) GridPlan(size, cellHeight, slots) else null
        }

        private fun clearsArrows(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
        ): Boolean =
            bottom <= anchorY - ARROW_BAND_HALF || top >= anchorY + ARROW_BAND_HALF ||
                (left >= anchorX - ARROW_CONTENT_HALF && right <= anchorX + ARROW_CONTENT_HALF)

        private fun slot(
            x: Float,
            rowTop: Float,
            size: Int,
            cellHalf: Float,
        ): CellSlot {
            val labelTop = rowTop + size + LABEL_GAP
            val span = v.halfSpan(labelTop, labelTop + labelHeight, EDGE)
            val lo = max(x - cellHalf, v.cx - span)
            val hi = max(lo, min(x + cellHalf, v.cx + span))
            return CellSlot(x, rowTop, cellHalf, lo, hi)
        }
    }
}
