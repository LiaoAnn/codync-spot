package dev.codyncspot.ui.shell

import android.animation.ValueAnimator
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import dev.codyncspot.SpotPresentation
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationEdgeCasesTest {
    private fun shown(): SpotScreenView {
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(SpotFixtures.twoHosts)
        host(presentation.screen)
        return presentation.screen
    }

    private fun animator(screen: SpotScreenView): ValueAnimator? =
        SpotScreenView::class.java.getDeclaredField("transition").let {
            it.isAccessible = true
            it.get(screen) as? ValueAnimator
        }

    @Test fun repeatedLayoutsAtNonzeroPageNeverAccumulateHeaderScroll() {
        val screen = shown()
        screen.showOverviewPage(1)
        idle(60)
        val header = screen.overviewPager.pageAt(1)!!.fixedChrome!!
        val before = IntArray(2).also { header.getLocationOnScreen(it) }
        repeat(4) {
            screen.overviewPager.requestLayout()
            idle(60)
            val after = IntArray(2).also { header.getLocationOnScreen(it) }
            assertEquals(before.toList(), after.toList())
        }
    }

    @Test fun transitionBlocksBothPagersAccessibilityAndCancelsHeaderLongPress() {
        val screen = shown()
        val touch = Touch(screen)
        touch.down(240f, 45f)
        touch.hold(2_900)
        screen.openBot(SpotFixtures.mineBots.first().key)
        assertFalse(screen.overviewPager.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
        assertFalse(screen.botPager.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
        touch.hold(110)
        assertNull(screen.overlay.screen)
        touch.up(240f, 45f)
        animator(screen)?.end()
        screen.applyBurnIn(4, 4)
        idle(60)
        assertEquals(4 to 4, screen.committedOffset)
    }

    @Test fun disabledSystemAnimationsSwitchImmediatelyWithoutAnAnimator() {
        ReflectionHelpers.setStaticField(ValueAnimator::class.java, "sDurationScale", 0f)
        try {
            val screen = shown()
            screen.openBot(SpotFixtures.mineBots.first().key)
            assertNull(animator(screen))
            assertEquals(View.GONE, screen.overviewPager.visibility)
            assertEquals(1f, screen.botPager.alpha, 0f)
            screen.handleBack()
            assertEquals(View.GONE, screen.botPager.visibility)
        } finally {
            ReflectionHelpers.setStaticField(ValueAnimator::class.java, "sDurationScale", 1f)
        }
    }
}
