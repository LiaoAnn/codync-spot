package dev.codyncspot.ui.bot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class RoundViewportTest {
    private val circle = RoundViewport.DEFAULT

    @Test
    fun defaultIsTheUnshiftedSpotCircleWithThirtyPxForTheIndicator() {
        assertEquals(RoundViewport(240f, 240f, 240f, 450f), circle)
    }

    @Test
    fun rowWidthFollowsTheChordAtItsNarrowerEdge() {
        // At y=450 the circle is 2*sqrt(240²-210²) ≈ 232.4 px wide; minus the 1 px edge on both sides.
        assertEquals(230, circle.widthBetween(420f, 450f))
        // Through the middle the whole width, less the edge.
        assertEquals(478, circle.widthBetween(240f, 240f))
        // A row spanning the centre is limited by the edge farther from it.
        assertEquals(circle.widthBetween(100f, 100f), circle.widthBetween(100f, 300f))
        assertEquals(0, circle.widthBetween(0f, 0f))
    }

    @Test
    fun characterIsTheBiggestSquareTouchingTheTopAndEndingAboveTheLimit() {
        val box = circle.character(380f)
        assertTrue("size ${box.size}", box.size > 300)
        assertTrue("ends ${box.top + box.size} above the limit", box.top + box.size <= 380)
        assertCornersInside(box)
        // One px bigger, with its top on the circle, ends below the limit: it is the maximum.
        val bigger = box.size + 1
        val top = 240 - sqrt(239.0 * 239.0 - (bigger / 2.0) * (bigger / 2.0))
        assertTrue(top + bigger > 380)
    }

    @Test
    fun withNoLimitTheBottomCornersBoundTheCharacter() {
        val box = circle.character(1000f)
        assertCornersInside(box)
        // One px bigger, its top on the circle, puts its bottom corners outside it.
        val bigger = box.size + 1
        val half = bigger / 2.0
        val top = 240 - sqrt(239.0 * 239.0 - half * half)
        val dy = top + bigger - 240
        assertTrue("size ${box.size}", half * half + dy * dy > 239.0 * 239.0)
    }

    @Test
    fun characterFollowsAShiftedCircle() {
        val shifted = RoundViewport(236f, 244f, 240f, 446f)
        val box = shifted.character(370f)
        assertTrue(box.top + box.size <= 370)
        val half = box.size / 2f
        val bottom = (box.top + box.size).toFloat()
        val corners =
            listOf(
                236f - half to box.top.toFloat(),
                236f + half to box.top.toFloat(),
                236f - half to bottom,
                236f + half to bottom,
            )
        for ((x, y) in corners) {
            val dx = x - 236f
            val dy = y - 244f
            assertTrue(dx * dx + dy * dy <= 240f * 240f)
        }
    }

    @Test
    fun nothingFitsAboveTheTopOfTheCircle() {
        assertEquals(0, circle.character(0f).size)
    }

    private fun assertCornersInside(box: CharacterBox) {
        val half = box.size / 2f
        for (y in listOf(box.top, box.top + box.size)) {
            for (x in listOf(240f - half, 240f + half)) {
                val dx = x - 240f
                val dy = y - 240f
                assertTrue("corner ($x,$y)", dx * dx + dy * dy <= 240f * 240f)
            }
        }
    }
}
