package dev.codyncspot.ui.shell

import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageIndicatorViewTest {
    private fun indicator() = PageIndicatorView(RuntimeEnvironment.getApplication())

    private fun PageIndicatorView.measured(): PageIndicatorView {
        val spec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        measure(spec, spec)
        return this
    }

    @Test fun overviewUpToSevenPagesShowsDots() {
        val view = indicator()
        view.setPages(7, 1, numbersOnly = false)
        assertTrue(view.showsDots)
        assertEquals(7, view.pageCount)
        assertEquals("第 2 頁，共 7 頁", view.contentDescription)
    }

    @Test fun currentDotIsBiggerAndFilledNotJustColored() {
        val view = indicator()
        view.setPages(3, 1, numbersOnly = false)
        assertTrue(view.dotRadius(1) > view.dotRadius(0))
        assertTrue(view.dotFilled(1))
        assertFalse(view.dotFilled(0))
        assertFalse(view.dotFilled(2))
    }

    @Test fun moreThanSevenOverviewPagesShowNumbers() {
        val view = indicator()
        view.setPages(12, 2, numbersOnly = false)
        assertFalse(view.showsDots)
        assertEquals("3/12", view.label)
    }

    @Test fun botPagesAlwaysShowNumbers() {
        val view = indicator()
        view.setPages(7, 2, numbersOnly = true)
        assertFalse(view.showsDots)
        assertEquals("3/7", view.label)
        assertEquals("第 3 頁，共 7 頁", view.contentDescription)
    }

    @Test fun oneOrNoPageShowsNothing() {
        val view = indicator()
        view.setPages(1, 0, numbersOnly = false)
        assertEquals(View.GONE, view.visibility)
        view.setPages(0, 0, numbersOnly = true)
        assertEquals(View.GONE, view.visibility)
        view.setPages(2, 0, numbersOnly = true)
        assertEquals(View.VISIBLE, view.visibility)
    }

    /** #68: Noto Sans CJK's bounding box is 2.86 em tall; the numbers take the face's line box (1.45 em), not that. */
    @Test fun numbersTakeTheLineBoxNotTheFontBoundingBox() {
        val view = indicator().apply { setPages(9, 2, numbersOnly = false) }.measured()
        val metrics = view.textPaint.fontMetrics
        assertEquals(kotlin.math.ceil(metrics.descent - metrics.ascent).toInt(), view.measuredHeight)
        assertTrue("height ${view.measuredHeight}", view.measuredHeight <= 30)
    }

    @Test fun measuresWholeTextBoxAndGrowsWithFontScale() {
        val normal = indicator().apply { setPages(1000, 998, numbersOnly = true) }.measured()
        RuntimeEnvironment.setFontScale(1.3f)
        val large = indicator().apply { setPages(1000, 998, numbersOnly = true) }.measured()
        assertTrue(normal.measuredHeight >= 20)
        assertTrue(large.measuredHeight > normal.measuredHeight)
        assertTrue(large.measuredWidth > normal.measuredWidth)
    }

    @Test fun dotsMeasureTheirRow() {
        val view = indicator().apply { setPages(7, 0, numbersOnly = false) }.measured()
        assertTrue(view.measuredWidth > 7 * 2 * view.dotRadius(1))
        assertTrue(view.measuredHeight >= 2 * view.dotRadius(0))
    }
}
