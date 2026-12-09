package dev.codyncspot.ui.overview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverviewGeometryTest {
    private val shifted = RoundViewport(236f, 244f, 240f, 446f)

    @Test fun cellsHaveBreathingRoomAcrossCountsFontsAndBurnInShifts() {
        val shifts = listOf(-4f, 0f, 4f).flatMap { dx -> listOf(-4f, 0f, 4f).map { dy -> dx to dy } }
        for (count in 1..4) {
            for (labelHeight in listOf(24f, 35f)) {
                for ((dx, dy) in shifts) {
                    val v = RoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
                    val plan = OverviewGeometry.plan(v, 240f, 240f, count, 70f, labelHeight)
                    assertEquals(count, plan.slots.size)
                    checkContentInside(plan, v, labelHeight)
                    checkSpacing(plan)
                }
            }
        }
    }

    private fun checkContentInside(
        plan: GridPlan,
        v: RoundViewport,
        labelHeight: Float,
    ) {
        plan.slots.forEach { slot ->
            val half = plan.avatarPx / 2f
            assertTrue(v.holds(slot.centerX - half, slot.top, slot.centerX + half, slot.top + plan.avatarPx, 1f))
            val labelTop = slot.top + plan.avatarPx + OverviewGeometry.LABEL_GAP
            // EDGE narrows the chord horizontally; the label span must fit the full R240 circle.
            assertTrue(v.holds(slot.labelLo, labelTop, slot.labelHi, labelTop + labelHeight, 0f))
            assertTrue(slot.top + plan.cellHeight <= v.contentBottom)
        }
    }

    private fun checkSpacing(plan: GridPlan) {
        plan.slots.zipWithNext().forEach { (a, b) ->
            if (a.top == b.top) {
                assertTrue("avatar gap >= 56", b.centerX - a.centerX - plan.avatarPx >= 56f)
                assertTrue("cell gap >= 32", b.centerX - b.cellHalf - a.centerX - a.cellHalf >= 32f)
                assertTrue("name span gap >= 32", b.labelLo - a.labelHi >= 32f)
            } else {
                assertTrue("row gap >= 32", b.top - a.top - plan.cellHeight >= 32f)
            }
        }
    }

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
