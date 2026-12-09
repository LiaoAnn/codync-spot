package dev.codyncspot.ui.shell

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import dev.codyncspot.RoundShot
import dev.codyncspot.SpotPresentation
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Actual Android frames; playback advances the real animator's clock, never a mock app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationPreviewScreenshotTest {
    private fun screen(): SpotScreenView {
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(SpotFixtures.twoHosts)
        host(presentation.screen)
        presentation.screen.applyBurnIn(0, 0)
        idle(60)
        return presentation.screen
    }

    private fun animator(view: Any, field: String): ValueAnimator? =
        view.javaClass.getDeclaredField(field).let {
            it.isAccessible = true
            it.get(view) as? ValueAnimator
        }

    private fun frames(screen: SpotScreenView, animator: ValueAnimator?, name: String) {
        requireNotNull(animator)
        val duration = animator.duration
        for (step in 0..6) {
            animator.currentPlayTime = duration * step / 6
            RoundShot.capture(screen, "navigation-normal-$name-$step")
        }
        animator.end()
        RoundShot.capture(screen, "navigation-normal-$name-7")
    }

    @Test fun actualArrowClickSwipeAndRouteTransitionFrames() {
        RuntimeEnvironment.setFontScale(1f)
        val screen = screen()
        RoundShot.capture(screen, "navigation-normal-overview-first")
        val touch = Touch(screen.overviewPager)
        touch.down(440f, 240f)
        touch.up(440f, 240f, 0)
        assertEquals(1, screen.overviewPager.currentIndex)
        frames(screen, animator(screen.overviewPager, "settle"), "arrow-overview")
        screen.openBot(SpotFixtures.mineBots.last().key)
        frames(screen, animator(screen, "transition"), "enter-bot")
        val botTouch = Touch(screen.botPager)
        botTouch.down(440f, 240f)
        botTouch.up(440f, 240f, 0)
        frames(screen, animator(screen.botPager, "settle"), "arrow-cross-host")
        screen.handleBack()
        frames(screen, animator(screen, "transition"), "return-overview")
    }

    @Test fun formalChromePixelsStayFixedDuringHalfSwipe() {
        RuntimeEnvironment.setFontScale(1f)
        val screen = screen()
        val bandHeight = screen.overviewPager.pageAt(0)!!.fixedChrome!!.height
        fun pixels(): IntArray {
            val bitmap = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888)
            screen.draw(Canvas(bitmap))
            return IntArray(480 * bandHeight).also { bitmap.getPixels(it, 0, 480, 0, 0, 480, bandHeight) }
        }
        val before = pixels()
        assertTrue(before.any { android.graphics.Color.red(it) > 100 })
        val touch = Touch(screen.overviewPager)
        touch.swipe(380f, 240f, 140f, 240f, durationMs = 300, release = false)
        RoundShot.capture(screen, "navigation-normal-half-swipe-fixed-header")
        assertTrue(before.contentEquals(pixels()))
        touch.cancel(140f, 240f)
    }

    @Test fun formalTextAndTargetsRemainInsideAllBurnInPoses() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            val screen = screen()
            screen.openBot(SpotFixtures.workBots.first().key)
            animator(screen, "transition")?.end()
            for ((dx, dy) in listOf(-4, 0, 4).flatMap { x -> listOf(-4, 0, 4).map { y -> x to y } }) {
                checkPose(screen, scale, dx, dy)
            }
        }
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun checkPose(screen: SpotScreenView, scale: Float, dx: Int, dy: Int) {
        screen.applyBurnIn(dx, dy)
        idle(60)
        RoundShot.capture(screen, "navigation-font-$scale-offset-$dx-$dy")
        val page = screen.botPager.pageAt(screen.botPager.currentIndex)!!
        val texts = descendants(page.view) + descendants(page.fixedChrome!!)
        val shown = texts.filterIsInstance<TextView>().filter {
            it.visibility == View.VISIBLE && it.text.isNotEmpty()
        }
        assertTrue(shown.size >= 2)
        for (text in shown) {
            val at = IntArray(2).also { text.getLocationOnScreen(it) }
            assertInsideCircle(text.text.toString(), at[0], at[1], at[0] + text.width, at[1] + text.height)
        }
        for (left in listOf(8 + dx, 408 + dx)) {
            assertInsideCircle("arrow target", left, 208 + dy, left + 64, 272 + dy)
        }
    }

    private fun descendants(view: View): List<View> = listOf(view) + if (view is ViewGroup) {
        (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) }
    } else {
        emptyList()
    }
}
