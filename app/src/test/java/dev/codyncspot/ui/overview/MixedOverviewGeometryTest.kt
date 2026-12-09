package dev.codyncspot.ui.overview

import android.content.Context
import android.graphics.Rect
import android.view.View
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostHealthSummary
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.OverviewBotItem
import dev.codyncspot.model.OverviewGridPage
import dev.codyncspot.ui.common.BotAvatar
import dev.codyncspot.ui.common.BotAvatarFactory
import dev.codyncspot.ui.common.Placeholders
import org.junit.After
import org.junit.Assert.assertEquals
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
class MixedOverviewGeometryTest {
    @After fun restore() = RuntimeEnvironment.setFontScale(1f)
    private class Avatar(context: Context) : View(context), BotAvatar {
        override val view: View get() = this
        var moving = false
        override fun bind(bot: BotSummary) = Unit
        override fun setAnimating(on: Boolean) { moving = on }
        override fun setSizePx(px: Int) = Unit
    }
    private fun page() = OverviewPageView(
        RuntimeEnvironment.getApplication(),
        BotAvatarFactory { Avatar(it) },
        Placeholders.dots,
        Placeholders.statusLabels,
        Clock { SpotFixtures.NOW },
    )
    private fun View.layoutRound() {
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        measure(spec, spec)
        layout(0, 0, 480, 480)
    }

    @Test fun everyMixedCountUsesSameSlotsAtBothFontsAndNineShifts() {
        val hosts = SpotFixtures.twoHosts.hosts
        val items = listOf(
            OverviewBotItem(hosts[0].bots[0], hosts[0]),
            OverviewBotItem(hosts[1].bots[0], hosts[1]),
            OverviewBotItem(hosts[0].bots[1], hosts[0]),
            OverviewBotItem(hosts[1].bots[1], hosts[1]),
        )
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for ((dx, dy) in listOf(-4, 0, 4).flatMap { x -> listOf(-4, 0, 4).map { x to it } }) {
                val view = page()
                view.setRoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
                checkCounts(view, items, HostHealthSummary(hosts))
            }
        }
    }

    private fun checkCounts(view: OverviewPageView, items: List<OverviewBotItem>, health: HostHealthSummary) {
        var expected: List<Rect>? = null
        for (n in 4 downTo 1) {
            view.bind(OverviewGridPage(HostFilter.All, items.take(n) + List(4 - n) { null }), health)
            view.layoutRound()
            val boxes = view.cells.map { Rect(it.left, it.top, it.right, it.bottom) }
            if (expected == null) expected = boxes
            assertEquals("count $n", expected.take(n), boxes)
            assertEquals(0f, view.translationX)
            assertEquals(0f, view.translationY)
        }
    }

    @Test fun sameMemberIdsResolveWithinEachGroupsOwnHost() {
        val a = SpotFixtures.mine
        val b = SpotFixtures.work
        val ga = SpotFixtures.bot(a, "group", "Mia", members = listOf("member"))
        val gb = SpotFixtures.bot(b, "group", "Kai", members = listOf("member"))
        val ha = SpotFixtures.host(a, listOf(ga, SpotFixtures.bot(a, "member", "Ann")))
        val hb = SpotFixtures.host(b, listOf(gb, SpotFixtures.bot(b, "member", "Lee")))
        val requests = mutableListOf<dev.codyncspot.model.BotKey>()
        val components = dev.codyncspot.ui.avatar.AvatarComponents(
            Clock { SpotFixtures.NOW },
            dev.codyncspot.ui.avatar.MemberResolver { key ->
                requests += key
                listOf(ha, hb).find { it.host.id == key.host }?.bots?.find { it.key == key }
            },
        )
        val view = OverviewPageView(
            RuntimeEnvironment.getApplication(),
            components.avatars,
            components.dots,
            components.statusLabels,
            Clock { SpotFixtures.NOW },
        )
        view.bind(
            OverviewGridPage(
                HostFilter.All,
                listOf(
                    OverviewBotItem(ga, ha),
                    OverviewBotItem(gb, hb),
                    null,
                    null,
                ),
            ),
            HostHealthSummary(listOf(ha, hb)),
        )
        assertEquals(
            listOf(dev.codyncspot.model.BotKey(a.id, "member"), dev.codyncspot.model.BotKey(b.id, "member")),
            requests,
        )
        assertEquals(
            listOf(1, 1),
            view.cells.map { (it.avatar as dev.codyncspot.ui.avatar.BotAvatarView).resolvedMemberCount },
        )
    }

    @Test fun freshnessGatesEachAvatarAndRecoversIndependently() {
        val fresh = SpotFixtures.twoHosts.hosts[0]
        val old = SpotFixtures.twoHosts.hosts[1].copy(link = HostLink.Offline)
        val view = page()
        fun bind(link: HostLink, ready: Boolean) {
            val host = old.copy(link = link, rosterReady = ready)
            view.bind(
                OverviewGridPage(
                    HostFilter.All,
                    listOf(
                        OverviewBotItem(fresh.bots[0], fresh),
                        OverviewBotItem(host.bots[0], host),
                        null,
                        null,
                    ),
                ),
                HostHealthSummary(listOf(fresh, host)),
            )
        }
        bind(HostLink.Offline, true)
        view.setActive(true)
        assertEquals(listOf(true, false), view.cells.map { (it.avatar as Avatar).moving })
        bind(HostLink.Connected, false)
        assertEquals(listOf(true, false), view.cells.map { (it.avatar as Avatar).moving })
        assertTrue(view.cells[1].contentDescription.toString().contains("正在讀取"))
        bind(HostLink.Connected, true)
        assertEquals(listOf(true, true), view.cells.map { (it.avatar as Avatar).moving })
        view.setActive(false)
        assertEquals(listOf(false, false), view.cells.map { (it.avatar as Avatar).moving })
    }
}
