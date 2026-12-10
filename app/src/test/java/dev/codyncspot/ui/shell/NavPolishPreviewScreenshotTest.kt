package dev.codyncspot.ui.shell

import android.animation.ValueAnimator
import dev.codyncspot.RoundShot
import dev.codyncspot.SpotPresentation
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #72/#73 owner previews at the normal font: actual frames of the real shell, advancing the real animators' clocks.
 * Paging keeps the heading still (or crossfades it across computers); a downward drag moves the bot page with the
 * finger, then finishes or springs back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavPolishPreviewScreenshotTest {
    private fun screen(): SpotScreenView {
        RuntimeEnvironment.setFontScale(1f)
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(SpotFixtures.twoHosts)
        host(presentation.screen)
        presentation.screen.applyBurnIn(0, 0)
        idle(60)
        return presentation.screen
    }

    private fun field(owner: Any, name: String): ValueAnimator? =
        owner.javaClass.getDeclaredField(name).let {
            it.isAccessible = true
            it.get(owner) as? ValueAnimator
        }

    private fun chromeFade(pager: SwipePager): ValueAnimator? = field(field2(pager, "chrome"), "fade")

    private fun field2(owner: Any, name: String): Any =
        owner.javaClass.getDeclaredField(name).let {
            it.isAccessible = true
            it.get(owner)!!
        }

    private fun frames(screen: SpotScreenView, animator: ValueAnimator?, name: String, steps: Int = 3) {
        val running = requireNotNull(animator)
        for (step in 0..steps) {
            running.currentPlayTime = running.duration * step / steps
            RoundShot.capture(screen, "navpolish-normal-$name-$step")
        }
        running.end()
    }

    private fun swipe(screen: SpotScreenView, pager: SwipePager, name: String) {
        val touch = Touch(screen)
        touch.down(380f, 240f)
        touch.move(320f, 240f, afterMs = 40)
        RoundShot.capture(screen, "navpolish-normal-$name-drag-1")
        touch.move(200f, 240f, afterMs = 80)
        RoundShot.capture(screen, "navpolish-normal-$name-drag-2")
        touch.up(200f, 240f, afterMs = 0)
        frames(screen, field(pager, "settle"), "$name-settle")
    }

    @Test fun pagingKeepsTheHeadingStill() {
        val screen = screen()
        RoundShot.capture(screen, "navpolish-normal-overview-start")
        swipe(screen, screen.overviewPager, "overview")
        RoundShot.capture(screen, "navpolish-normal-overview-end")
        val bots = screen.selection.bots
        val same = (0 until bots.size - 1).first { bots[it].host.host.id == bots[it + 1].host.host.id }
        screen.openBot(bots[same].key)
        idle(400)
        RoundShot.capture(screen, "navpolish-normal-samehost-start")
        swipe(screen, screen.botPager, "samehost")
        RoundShot.capture(screen, "navpolish-normal-samehost-end")
    }

    @Test fun anotherComputerCrossfadesTheHeadingInPlace() {
        val screen = screen()
        val bots = screen.selection.bots
        val cross = (0 until bots.size - 1).first { bots[it].host.host.id != bots[it + 1].host.host.id }
        screen.openBot(bots[cross].key)
        idle(400)
        RoundShot.capture(screen, "navpolish-normal-crosshost-start")
        val touch = Touch(screen)
        touch.down(380f, 240f)
        touch.move(200f, 240f, afterMs = 80)
        touch.up(200f, 240f, afterMs = 0)
        field(screen.botPager, "settle")?.end()
        frames(screen, chromeFade(screen.botPager), "crosshost-fade")
        RoundShot.capture(screen, "navpolish-normal-crosshost-end")
    }

    private fun dragDown(screen: SpotScreenView, name: String, to: List<Float>): Touch {
        val touch = Touch(screen)
        touch.down(240f, 150f)
        touch.move(240f, 170f, afterMs = 50)
        to.forEachIndexed { i, y ->
            var at = if (i == 0) 170f else to[i - 1]
            while (at < y) {
                at = minOf(y, at + 10f)
                touch.move(240f, at, afterMs = 50)
            }
            RoundShot.capture(screen, "navpolish-normal-$name-drag-${i + 1}")
        }
        return touch
    }

    @Test fun aDownwardDragFollowsTheFingerThenFinishes() {
        val screen = screen()
        screen.openBot(SpotFixtures.mineBots.first().key)
        idle(400)
        RoundShot.capture(screen, "navpolish-normal-dragback-start")
        val touch = dragDown(screen, "dragback", listOf(210f, 270f, 330f))
        touch.up(240f, 330f, afterMs = 50)
        assertTrue(screen.route is ShellRoute.Overview)
        frames(screen, field(screen, "transition"), "dragback-exit")
        RoundShot.capture(screen, "navpolish-normal-dragback-end")
    }

    @Test fun aShortDragSpringsBack() {
        val screen = screen()
        screen.openBot(SpotFixtures.mineBots.first().key)
        idle(400)
        val touch = dragDown(screen, "springback", listOf(200f, 230f))
        touch.up(240f, 230f, afterMs = 50)
        assertTrue(screen.route is ShellRoute.Bot)
        frames(screen, field(screen, "dragAnim"), "springback-return")
        RoundShot.capture(screen, "navpolish-normal-springback-end")
    }
}
