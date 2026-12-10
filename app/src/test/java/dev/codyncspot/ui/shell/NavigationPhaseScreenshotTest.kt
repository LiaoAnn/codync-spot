package dev.codyncspot.ui.shell

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.view.View
import dev.codyncspot.RoundShot
import dev.codyncspot.SpotPresentation
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.bot.BotPageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File

/** Real touch streams, actual factories and transformed geometry. No test changes production opacity. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationPhaseScreenshotTest {
    private var capturePrefix = "normal"

    private fun shown(state: SpotState = SpotFixtures.twoHosts, scale: Float = 1f, shift: Int = 0): SpotScreenView {
        RuntimeEnvironment.setFontScale(scale)
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(state)
        host(presentation.screen)
        presentation.screen.applyBurnIn(shift, -shift)
        idle(60)
        presentation.screen.openBot(SpotFixtures.mineBots.first().key)
        idle(400)
        assertEquals(SpotFixtures.mineBots.first().key, (presentation.screen.route as ShellRoute.Bot).key)
        return presentation.screen
    }

    private fun animation(screen: SpotScreenView, name: String): ValueAnimator =
        SpotScreenView::class.java.getDeclaredField(name).let {
            it.isAccessible = true
            requireNotNull(it.get(screen) as? ValueAnimator)
        }

    private fun bounds(view: View): RectF {
        val rect = RectF(0f, 0f, view.width.toFloat(), view.height.toFloat())
        var child = view
        while (child.parent is View) {
            child.matrix.mapRect(rect)
            rect.offset(child.left.toFloat(), child.top.toFloat())
            child = child.parent as View
            rect.offset(-child.scrollX.toFloat(), -child.scrollY.toFloat())
        }
        return rect
    }

    private var collisions = 0
    private val failures = mutableListOf<String>()

    /** Capture before checking, retaining even the RED's bad frames and geometry. */
    private fun frame(screen: SpotScreenView, name: String) {
        val file = RoundShot.capture(screen, "phase91-$capturePrefix-$name")
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
        val page = screen.botPager.pageAt(screen.botPager.currentIndex)?.view as? BotPageView
        val indicator = bounds(screen.indicator)
        val label = page?.let { bounds(it.nameView) }
        val avatar = page?.let { bounds(it.avatar.view) }
        val moving = screen.botPager.visibility == View.VISIBLE && screen.botPager.alpha > 0f
        val overlaps = moving && listOfNotNull(label, avatar).any { RectF.intersects(it, indicator) }
        val row = "$name label=$label avatar=$avatar indicator=$indicator dots=${screen.indicator.alpha}" +
            " pageAlpha=${screen.botPager.alpha} offset=${screen.botPager.translationY} overlaps=$overlaps\n"
        File(file.parentFile, "phase91-geometry.txt").appendText(row)
        if (moving) {
            val actual = requireNotNull(page) { "moving bot must use its real page: $row" }
            assertTrue("moving name must be populated", actual.nameView.text.isNotEmpty())
            assertTrue(requireNotNull(label).width() > 0f && label.height() > 0f)
            assertEquals("name never hidden to avoid collision", 1f, actual.nameView.alpha, 0f)
            if (screen.botPager.alpha >= 0.5f) assertNameInk(bitmap, label, row)
        }
        if (overlaps) {
            collisions++
            if (screen.indicator.visibility == View.VISIBLE && screen.indicator.alpha > 0f) failures += row
        }
        // Actual bottom-band pixels verify that alpha is honoured by the composite renderer.
        // Only use clear frames: content crossing the band is intentionally allowed to remain visible.
        if (!overlaps && screen.indicator.visibility == View.VISIBLE) {
            assertIndicatorInk(bitmap, indicator, screen.indicator.alpha, row)
        }
        // A real name remains readable in the exact composite, including the original 80px collision.
        if (name == "spring-drag-80") {
            val box = requireNotNull(label)
            val ink = countInk(bitmap, box, 0x808080)
            assertTrue("name must retain visible pixels: $row", ink > 50)
            assertEquals(1f, requireNotNull(page).nameView.alpha, 0f)
        }
        bitmap.recycle()
    }

    private fun assertIndicatorInk(bitmap: Bitmap, indicator: RectF, alpha: Float, row: String) {
        val ink = countInk(bitmap, indicator, 0x303030)
        if (alpha == 0f) assertEquals("hidden dots leave no ink: $row", 0, ink)
        if (alpha == 1f) assertTrue("restored dots have ink: $row", ink > 50)
    }

    private fun assertHostOrder(screen: SpotScreenView, reversed: Boolean) {
        val ids = SpotFixtures.twoHosts.hosts.map { it.host.id }
        assertEquals(if (reversed) ids.reversed() else ids, screen.selection.projection.health.hosts.map { it.host.id })
    }

    private fun countInk(bitmap: Bitmap, box: RectF, threshold: Int): Int {
        var ink = 0
        for (y in box.top.toInt().coerceAtLeast(0) until box.bottom.toInt().coerceAtMost(480)) {
            for (x in box.left.toInt().coerceAtLeast(0) until box.right.toInt().coerceAtMost(480)) {
                if ((bitmap.getPixel(x, y) and 0xffffff) > threshold) ink++
            }
        }
        return ink
    }

    private fun assertNameInk(bitmap: Bitmap, label: RectF, row: String) {
        val corners = listOf(
            label.left to label.top,
            label.right to label.top,
            label.left to label.bottom,
            label.right to label.bottom,
        )
        val inside = corners.all { (x, y) ->
            (x - 240f) * (x - 240f) + (y - 240f) * (y - 240f) < 240f * 240f
        }
        if (inside) assertTrue("visible name must contain ink: $row", countInk(bitmap, label, 0x606060) > 10)
    }

    private fun drag(screen: SpotScreenView, reach: Int, prefix: String): Touch {
        val touch = Touch(screen)
        touch.down(240f, 150f)
        touch.move(240f, 170f, afterMs = 50)
        frame(screen, "$prefix-drag-20")
        for (offset in 30..reach step 10) {
            touch.move(240f, 150f + offset, afterMs = 50)
            frame(screen, "$prefix-drag-$offset")
        }
        return touch
    }

    private fun finishFrames(screen: SpotScreenView, field: String, prefix: String) {
        val running = animation(screen, field)
        for (ms in 0..running.duration step 8) {
            running.currentPlayTime = ms
            frame(screen, "$prefix-$ms")
        }
        running.end()
        frame(screen, "$prefix-end")
        assertEquals(1f, screen.indicator.alpha, 0f)
    }

    @Test fun originalShortDragAndEverySpringFrameAreCollisionFree() {
        val screen = shown()
        val touch = drag(screen, 80, "spring")
        touch.up(240f, 230f, afterMs = 50)
        assertTrue(screen.route is ShellRoute.Bot)
        finishFrames(screen, "dragAnim", "spring-return")
        assertTrue("fixture must cross indicator bounds", collisions > 0)
        assertTrue("visible dots collide:\n${failures.joinToString("")}", failures.isEmpty())
    }

    @Test fun completionNeverRestoresDotsUnderOutgoingContent() {
        val screen = shown()
        val touch = drag(screen, 140, "complete")
        touch.up(240f, 290f, afterMs = 50)
        assertTrue(screen.route is ShellRoute.Overview)
        finishFrames(screen, "transition", "complete-exit")
        assertTrue("fixture must cross indicator bounds", collisions > 0)
        assertTrue("visible dots collide:\n${failures.joinToString("")}", failures.isEmpty())
    }

    @Test fun catchReverseCancelAndCompletionAcrossFontsNamesAndBurnIn() {
        for (scale in listOf(1f, 1.3f)) {
            for (variant in 0..3) {
                val beforeCollisions = collisions
                capturePrefix = "${if (scale == 1f) "normal" else "large"}-matrix$variant"
                val bots = SpotFixtures.mineBots.mapIndexed { index, bot ->
                    if (index != 0) {
                        bot
                    } else {
                        bot.copy(
                            name = if (variant < 2) "助理" else "一個名字非常非常長的研究助理與工作筆記",
                            dot = if (variant % 2 == 0) null else BotDot.NEEDS_YOU,
                        )
                    }
                }
                val state = SpotFixtures.twoHosts.copy(
                    hosts = listOf(
                        SpotFixtures.host(SpotFixtures.mine, bots),
                        SpotFixtures.host(SpotFixtures.work, SpotFixtures.workBots),
                    ),
                )
                val screen = shown(state, scale, if (variant % 2 == 0) -4 else 4)
                val touch = drag(screen, 80, "catch")
                touch.up(240f, 230f, afterMs = 50)
                val spring = animation(screen, "dragAnim")
                spring.currentPlayTime = 16
                frame(screen, "catch-before")
                val caught = screen.botPager.translationY
                touch.down(240f, 200f)
                assertEquals(caught, screen.botPager.translationY, 0f)
                touch.move(240f, 230f, afterMs = 16)
                touch.move(240f, 250f, afterMs = 16)
                frame(screen, "catch-down")
                assertTrue(screen.botPager.translationY >= caught)
                touch.move(240f, 100f, afterMs = 16)
                frame(screen, "catch-reverse")
                // Existing pager semantics clamp this gesture's delta at zero, retaining its caught base.
                assertEquals(caught, screen.botPager.translationY, 1f)
                assertEquals("no dot flash during reversal", 0f, screen.indicator.alpha, 0f)
                touch.cancel(240f, 100f)
                finishFrames(screen, "dragAnim", "catch-cancel")
                val reverse = drag(screen, 60, "reverse")
                reverse.move(240f, 100f, afterMs = 16)
                frame(screen, "reverse-zero")
                assertEquals(0f, screen.botPager.translationY, 0f)
                assertEquals("no dot flash while still held at zero", 0f, screen.indicator.alpha, 0f)
                reverse.cancel(240f, 100f)
                frame(screen, "cancel-rest")
                assertEquals(1f, screen.indicator.alpha, 0f)
                val complete = drag(screen, 140, "complete")
                complete.up(240f, 290f, afterMs = 50)
                assertTrue(screen.route is ShellRoute.Overview)
                finishFrames(screen, "transition", "complete-exit")
                assertTrue("each matrix case actually crosses dots", collisions > beforeCollisions)
                assertTrue(failures.joinToString(""), failures.isEmpty())
                screen.setForeground(false)
            }
        }
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test fun disabledAnimationsAndPendingRouteUpdatesConverge() {
        ReflectionHelpers.setStaticField(ValueAnimator::class.java, "sDurationScale", 0f)
        try {
            val screen = shown()
            val touch = drag(screen, 80, "scale0")
            touch.up(240f, 230f, afterMs = 50)
            frame(screen, "scale0-rest")
            assertEquals(1f, screen.indicator.alpha, 0f)
            val pending = drag(screen, 80, "pending")
            screen.bind(SpotFixtures.twoHosts.copy(hosts = SpotFixtures.twoHosts.hosts.reversed()))
            assertHostOrder(screen, reversed = false)
            frame(screen, "pending-held")
            pending.cancel(240f, 230f)
            idle(60)
            assertHostOrder(screen, reversed = true)
            frame(screen, "pending-rest")
            assertEquals(SpotFixtures.mineBots.first().key, (screen.route as ShellRoute.Bot).key)
            val outgoing = drag(screen, 140, "scale0-complete")
            outgoing.up(240f, 290f, afterMs = 50)
            assertTrue(screen.route is ShellRoute.Overview)
            frame(screen, "scale0-overview")
            assertEquals(1f, screen.indicator.alpha, 0f)
            assertTrue(failures.joinToString(""), failures.isEmpty())
        } finally {
            ReflectionHelpers.setStaticField(ValueAnimator::class.java, "sDurationScale", 1f)
        }
    }

    @Test fun backgroundDuringExitRestoresOnlyAfterOutgoingPageIsGone() {
        val screen = shown()
        val touch = drag(screen, 140, "background")
        touch.up(240f, 290f, afterMs = 50)
        animation(screen, "transition").currentPlayTime = 40
        frame(screen, "background-exit")
        screen.setForeground(false)
        assertEquals(View.GONE, screen.botPager.visibility)
        assertEquals(1f, screen.indicator.alpha, 0f)
        screen.setForeground(true)
        idle(60)
        frame(screen, "background-resume")
        assertTrue(failures.joinToString(""), failures.isEmpty())
    }

    @Test fun dataUpdatesWhileMovingAndUrgentRemovalSettleSafely() {
        val screen = shown()
        val touch = drag(screen, 80, "update")
        screen.bind(SpotFixtures.twoHosts.copy(hosts = SpotFixtures.twoHosts.hosts.reversed()))
        assertHostOrder(screen, reversed = false)
        frame(screen, "update-held")
        touch.up(240f, 230f, afterMs = 50)
        finishFrames(screen, "dragAnim", "update-spring")
        idle(60)
        assertHostOrder(screen, reversed = true)
        assertEquals(SpotFixtures.mineBots.first().key, (screen.route as ShellRoute.Bot).key)
        val complete = drag(screen, 140, "update-complete")
        complete.up(240f, 290f, afterMs = 50)
        animation(screen, "transition").currentPlayTime = 40
        screen.bind(SpotFixtures.twoHosts)
        assertHostOrder(screen, reversed = true)
        frame(screen, "update-exit")
        finishFrames(screen, "transition", "update-finish")
        idle(60)
        assertHostOrder(screen, reversed = false)
        screen.openBot(SpotFixtures.mineBots.first().key)
        idle(400)
        drag(screen, 80, "remove")
        screen.bind(SpotFixtures.unpaired)
        idle(60)
        assertEquals(ShellScreen.Unpaired, screen.overlay.screen)
        assertEquals(0f, screen.botPager.translationY, 0f)
        assertEquals(1f, screen.indicator.alpha, 0f)
        assertTrue(failures.joinToString(""), failures.isEmpty())
    }
}
