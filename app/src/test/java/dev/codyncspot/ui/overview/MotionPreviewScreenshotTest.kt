package dev.codyncspot.ui.overview

import android.animation.ValueAnimator
import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import dev.codyncspot.RoundShot
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostHealthSummary
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSelectorState
import dev.codyncspot.model.OverviewBotItem
import dev.codyncspot.model.OverviewGridPage
import dev.codyncspot.ui.avatar.AvatarComponents
import dev.codyncspot.ui.avatar.BotDotView
import dev.codyncspot.ui.hostselector.HostSelectorView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** Normal-font native Android frames, sampled from production animators at exact play times. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MotionPreviewScreenshotTest {
    @Test fun selectorNeedsYouFramesAndImmediateHostWarningStates() {
        RuntimeEnvironment.setFontScale(1f)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val components = AvatarComponents(Clock { SpotFixtures.NOW })
        val page = OverviewPageView(
            activity.get(),
            components.avatars,
            components.dots,
            components.statusLabels,
            Clock { SpotFixtures.NOW },
        )
        val menu = HostSelectorView(activity.get())
        val root = FrameLayout(activity.get())
        root.addView(page)
        root.addView(menu)
        activity.get().setContentView(root)
        ReflectionHelpers.setField(
            ReflectionHelpers.getField<Any>(root, "mAttachInfo"),
            "mWindowVisibility",
            View.VISIBLE,
        )
        activity.get().window.decorView.dispatchWindowVisibilityChanged(View.VISIBLE)
        var selected: HostFilter = HostFilter.All
        var dot: BotDot? = null
        fun bind(link: HostLink = HostLink.Connected) {
            val bots = SpotFixtures.mineBots.take(4).mapIndexed { i, bot ->
                bot.copy(status = BotStatus.IDLE, dot = if (i == 0) dot else null)
            }
            val host = SpotFixtures.host(SpotFixtures.mine, bots, link)
            page.bind(
                OverviewGridPage(selected, bots.map { OverviewBotItem(it, host) }),
                HostHealthSummary(listOf(host)),
            )
        }
        bind()
        RoundShot.capture(root, "motion-normal-base")
        page.setActive(true)
        val state = HostSelectorState(selected, SpotFixtures.twoHosts.hosts)
        menu.render(state)
        menu.setAnimating(true)
        menu.setOpen(true)
        frames(root, ReflectionHelpers.getField(menu, "fade"), "selector-open")
        menu.onSelected = {
            selected = it
            bind()
            menu.render(state.copy(selected = it))
        }
        menu.rows[1].performClick()
        frames(root, ReflectionHelpers.getField(menu, "fade"), "selector-selected-close")
        captureHostWarnings(root, page, ::bind)
        dot = BotDot.NEEDS_YOU
        bind()
        val indicator = page.cells[0].dotView as BotDotView
        frames(root, indicator.feedback.animator, "needs-you-enter")
        dot = null
        bind()
        frames(root, indicator.feedback.animator, "needs-you-clear")
        activity.pause().stop().destroy()
    }

    private fun captureHostWarnings(root: View, page: OverviewPageView, bind: (HostLink) -> Unit) {
        for ((state, name) in listOf(
            HostLink.Offline to "host-offline",
            HostLink.Connecting to "host-connecting",
            HostLink.Connected to "host-ready",
        )) {
            bind(state)
            val file = RoundShot.capture(root, "motion-normal-$name")
            org.junit.Assert.assertEquals(null, page.notice.parent)
            org.junit.Assert.assertEquals(
                if (state == HostLink.Offline) View.VISIBLE else View.INVISIBLE,
                page.header.warning.visibility,
            )
            checkHeader(root, file, name)
        }
    }

    private fun frames(root: View, animator: ValueAnimator?, name: String) {
        val actual = requireNotNull(animator) { "$name must use the production animator" }
        val hashes = mutableSetOf<Int>()
        for (step in 0..6) {
            actual.currentPlayTime = actual.duration * step / 6
            val file = RoundShot.capture(root, "motion-normal-$name-$step")
            hashes += file.readBytes().contentHashCode()
            if (!name.startsWith("selector")) checkHeader(root, file, "$name/$step")
        }
        assertTrue("$name contains genuinely different rendered intermediate frames", hashes.size >= 3)
        actual.end()
    }

    private fun checkHeader(root: View, file: java.io.File, label: String) {
        val page = (root as android.view.ViewGroup).getChildAt(0) as OverviewPageView
        val header = page.header
        val bitmap = android.graphics.BitmapFactory.decodeFile(file.path)
        var ink = 0
        for (x in 80 until 400) {
            for (y in 20 until 80) {
                if (android.graphics.Color.red(bitmap.getPixel(x, y)) > 120) ink++
            }
        }
        assertTrue("$label fixed header ${header.width}x${header.height} has visible ink", ink > 30)
    }
}
