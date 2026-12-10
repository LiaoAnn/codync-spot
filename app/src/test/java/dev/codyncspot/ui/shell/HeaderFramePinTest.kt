package dev.codyncspot.ui.shell

import android.view.View
import android.view.ViewTreeObserver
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

/**
 * #77: the fixed heading is pinned in every frame of a swipe, not only where it comes to rest.
 *
 * On the device a heading that sits inside the scrolling pager and is pushed back with its own translationX lags a
 * frame: the pages move with the pager's display list, which a scroll from an animator re-records only on the next
 * frame, while the heading's translation applies at once. Robolectric draws in software (no display list reuse), so
 * the test pins what makes that impossible: in every sampled frame (each pre-draw and each step) the heading is the
 * same view at the same place on screen, and neither it nor any view above it scrolls or moves while paging.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HeaderFramePinTest {
    private fun shown(): SpotScreenView {
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(SpotFixtures.twoHosts)
        host(presentation.screen)
        presentation.screen.applyBurnIn(0, 0)
        idle(60)
        return presentation.screen
    }

    /** One frame as the screen would compose it: the heading, its place, and every scroll/translation above it. */
    private data class Frame(val view: View?, val place: List<Int>, val motion: List<Float>)

    private class Sampler(private val screen: SpotScreenView, val pager: SwipePager) {
        val frames = mutableListOf<Pair<String, Frame>>()
        private var moment = "start"
        private val listener = ViewTreeObserver.OnPreDrawListener {
            sample("$moment/pre-draw")
            true
        }

        init {
            screen.viewTreeObserver.addOnPreDrawListener(listener)
        }

        fun at(moment: String) {
            this.moment = moment
            sample(moment)
        }

        fun stop() {
            screen.viewTreeObserver.removeOnPreDrawListener(listener)
        }

        private fun sample(moment: String) {
            val heading = pager.shownChrome
            val place = heading?.let { IntArray(2).also { a -> it.getLocationOnScreen(a) }.toList() }.orEmpty()
            val motion = mutableListOf<Float>()
            var node: View? = heading
            // Up to the pager: its own transforms belong to whole-page transitions, never to paging.
            while (node != null && node !== pager) {
                motion += listOf(node.scrollX.toFloat(), node.translationX, node.translationY)
                node = node.parent as? View
            }
            if (node === pager) motion += listOf(pager.scrollX.toFloat(), pager.translationX)
            frames += moment to Frame(heading, place, motion)
            // The pages themselves do move with the finger (not only a scroll value).
            for (page in pager.livePages) {
                val index = (0 until (pager.adapter?.count ?: 0)).first { pager.pageAt(it) === page }
                assertEquals("page $index at $moment", index * pager.width - pager.pageScroll, page.view.left)
            }
        }
    }

    private fun assertPinned(sampler: Sampler) {
        sampler.stop()
        val frames = sampler.frames
        // A sample after every 16 ms frame step (animation callbacks, layout and draw ran), plus every pre-draw.
        assertTrue("sampled frames: ${frames.size}", frames.size >= 25)
        val first = frames.first().second
        assertTrue(first.view != null)
        for ((moment, frame) in frames) {
            assertTrue("same heading at $moment", frame.view === first.view)
            assertEquals("heading place at $moment", first.place, frame.place)
            assertEquals("nothing above the heading moves at $moment", first.motion, frame.motion)
        }
    }

    /** A real finger: MOVEs 16 ms apart with a frame (layout and draw) after each, then release and settle frames. */
    @Suppress("LongParameterList") // A gesture builder: named arguments with defaults read best here.
    private fun drag(
        screen: SpotScreenView,
        sampler: Sampler,
        from: Float,
        to: Float,
        moves: Int = 10,
        frameMs: Long = 16,
    ) {
        val touch = Touch(screen)
        touch.down(from, 240f)
        sampler.at("down")
        for (i in 1..moves) {
            touch.move(from + (to - from) * i / moves, 240f, afterMs = 0)
            idle(frameMs)
            sampler.at("move $i")
        }
        touch.up(to, 240f, afterMs = 0)
        sampler.at("release")
        // Each settle frame as the animator produces it (Robolectric may otherwise run it in one looper step).
        val settle = SwipePager::class.java.getDeclaredField("settle").let {
            it.isAccessible = true
            it.get(sampler.pager) as? android.animation.ValueAnimator
        }
        if (settle != null) {
            for (step in 1..8) {
                settle.currentPlayTime = settle.duration * step / 8
                sampler.at("settle step $step")
            }
        }
        repeat(20) {
            idle(16)
            sampler.at("settle frame $it")
        }
    }

    @Test fun overviewHeadingIsPinnedInEveryFrameBothWays() {
        val screen = shown()
        val pager = screen.overviewPager
        val next = Sampler(screen, pager)
        drag(screen, next, 380f, 140f)
        assertEquals(1, pager.currentIndex)
        assertPinned(next)
        val back = Sampler(screen, pager)
        drag(screen, back, 100f, 340f)
        assertEquals(0, pager.currentIndex)
        assertPinned(back)
    }

    @Test fun overviewHeadingIsPinnedThroughAFlingAndASpringBack() {
        val screen = shown()
        val pager = screen.overviewPager
        val fling = Sampler(screen, pager)
        drag(screen, fling, 380f, 300f, moves = 4, frameMs = 8) // a quick flick; pinned whichever page it lands on
        assertPinned(fling)
        val spring = Sampler(screen, pager)
        val before = pager.currentIndex
        drag(screen, spring, 260f, 200f, moves = 6, frameMs = 40)
        assertEquals("a slow short drag springs back", before, pager.currentIndex)
        assertPinned(spring)
    }

    @Test fun botPageHeadingOfOneComputerIsPinnedInEveryFrameBothWays() {
        val screen = shown()
        val bots = screen.selection.bots
        val index = (0 until bots.size - 2).first {
            bots[it].host.host.id == bots[it + 1].host.host.id && bots[it].host.host.id == bots[it + 2].host.host.id
        }
        screen.openBot(bots[index + 1].key)
        idle(400)
        val pager = screen.botPager
        val next = Sampler(screen, pager)
        drag(screen, next, 380f, 140f)
        assertEquals(index + 2, pager.currentIndex)
        assertPinned(next)
        val back = Sampler(screen, pager)
        drag(screen, back, 100f, 340f)
        assertEquals(index + 1, pager.currentIndex)
        assertPinned(back)
        val fling = Sampler(screen, pager)
        drag(screen, fling, 100f, 180f, moves = 4, frameMs = 8) // a quick flick; pinned whichever page it lands on
        assertPinned(fling)
    }
}
