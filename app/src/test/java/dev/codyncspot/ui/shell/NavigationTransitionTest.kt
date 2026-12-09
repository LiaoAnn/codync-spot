package dev.codyncspot.ui.shell

import android.view.View
import dev.codyncspot.SpotPresentation
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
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
class NavigationTransitionTest {
    private fun routeAnimator(screen: SpotScreenView): android.animation.ValueAnimator? {
        val field = SpotScreenView::class.java.getDeclaredField("transition")
        field.isAccessible = true
        return field.get(screen) as? android.animation.ValueAnimator
    }

    private fun shown(): SpotScreenView {
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(SpotFixtures.twoHosts)
        host(presentation.screen)
        return presentation.screen
    }

    @Test fun entryAndReturnFadeOverAnOpaquePageAndBlockReentry() {
        val screen = shown()
        val key = SpotFixtures.mineBots.first().key
        screen.openBot(key)
        assertEquals(View.VISIBLE, screen.overviewPager.visibility)
        assertEquals(0f, screen.botPager.alpha, 0.01f)
        val animator = routeAnimator(screen)!!
        assertEquals(180L, animator.duration)
        animator.currentPlayTime = 80
        assertTrue("alpha at 80ms: " + screen.botPager.alpha, screen.botPager.alpha > 0f && screen.botPager.alpha < 1f)
        screen.openBot(SpotFixtures.workBots.first().key)
        assertEquals(ShellRoute.Bot(key), screen.route)
        animator.end()
        assertEquals(View.GONE, screen.overviewPager.visibility)
        assertTrue(screen.indicator.showsDots)
        screen.handleBack()
        assertEquals(View.VISIBLE, screen.botPager.visibility)
        routeAnimator(screen)!!.end()
        assertEquals(View.GONE, screen.botPager.visibility)
        assertEquals(1f, screen.overviewPager.alpha, 0f)
    }

    @Test fun backgroundAndHostRemovalFinishTransitionsAndStopPages() {
        val screen = shown()
        screen.openBot(SpotFixtures.mineBots.first().key)
        idle(60)
        screen.setForeground(false)
        assertEquals(1f, screen.botPager.alpha, 0f)
        assertEquals(View.GONE, screen.overviewPager.visibility)
        screen.bind(SpotFixtures.unpaired)
        idle(300)
        assertEquals(ShellScreen.Unpaired, screen.overlay.screen)
        assertFalse(screen.gateOpen)
    }

    @Test fun chromeStaysAtItsNominalPositionDuringSwipeAndMovesWithBurnIn() {
        val screen = shown()
        screen.applyBurnIn(0, 0)
        idle(60)
        val pager = screen.overviewPager
        val header = pager.pageAt(0)!!.fixedChrome!!
        val before = IntArray(2).also { header.getLocationOnScreen(it) }
        val touch = Touch(pager)
        touch.swipe(380f, 240f, 260f, 240f, durationMs = 150, release = false)
        val during = IntArray(2).also { header.getLocationOnScreen(it) }
        assertEquals(before.toList(), during.toList())
        touch.cancel(260f, 240f)
        idle(300)
        screen.applyBurnIn(4, -4)
        idle(60)
        val shifted = IntArray(2).also { header.getLocationOnScreen(it) }
        assertEquals(before[0] + 4, shifted[0])
        assertEquals(before[1] - 4, shifted[1])
    }
}
