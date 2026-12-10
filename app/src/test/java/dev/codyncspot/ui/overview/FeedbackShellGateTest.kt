package dev.codyncspot.ui.overview

import android.animation.ValueAnimator
import android.app.Activity
import android.view.View
import dev.codyncspot.SpotPresentation
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import dev.codyncspot.ui.avatar.BotDotView
import dev.codyncspot.ui.bot.BotPageView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** The real shell, production adapters and real dots, rather than only a page's isolated gate. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
class FeedbackShellGateTest {
    @Test fun foregroundOverlayAndBotRouteReachActualDot() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val presentation = SpotPresentation(controller.get(), Clock { SpotFixtures.NOW })
        val screen = presentation.screen
        val bot = SpotFixtures.mineBots[0].copy(status = BotStatus.IDLE, dot = null)
        fun bind(dot: BotDot?) {
            val host = SpotFixtures.host(SpotFixtures.mine, listOf(bot.copy(dot = dot)))
            presentation.bind(SpotFixtures.twoHosts.copy(hosts = listOf(host)))
            layout(screen)
        }
        bind(null)
        controller.get().setContentView(screen)
        ReflectionHelpers.setField(
            ReflectionHelpers.getField<Any>(screen, "mAttachInfo"),
            "mWindowVisibility",
            View.VISIBLE,
        )
        controller.get().window.decorView.dispatchWindowVisibilityChanged(View.VISIBLE)
        screen.setForeground(true)
        layout(screen)
        val overview = screen.overviewPager.pageAt(0)!!.view as OverviewPageView
        val indicator = overview.cells[0].dotView as BotDotView
        bind(BotDot.NEEDS_YOU)
        assertTrue("production adapter forwards active", indicator.feedback.running)
        screen.setForeground(false)
        assertFalse("foreground gate cancels", indicator.feedback.running)
        screen.setForeground(true)
        assertFalse("resume never replays", indicator.feedback.running)
        bind(null)
        indicator.feedback.animator?.currentPlayTime = 40L
        bind(BotDot.NEEDS_YOU)
        assertTrue(indicator.feedback.running)
        overview.onHostSelectorRequested(null)
        assertFalse("selector overlay closes dot gate", indicator.feedback.running)
        screen.selector.onForgetRequested(SpotFixtures.mine.id)
        assertFalse("forget overlay closes dot gate", indicator.feedback.running)
        screen.handleBack()
        screen.openBot(bot.key)
        ReflectionHelpers.getField<ValueAnimator?>(screen, "transition")?.end()
        layout(screen)
        val page = screen.botPager.pageAt(0)!!.view as BotPageView
        val botDot = page.dot.view as BotDotView
        bind(null)
        botDot.feedback.animator?.currentPlayTime = 40L
        bind(BotDot.NEEDS_YOU)
        assertTrue("bot adapter forwards active", botDot.feedback.running)
        screen.visibility = View.INVISIBLE
        assertFalse("ancestor hidden stops actual dot", botDot.feedback.running)
        controller.pause().stop().destroy()
    }

    private fun layout(view: View) {
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        view.measure(spec, spec)
        view.layout(0, 0, 480, 480)
    }
}
