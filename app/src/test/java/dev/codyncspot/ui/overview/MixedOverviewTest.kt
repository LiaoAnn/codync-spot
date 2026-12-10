package dev.codyncspot.ui.overview

import android.view.View
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostHealthSummary
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.OverviewBotItem
import dev.codyncspot.model.OverviewGridPage
import dev.codyncspot.ui.common.Placeholders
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
class MixedOverviewTest {
    private fun page() = OverviewPageView(
        RuntimeEnvironment.getApplication(),
        Placeholders.avatars,
        Placeholders.dots,
        Placeholders.statusLabels,
        Clock { SpotFixtures.NOW },
    )
    private fun layout(view: View) {
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        view.measure(spec, spec)
        view.layout(0, 0, 480, 480)
    }

    @Test fun mixedSlotsKeepTheirOwnHostAndBlankSlotsHaveNoNodes() {
        val a = SpotFixtures.twoHosts.hosts[0]
        val b = SpotFixtures.twoHosts.hosts[1].copy(link = HostLink.Offline)
        val view = page()
        view.bind(
            OverviewGridPage(
                HostFilter.All,
                listOf(OverviewBotItem(a.bots[0], a), null, OverviewBotItem(b.bots[0], b), null),
            ),
            HostHealthSummary(listOf(a, b)),
        )
        layout(view)
        assertEquals("全部", view.headerName.text.toString())
        assertEquals(2, view.cells.size)
        assertTrue(view.cells[0].contentDescription.toString().contains(a.host.name))
        assertTrue(view.cells[1].contentDescription.toString().contains(b.host.name))
        assertTrue(view.cells[1].top > view.cells[0].bottom)
        assertTrue(view.cells[1].avatarView.alpha < view.cells[0].avatarView.alpha)
        assertEquals("", view.headerPage.text.toString())
    }

    @Test fun summaryIncludesHostsWithoutSnapshotsAndOpensSelector() {
        val a = SpotFixtures.twoHosts.hosts[0]
        val b = SpotFixtures.twoHosts.hosts[1].copy(link = HostLink.Offline, bots = emptyList())
        val view = page()
        view.bind(OverviewGridPage(HostFilter.All, List(4) { null }), HostHealthSummary(listOf(a, b)))
        layout(view)
        assertTrue(view.header.contentDescription.toString().contains("連不上"))
        var requested = false
        view.onHostSelectorRequested = { requested = true }
        view.header.performClick()
        assertTrue(requested)
        assertEquals(0, view.cells.size)
    }
}
