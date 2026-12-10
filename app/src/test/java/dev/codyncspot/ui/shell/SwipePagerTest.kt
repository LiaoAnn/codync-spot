package dev.codyncspot.ui.shell

import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SwipePagerTest {
    private val context = RuntimeEnvironment.getApplication()
    private val log = mutableListOf<String>()
    private val created = mutableListOf<RecordingPage>()
    private val selected = mutableListOf<Int>()
    private var swipesDown = 0
    private lateinit var pager: SwipePager
    private lateinit var touch: Touch

    private fun adapter(count: Int) =
        object : SwipePager.Adapter {
            override val count = count

            override fun create(context: Context): ShellPage = RecordingPage(context, log).also { created += it }

            override fun bind(
                page: ShellPage,
                index: Int,
            ) {
                (page as RecordingPage).name = "p$index"
            }
        }

    private fun setUp(
        count: Int,
        start: Int = 0,
    ) {
        pager = SwipePager(context)
        pager.adapter = adapter(count)
        pager.refresh(start)
        pager.onPageSelected = { selected += it }
        pager.onSwipeDown = { swipesDown++ }
        pager.setPagesShown(true)
        host(pager)
        touch = Touch(pager)
    }

    private fun page(index: Int) = pager.pageAt(index) as RecordingPage

    @Before fun reset() {
        log.clear()
    }

    @Test fun dragPastAThirdGoesToTheNextPage() {
        setUp(3)
        touch.swipe(400f, 240f, 400f - 170f, 240f, durationMs = 1_000)
        idle(SETTLE)
        assertEquals(1, pager.currentIndex)
        assertEquals(480, pager.pageScroll)
        assertEquals(listOf(1), selected)
    }

    @Test fun shortSlowDragSpringsBack() {
        setUp(3)
        touch.swipe(400f, 240f, 300f, 240f, durationMs = 1_000)
        idle(SETTLE)
        assertEquals(0, pager.currentIndex)
        assertEquals(0, pager.pageScroll)
        assertTrue(selected.isEmpty())
    }

    @Test fun shortFastFlingChangesPage() {
        setUp(3, start = 1)
        touch.swipe(200f, 240f, 280f, 240f, durationMs = 40, steps = 4)
        idle(SETTLE)
        assertEquals(0, pager.currentIndex)
    }

    @Test fun pageFollowsTheFingerWhileDragging() {
        setUp(3)
        touch.swipe(400f, 240f, 300f, 240f, durationMs = 200, release = false)
        assertEquals(100, pager.pageScroll)
    }

    @Test fun settlingTakesAtMost250ms() {
        setUp(3)
        touch.swipe(400f, 240f, 220f, 240f, durationMs = 1_000)
        idle(250)
        assertEquals(480, pager.pageScroll)
        assertTrue(pager.isIdle)
    }

    @Test fun firstAndLastPageResistAndDoNotWrap() {
        setUp(3)
        touch.swipe(100f, 240f, 400f, 240f, durationMs = 300, release = false)
        assertTrue("resistance at the start: ${pager.pageScroll}", pager.pageScroll > -150 && pager.pageScroll < 0)
        touch.up(400f, 240f)
        idle(SETTLE)
        assertEquals(0, pager.currentIndex)
        pager.setCurrentIndex(2)
        touch.swipe(400f, 240f, 40f, 240f, durationMs = 100)
        idle(SETTLE)
        assertEquals(2, pager.currentIndex)
        assertEquals(960, pager.pageScroll)
    }

    @Test fun tapReachesThePage() {
        setUp(3)
        touch.down(240f, 240f)
        touch.up(242f, 241f, 100)
        assertEquals(1, page(0).clicks)
    }

    @Test fun threeSecondHoldReachesThePageOnlyAtThreeSeconds() {
        setUp(3)
        touch.down(240f, 240f)
        touch.hold(2_999)
        assertEquals(0, page(0).longPresses)
        touch.hold(1)
        assertEquals(1, page(0).longPresses)
        touch.up(240f, 240f, 0)
        assertEquals(0, page(0).clicks)
    }

    @Test fun horizontalDragThenHoldNeverLongPressesOrClicks() {
        setUp(3)
        touch.down(300f, 240f)
        touch.move(260f, 240f)
        touch.hold(3_500)
        touch.up(260f, 240f, 0)
        idle(SETTLE)
        assertEquals(0, page(0).longPresses)
        assertEquals(0, page(0).clicks)
        assertEquals(1, page(0).cancels)
    }

    @Test fun diagonalAndUpwardDragsPastSlopCancelThePage() {
        setUp(3)
        touch.down(240f, 300f)
        touch.move(220f, 270f)
        touch.move(200f, 240f)
        touch.hold(3_500)
        touch.up(200f, 240f, 0)
        assertEquals(0, page(0).longPresses)
        assertEquals(0, page(0).clicks)
        assertEquals(1, page(0).cancels)
        assertEquals(0, swipesDown)
    }

    @Test fun swipeDownCallsBackOnceAndCancelsThePage() {
        setUp(3)
        touch.swipe(240f, 100f, 245f, 300f, durationMs = 200)
        assertEquals(1, swipesDown)
        assertEquals(1, page(0).cancels)
        assertEquals(0, page(0).clicks)
        touch.swipe(240f, 100f, 240f, 130f, durationMs = 400)
        assertEquals("a short slow drag down is not a swipe", 1, swipesDown)
    }

    @Test fun swipeDownIsIgnoredWithoutHandler() {
        setUp(3)
        pager.onSwipeDown = null
        touch.swipe(240f, 100f, 245f, 300f, durationMs = 200)
        assertEquals(0, page(0).clicks)
        assertEquals(0, pager.currentIndex)
    }

    @Test fun secondFingerEndsTheGestureWithoutClickOrPageChange() {
        setUp(3)
        touch.down(300f, 240f)
        touch.secondDown(300f, 240f, 200f, 240f)
        touch.move(100f, 240f)
        touch.secondUp(100f, 240f, 200f, 240f)
        touch.up(100f, 240f)
        idle(SETTLE)
        assertEquals(0, pager.currentIndex)
        assertEquals(0, page(0).clicks)
        assertEquals(1, page(0).cancels)
    }

    @Test fun systemCancelSpringsBackWithoutChangingPage() {
        setUp(3)
        touch.swipe(400f, 240f, 100f, 240f, durationMs = 300, release = false)
        touch.cancel(100f, 240f)
        idle(SETTLE)
        assertEquals(0, pager.currentIndex)
        assertEquals(0, pager.pageScroll)
        assertTrue(selected.isEmpty())
    }

    @Test fun touchDuringTheSettleNeverLeavesThePagerBetweenPages() {
        setUp(3)
        var settled = 0
        pager.onSettled = { settled++ }
        touch.swipe(400f, 240f, 220f, 240f, durationMs = 400)
        assertFalse("settling", pager.isIdle)
        val before = settled
        touch.down(240f, 240f)
        assertEquals("no settled callback while the finger is down", before, settled)
        touch.up(240f, 240f, 30)
        idle(SETTLE)
        assertTrue(pager.isIdle)
        assertEquals(pager.currentIndex * 480, pager.pageScroll)
    }

    @Test fun tapCatchingAFreshSettleFinishesTheSwipeInsteadOfRevertingIt() {
        setUp(3)
        touch.swipe(400f, 240f, 220f, 240f, durationMs = 400)
        touch.down(240f, 240f)
        touch.up(240f, 240f, 30)
        idle(SETTLE)
        assertEquals(1, pager.currentIndex)
        assertEquals(480, pager.pageScroll)
        assertEquals(listOf(1), selected)
    }

    @Test fun aPageTakingItsOwnGestureNeverLeavesThePagerBusy() {
        setUp(3)
        val page = page(0)
        page.setOnTouchListener { v, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                v.parent.requestDisallowInterceptTouchEvent(
                    true,
                )
            }
            false
        }
        touch.down(240f, 240f)
        touch.move(100f, 240f)
        touch.up(100f, 240f)
        pager.setPagesShown(false)
        pager.setPagesShown(true)
        assertTrue(pager.isIdle)
    }

    @Test fun pagerIsImportantForAccessibility() {
        setUp(3)
        assertEquals(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES, pager.importantForAccessibility)
    }

    @Test fun onlyTheCurrentPageIsActiveAndAtMostThreeViewsLive() {
        setUp(10, start = 5)
        assertEquals(3, pager.childCount)
        assertEquals(listOf(4, 5, 6), (4..6).filter { pager.pageAt(it) != null })
        assertTrue(page(5).active)
        assertFalse(page(4).active)
        assertFalse(page(6).active)
        log.clear()
        touch.swipe(400f, 240f, 100f, 240f, durationMs = 300)
        idle(SETTLE)
        assertEquals(6, pager.currentIndex)
        assertEquals(3, pager.childCount)
        assertEquals("old page goes inactive before the new one goes active", listOf("p5:off", "p6:on"), log)
        assertTrue(created.size <= 4)
    }

    @Test fun firstPageHasOnlyTwoViews() {
        setUp(10)
        assertEquals(2, pager.childCount)
    }

    @Test fun hiddenPagerHasNoActivePageAndComesBack() {
        setUp(3)
        pager.setPagesShown(false)
        assertFalse(page(0).active)
        pager.setPagesShown(true)
        assertTrue(page(0).active)
    }

    @Test fun refreshRebindsLivePagesAndClampsTheIndex() {
        setUp(5, start = 4)
        pager.adapter = adapter(2)
        pager.refresh(4)
        assertEquals(1, pager.currentIndex)
        assertEquals(2, pager.childCount)
        assertEquals("p1", page(1).name)
    }

    @Test fun accessibilityScrollsWithinBounds() {
        setUp(3)
        val info = AccessibilityNodeInfo.obtain()
        pager.onInitializeAccessibilityNodeInfo(info)
        assertTrue(info.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD))
        assertFalse(info.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD))
        assertTrue(pager.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
        assertEquals(1, pager.currentIndex)
        assertEquals(listOf(1), selected)
        assertTrue(page(1).active)
        pager.setCurrentIndex(2)
        assertFalse(pager.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
    }

    @Test fun newPagesGetTheCurrentViewport() {
        setUp(10)
        val moved = RoundViewport(244f, 236f, 240f, 450f)
        pager.setViewport(moved)
        assertEquals(moved, page(0).viewport)
        pager.setCurrentIndex(5)
        assertEquals(moved, page(6).viewport)
    }

    private companion object {
        const val SETTLE = 300L
    }
}
