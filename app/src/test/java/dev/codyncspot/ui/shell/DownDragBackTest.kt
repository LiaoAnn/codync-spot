package dev.codyncspot.ui.shell

import android.animation.ValueAnimator
import android.view.View
import dev.codyncspot.SpotPresentation
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #73: dragging a bot page down moves it with the finger; the release finishes the way back to the overview from
 * where the finger left it, or springs the page back. Never a plain fade on release.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DownDragBackTest {
    private fun onBot(): SpotScreenView {
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(SpotFixtures.twoHosts)
        host(presentation.screen)
        presentation.screen.applyBurnIn(0, 0)
        idle(60)
        presentation.screen.openBot(SpotFixtures.mineBots.first().key)
        idle(400)
        assertTrue(presentation.screen.route is ShellRoute.Bot)
        return presentation.screen
    }

    private fun animator(screen: SpotScreenView, field: String): ValueAnimator? =
        SpotScreenView::class.java.getDeclaredField(field).let {
            it.isAccessible = true
            it.get(screen) as? ValueAnimator
        }

    private fun assertAtRest(page: View) {
        val screen = page.parent.parent.parent as SpotScreenView
        assertEquals("page dots back", 1f, screen.indicator.alpha, 0f)
        assertEquals(0f, page.translationY, 0f)
        assertEquals(1f, page.scaleX, 0f)
        assertEquals(1f, page.scaleY, 0f)
        assertEquals(1f, page.alpha, 0f)
    }

    /** A slow drag straight down from (240, 150) by [by] px, 10 px every 50 ms (200 px/s: no fling). */
    private fun slowDown(touch: Touch, by: Int): Float {
        touch.down(240f, 150f)
        var y = 150f
        while (y < 150f + by) {
            y += 10f
            touch.move(240f, y, afterMs = 50)
        }
        return y
    }

    @Test fun thePageFollowsTheFingerDown() {
        val screen = onBot()
        val page = screen.botPager
        val touch = Touch(screen)
        touch.down(240f, 150f)
        touch.move(240f, 170f, afterMs = 50) // past the slop: the drag starts here
        val start = page.translationY
        var previous = start
        for (y in listOf(200f, 240f, 280f, 320f)) {
            touch.move(240f, y, afterMs = 50)
            assertEquals("follows the finger 1:1 at y=$y", y - 170f, page.translationY - start, 1f)
            assertTrue(page.translationY > previous)
            previous = page.translationY
        }
        assertTrue("shrinks slightly: ${page.scaleX}", page.scaleX < 1f && page.scaleX >= 0.9f)
        assertTrue("fades slightly: ${page.alpha}", page.alpha < 1f && page.alpha >= 0.6f)
        assertTrue("still the bot page while dragging", screen.route is ShellRoute.Bot)
        touch.move(240f, 120f, afterMs = 50) // back above the start: never moves up
        assertEquals(0f, page.translationY, 0f)
        touch.cancel(240f, 120f)
        idle(400)
        assertAtRest(page)
    }

    @Test fun aLongDragFinishesFromWhereTheFingerLeftIt() {
        val screen = onBot()
        val page = screen.botPager
        val touch = Touch(screen)
        val y = slowDown(touch, 200)
        val released = page.translationY
        val releasedAlpha = page.alpha
        assertTrue(released > 150f)
        touch.up(240f, y, afterMs = 50)
        assertTrue("back to the overview at once", screen.route is ShellRoute.Overview)
        val exit = requireNotNull(animator(screen, "transition"))
        assertEquals(View.VISIBLE, page.visibility)
        assertEquals(released, page.translationY, 1f)
        exit.currentPlayTime = exit.duration / 2
        assertTrue("keeps going down: ${page.translationY}", page.translationY > released)
        assertTrue("fades out: ${page.alpha}", page.alpha < releasedAlpha)
        val overviewAlpha = screen.overviewPager.alpha
        assertTrue("overview fades in: $overviewAlpha", overviewAlpha > 0f && overviewAlpha < 1f)
        exit.end()
        assertEquals(View.GONE, page.visibility)
        assertAtRest(page)
        assertEquals(1f, screen.overviewPager.alpha, 0f)
    }

    @Test fun aShortDragSpringsBack() {
        val screen = onBot()
        val page = screen.botPager
        val touch = Touch(screen)
        val y = slowDown(touch, 60)
        val released = page.translationY
        assertTrue(released > 30f)
        touch.up(240f, y, afterMs = 50)
        assertTrue(screen.route is ShellRoute.Bot)
        val spring = requireNotNull(animator(screen, "dragAnim"))
        assertTrue("short and restrained: ${spring.duration}", spring.duration in 80L..200L)
        spring.currentPlayTime = spring.duration / 2
        assertTrue("on its way back: ${page.translationY}", page.translationY > 0f && page.translationY < released)
        spring.end()
        assertAtRest(page)
        assertNull(animator(screen, "transition"))
        assertEquals(View.GONE, screen.overviewPager.visibility)
    }

    @Test fun aFingerCatchesTheSpringBackAndDragsOn() {
        val screen = onBot()
        val page = screen.botPager
        val touch = Touch(screen)
        val y = slowDown(touch, 60)
        touch.up(240f, y, afterMs = 50)
        val spring = requireNotNull(animator(screen, "dragAnim"))
        spring.currentPlayTime = spring.duration / 2
        val caught = page.translationY
        assertTrue(caught > 0f)
        touch.down(240f, 200f)
        assertEquals("stops where it is", caught, page.translationY, 0.5f)
        assertNull(animator(screen, "dragAnim"))
        touch.move(240f, 220f, afterMs = 50)
        var at = 220f
        while (at < 400f) {
            at += 20f
            touch.move(240f, at, afterMs = 50)
        }
        assertTrue("drags on from there: ${page.translationY}", page.translationY > caught + 150f)
        touch.up(240f, at, afterMs = 50)
        assertTrue(screen.route is ShellRoute.Overview)
    }

    @Test fun aFingerThatDoesNotDragLetsItSpringBackAgain() {
        val screen = onBot()
        val page = screen.botPager
        val touch = Touch(screen)
        val y = slowDown(touch, 60)
        touch.up(240f, y, afterMs = 50)
        requireNotNull(animator(screen, "dragAnim")).currentPlayTime = 60
        touch.down(240f, 200f)
        touch.up(240f, 200f, afterMs = 30)
        assertTrue(screen.route is ShellRoute.Bot)
        requireNotNull(animator(screen, "dragAnim")).end()
        assertAtRest(page)
    }

    @Test fun aCaughtPageCountsWhereItAlreadyWas() {
        val screen = onBot()
        val page = screen.botPager
        val touch = Touch(screen)
        val y = slowDown(touch, 110)
        touch.up(240f, y, afterMs = 50)
        assertTrue(screen.route is ShellRoute.Bot)
        val spring = requireNotNull(animator(screen, "dragAnim"))
        spring.currentPlayTime = spring.duration / 10
        val caught = page.translationY
        assertTrue("caught well down: $caught", caught > 60f)
        // A new slow drag shorter than the threshold by itself, but the page ends up past it.
        val more = slowDown(touch, 70)
        assertTrue("shown past the threshold: ${page.translationY}", page.translationY > 120f)
        touch.up(240f, more, afterMs = 50)
        assertTrue("finishes from where the page is", screen.route is ShellRoute.Overview)
    }

    @Test fun flingingBackUpSpringsBack() {
        val screen = onBot()
        val page = screen.botPager
        val touch = Touch(screen)
        slowDown(touch, 200)
        touch.move(240f, 300f, afterMs = 10)
        touch.move(240f, 250f, afterMs = 10)
        touch.up(240f, 230f, afterMs = 10)
        assertTrue("an upward flick keeps the bot page", screen.route is ShellRoute.Bot)
        idle(400)
        assertAtRest(page)
    }

    @Test fun goingToTheBackgroundMidDragPutsThePageBack() {
        val screen = onBot()
        val page = screen.botPager
        val touch = Touch(screen)
        slowDown(touch, 100)
        assertTrue(page.translationY > 50f)
        screen.setForeground(false)
        assertAtRest(page)
        assertTrue(screen.route is ShellRoute.Bot)
    }

    @Test fun systemBackStillFadesWithoutMovingThePage() {
        val screen = onBot()
        val page = screen.botPager
        screen.handleBack()
        val fade = requireNotNull(animator(screen, "transition"))
        fade.currentPlayTime = fade.duration / 2
        assertEquals(0f, page.translationY, 0f)
        fade.end()
        assertAtRest(page)
    }
}
