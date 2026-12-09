package dev.codyncspot.ui.overview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverviewGeometryTest {
    private val shifted = RoundViewport(236f, 244f, 240f, 446f)

    @Test fun namesNearTheEdgeReachTowardsTheMiddleInsteadOfShrinkingBothSides() {
        val plan = OverviewGeometry.plan(RoundViewport.DEFAULT, 240f, 240f, 4, 70f, 35f)
        val bottomRight = plan.slots[3]
        val innerEdge = bottomRight.centerX - bottomRight.cellHalf
        assertTrue("reaches the cell's inner edge", bottomRight.labelLo <= innerEdge + 3f)
        val bottomLeft = plan.slots[2]
        assertTrue(bottomLeft.labelHi >= bottomLeft.centerX + bottomLeft.cellHalf - 3f)
        plan.slots.forEach { assertTrue(it.labelHi - it.labelLo >= OverviewGeometry.MIN_LABEL) }
    }

    @Test fun cellsKeepTheirNominalCentresWhenTheCircleMoves() {
        for (count in 1..4) {
            val still = OverviewGeometry.plan(RoundViewport.DEFAULT, 240f, 240f, count, 70f, 35f)
            val moved = OverviewGeometry.plan(shifted, 240f, 240f, count, 70f, 35f)
            // Characters may shrink to fit the moved circle, but each row stays centred on the page's own middle.
            for (plan in listOf(still, moved)) {
                var i = 0
                OverviewGeometry.rows(count).forEach { inRow ->
                    val row = plan.slots.subList(i, i + inRow)
                    assertEquals(240f, row.map { it.centerX }.average().toFloat(), 0.01f)
                    i += inRow
                }
            }
        }
    }

    @Test fun labelsAndCharactersStayInsideTheMovedCircleAndAboveItsBottom() {
        for (count in 1..4) {
            val plan = OverviewGeometry.plan(shifted, 240f, 240f, count, 70f, 35f)
            plan.slots.forEach {
                val half = plan.avatarPx / 2f
                assertTrue(shifted.holds(it.centerX - half, it.top, it.centerX + half, it.top + plan.avatarPx, 1f))
                val labelTop = it.top + plan.avatarPx + OverviewGeometry.LABEL_GAP
                assertTrue(shifted.holds(it.labelLo, labelTop, it.labelHi, labelTop + 35f, 1f))
                assertTrue(it.top + plan.cellHeight <= shifted.contentBottom)
            }
        }
    }
}
