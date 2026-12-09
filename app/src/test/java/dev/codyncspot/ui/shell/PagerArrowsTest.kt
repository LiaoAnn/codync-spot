package dev.codyncspot.ui.shell

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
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
class PagerArrowsTest {
    private val context = RuntimeEnvironment.getApplication()

    private fun pager(count: Int, index: Int = 0) = SwipePager(context).apply {
        adapter = object : SwipePager.Adapter {
            override val count = count

            override fun create(context: Context): ShellPage = RecordingPage(context)

            override fun bind(page: ShellPage, index: Int) = Unit
        }
        refresh(index)
        val pager = this
        host(FrameLayout(context).apply { addView(pager, FrameLayout.LayoutParams(480, 480)) })
    }

    private fun image(pager: SwipePager): Bitmap =
        Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888).also { (pager.parent as View).draw(Canvas(it)) }

    private fun pixels(image: Bitmap, left: Boolean): Int {
        val xs = if (left) 0 until 32 else 448 until 480
        return xs.sumOf { x -> (218 until 262).count { y -> Color.alpha(image.getPixel(x, y)) > 0 } }
    }

    @Test fun largerThickerHintsUseTheAgreedBounds() {
        val bitmap = image(pager(3, 1))
        for ((left, expected) in listOf(true to Rect(12, 219, 30, 261), false to Rect(450, 219, 468, 261))) {
            val xs = if (left) 0 until 40 else 440 until 480
            val ink = xs.flatMap { x -> (200 until 280).map { y -> x to y } }
                .filter { (x, y) -> Color.alpha(bitmap.getPixel(x, y)) > 0 }
            assertTrue("visible hint", ink.isNotEmpty())
            val bounds = Rect(
                ink.minOf { it.first },
                ink.minOf { it.second },
                ink.maxOf { it.first } + 1,
                ink.maxOf { it.second } + 1,
            )
            assertEquals("18 by 42 px including the thicker stroke", expected, bounds)
            val solidCrossSection = xs.count { x -> Color.alpha(bitmap.getPixel(x, 230)) >= 40 }
            assertTrue("a thicker stroke at 38 percent opacity", solidCrossSection >= 6)
        }
    }

    private fun assertArrows(pager: SwipePager, left: Boolean, right: Boolean) {
        val image = image(pager)
        assertEquals("left arrow pixels", left, pixels(image, true) > 0)
        assertEquals("right arrow pixels", right, pixels(image, false) > 0)
        assertEquals("no extra child views", pager.livePages.size, pager.childCount)
    }

    @Test fun firstPageOnlyShowsRight() = assertArrows(pager(3), false, true)

    @Test fun lastPageOnlyShowsLeft() = assertArrows(pager(3, 2), true, false)

    @Test fun middlePageShowsBoth() = assertArrows(pager(3, 1), true, true)

    @Test fun onePageHasNoArrows() = assertArrows(pager(1), false, false)

    @Test fun emptyPagerHasNoArrows() = assertArrows(pager(0), false, false)

    @Test fun halfSwipeFadesOutAndSettleRestoresTheNewDirections() {
        val pager = pager(3)
        val touch = Touch(pager)
        touch.swipe(420f, 240f, 180f, 240f, durationMs = 600, release = false)
        assertArrows(pager, false, false)
        touch.up(180f, 240f)
        idle(300)
        assertArrows(pager, true, true)
    }

    @Test fun quarterSwipeIsDimmerAndCancelledSwipeRestoresRight() {
        val pager = pager(3)
        val original = image(pager).getPixel(460, 230)
        val touch = Touch(pager)
        touch.swipe(420f, 240f, 300f, 240f, durationMs = 600, release = false)
        val dimmed = image(pager).getPixel(460, 230)
        assertTrue("visible sample in full arrow", Color.alpha(original) > 0)
        assertTrue(Color.alpha(dimmed) in 1 until Color.alpha(original))
        touch.cancel(300f, 240f)
        idle(300)
        assertArrows(pager, false, true)
    }

    @Test fun jumpRefreshAndAccessibilityDescribeOnlyAvailableDirections() {
        val pager = pager(3)
        fun description(): String {
            val info = AccessibilityNodeInfo.obtain()
            pager.onInitializeAccessibilityNodeInfo(info)
            return info.contentDescription?.toString().orEmpty()
        }
        assertEquals("還有下一頁", description())
        pager.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null)
        assertArrows(pager, true, true)
        assertEquals("還有上一頁、下一頁", description())
        pager.setCurrentIndex(2)
        assertArrows(pager, true, false)
        assertEquals("還有上一頁", description())
        pager.adapter = object : SwipePager.Adapter {
            override val count = 1

            override fun create(context: Context): ShellPage = RecordingPage(context)

            override fun bind(page: ShellPage, index: Int) = Unit
        }
        pager.refresh()
        assertArrows(pager, false, false)
        assertEquals("", description())
    }
}
