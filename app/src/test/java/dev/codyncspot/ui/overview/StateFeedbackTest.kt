package dev.codyncspot.ui.overview

import android.app.Activity
import android.content.Context
import android.graphics.Paint
import android.view.View
import android.widget.FrameLayout
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostHealthSummary
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.OverviewBotItem
import dev.codyncspot.model.OverviewGridPage
import dev.codyncspot.ui.avatar.BotDotView
import dev.codyncspot.ui.bot.BotPageView
import dev.codyncspot.ui.common.BotDotFactory
import dev.codyncspot.ui.common.BotDotIndicator
import dev.codyncspot.ui.common.Placeholders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
class StateFeedbackTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val clock = Clock { SpotFixtures.NOW }

    private class SpyDot(context: Context) : BotDotIndicator {
        override val view = BotDotView(context)
        var resets = 0
        var active = false
        override fun bind(dot: BotDot?) = view.bind(dot)
        override fun setAnimating(on: Boolean) {
            active = on
            view.setAnimating(on)
        }
        override fun resetAnimation() {
            resets++
            view.resetAnimation()
        }
    }

    @Test fun overviewForwardsGateAndResetsOnlyWhenFullBotKeyChanges() {
        val dots = mutableListOf<SpyDot>()
        val page = OverviewPageView(
            context,
            Placeholders.avatars,
            BotDotFactory { SpyDot(it).also(dots::add) },
            Placeholders.statusLabels,
            clock,
        )
        val bot = SpotFixtures.mineBots[0].copy(dot = null)
        fun bind(link: HostLink = HostLink.Connected, host: dev.codyncspot.model.HostRef = SpotFixtures.mine) {
            val item = bot.copy(key = bot.key.copy(host = host.id))
            val snapshot = SpotFixtures.host(host, listOf(item), link)
            page.bind(
                OverviewGridPage(HostFilter.All, listOf(OverviewBotItem(item, snapshot), null, null, null)),
                HostHealthSummary(listOf(snapshot)),
            )
        }
        bind()
        assertEquals(1, dots.single().resets)
        page.setActive(true)
        assertTrue(dots.single().active)
        bind()
        assertEquals(1, dots.single().resets)
        bind(host = SpotFixtures.work)
        assertEquals("same botId on another host is a new identity", 2, dots.single().resets)
        bind(HostLink.Offline, SpotFixtures.work)
        assertFalse(dots.single().active)
        page.setActive(false)
        assertFalse(dots.single().active)
    }

    @Test fun botPageForwardsGateAndKeepsNameStillWhenDotClears() {
        val dot = SpyDot(context)
        val page = BotPageView(context, Placeholders.avatars, BotDotFactory { dot }, Placeholders.statusLabels, clock)
        val bot = SpotFixtures.mineBots[0].copy(dot = null)
        val host = SpotFixtures.host(SpotFixtures.mine, listOf(bot))
        page.bind(bot, host)
        assertEquals(1, dot.resets)
        page.setActive(true)
        assertTrue(dot.active)
        layout(page)
        val x = page.nameView.left
        page.bind(bot.copy(dot = BotDot.NEEDS_YOU), host)
        layout(page)
        assertEquals(x, page.nameView.left)
        page.bind(bot, host)
        layout(page)
        assertEquals(x, page.nameView.left)
        page.bind(bot.copy(key = bot.key.copy(host = SpotFixtures.work.id)), host.copy(host = SpotFixtures.work))
        assertEquals(2, dot.resets)
        page.setActive(false)
        assertFalse(dot.active)
    }

    @Test fun dotInitiallyReservesSpaceAndTrueChangeFadesWithoutMovingPageAlpha() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val dot = BotDotView(controller.get())
        val root = FrameLayout(controller.get())
        root.addView(dot, FrameLayout.LayoutParams(16, 16))
        controller.get().setContentView(root)
        ReflectionHelpers.setField(
            ReflectionHelpers.getField<Any>(dot, "mAttachInfo"),
            "mWindowVisibility",
            View.VISIBLE,
        )
        controller.get().window.decorView.dispatchWindowVisibilityChanged(View.VISIBLE)
        layout(root)
        dot.bind(null)
        assertEquals(View.INVISIBLE, dot.visibility)
        dot.setAnimating(true)
        dot.alpha = 0.7f
        dot.bind(BotDot.NEEDS_YOU)
        val paint = ReflectionHelpers.getField<Paint>(dot, "paint")
        assertTrue("same identity entry begins a fade", paint.alpha < 255)
        assertEquals(0.7f, dot.alpha)
        dot.setAnimating(false)
        assertEquals(255, paint.alpha)
        dot.bind(null)
        assertEquals(View.INVISIBLE, dot.visibility)
        controller.pause().stop().destroy()
    }

    @Test fun hostHealthChangesImmediatelyAndCachedSlotsStayPut() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val page = OverviewPageView(
            controller.get(),
            Placeholders.avatars,
            Placeholders.dots,
            Placeholders.statusLabels,
            clock,
        )
        attach(controller.get(), page)
        val bot = SpotFixtures.mineBots[0]
        fun bind(link: HostLink, seen: Long = SpotFixtures.NOW) {
            val host = SpotFixtures.host(SpotFixtures.mine, listOf(bot), link, lastSeenMillis = seen)
            page.bind(
                OverviewGridPage(HostFilter.All, listOf(OverviewBotItem(bot, host), null, null, null)),
                HostHealthSummary(listOf(host)),
            )
            layout(page)
        }
        bind(HostLink.Connected)
        page.setActive(true)
        val top = page.cells[0].top
        bind(HostLink.Offline)
        assertEquals(top, page.cells[0].top)
        assertEquals(null, page.header.findViewWithTag<android.view.View>("host-warning"))
        assertEquals(null, page.notice.parent)
        bind(HostLink.Offline, SpotFixtures.NOW - 1000)
        assertEquals(null, page.header.findViewWithTag<android.view.View>("host-warning"))
        assertEquals(top, page.cells[0].top)
        bind(HostLink.Connecting)
        assertEquals(null, page.header.findViewWithTag<android.view.View>("host-warning"))
        assertTrue(page.cells[0].contentDescription.toString().contains("正在讀取電腦"))
        assertEquals(top, page.cells[0].top)
        page.setActive(false)
        assertEquals(null, page.notice.parent)
        controller.pause().stop().destroy()
    }

    @Test fun dotRebindReversalScaleZeroAndHiddenDoNotReplay() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val dot = BotDotView(controller.get())
        attach(controller.get(), dot)
        dot.bind(null)
        dot.setAnimating(true)
        dot.bind(BotDot.NEEDS_YOU)
        val entering = dot.feedback.animator
        assertNotNull(entering)
        entering!!.currentPlayTime = 50L
        val paint = ReflectionHelpers.getField<Paint>(dot, "paint")
        val opacity = paint.alpha
        dot.bind(BotDot.NEEDS_YOU)
        assertSame("equal bind retains the existing animation", entering, dot.feedback.animator)
        assertEquals(opacity, paint.alpha)
        dot.bind(null)
        assertEquals(opacity, paint.alpha)
        dot.bind(BotDot.NEEDS_YOU)
        assertEquals(opacity, paint.alpha)
        android.provider.Settings.Global.putFloat(
            controller.get().contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            0f,
        )
        org.robolectric.Shadows.shadowOf(controller.get().mainLooper).idle()
        assertFalse(dot.feedback.running)
        assertEquals(255, paint.alpha)
        dot.bind(null)
        assertEquals(View.INVISIBLE, dot.visibility)
        android.provider.Settings.Global.putFloat(
            controller.get().contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        org.robolectric.Shadows.shadowOf(controller.get().mainLooper).idle()
        dot.bind(BotDot.NEEDS_YOU)
        dot.visibility = View.INVISIBLE
        assertFalse(dot.feedback.running)
        assertEquals(View.INVISIBLE, dot.visibility)
        dot.visibility = View.VISIBLE
        assertFalse("becoming visible does not replay", dot.feedback.running)
        dot.resetAnimation()
        dot.bind(null)
        assertFalse(dot.feedback.running)
        controller.pause().stop().destroy()
    }

    @Test fun noticeRetargetsPresenceAndIdentityAndBotPageOwnsAccessibility() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val notice = dev.codyncspot.ui.common.StateNoticeView(controller.get())
        attach(controller.get(), notice)
        notice.show("a", "offline", "離線")
        layout(notice)
        notice.setAnimating(true)
        notice.show("a", "ready", null)
        assertTrue(notice.feedback.running)
        notice.show("a", "ready", "沒有 bot")
        assertEquals(View.VISIBLE, notice.visibility)
        assertEquals(1f, notice.alpha)
        assertFalse(notice.feedback.running)
        notice.show("a", "offline", null)
        assertTrue(notice.feedback.running)
        notice.show("b", "ready", "新電腦提示")
        assertEquals(1f, notice.alpha)
        assertFalse(notice.feedback.running)
        val page = BotPageView(
            controller.get(),
            Placeholders.avatars,
            Placeholders.dots,
            Placeholders.statusLabels,
            clock,
        )
        val host = SpotFixtures.host(SpotFixtures.mine, SpotFixtures.mineBots, HostLink.Offline)
        page.bind(host.bots[0], host)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, page.header.importantForAccessibility)
        controller.pause().stop().destroy()
    }

    @Test fun noticeCancellationScaleZeroAndDetachSettleLatestState() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val notice = dev.codyncspot.ui.common.StateNoticeView(controller.get())
        attach(controller.get(), notice)
        notice.show("a", "ready", "就緒")
        layout(notice)
        notice.setAnimating(true)
        notice.show("a", "offline", "離線")
        assertTrue(notice.feedback.running)
        notice.setAnimating(false)
        assertEquals(1f, notice.alpha)
        assertFalse(notice.feedback.running)
        notice.setAnimating(true)
        notice.show("a", "ready", null)
        android.provider.Settings.Global.putFloat(
            controller.get().contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            0f,
        )
        org.robolectric.Shadows.shadowOf(controller.get().mainLooper).idle()
        assertFalse(notice.feedback.running)
        assertEquals(View.INVISIBLE, notice.visibility)
        android.provider.Settings.Global.putFloat(
            controller.get().contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        notice.show("a", "offline", "離線")
        controller.get().setContentView(FrameLayout(controller.get()))
        assertFalse(notice.feedback.running)
        assertEquals(1f, notice.alpha)
        controller.pause().stop().destroy()
    }

    private fun attach(activity: Activity, view: View) {
        activity.setContentView(view)
        ReflectionHelpers.setField(
            ReflectionHelpers.getField<Any>(view, "mAttachInfo"),
            "mWindowVisibility",
            View.VISIBLE,
        )
        activity.window.decorView.dispatchWindowVisibilityChanged(View.VISIBLE)
        layout(view)
    }

    private fun layout(view: View) {
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        view.measure(spec, spec)
        view.layout(0, 0, 480, 480)
    }
}
