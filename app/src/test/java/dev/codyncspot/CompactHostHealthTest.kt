package dev.codyncspot

import android.view.View
import android.widget.TextView
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostHealthSummary
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSelectorState
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.UpdateSide
import dev.codyncspot.ui.bot.BotPageTestKit
import dev.codyncspot.ui.hostselector.HostSelectorView
import dev.codyncspot.ui.overview.OverviewPageView
import dev.codyncspot.ui.selection.projectOverview
import dev.codyncspot.ui.shell.TransientHostFilterStore
import dev.codyncspot.ui.shell.host
import dev.codyncspot.ui.shell.idle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
class CompactHostHealthTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @After fun restoreFont() = RuntimeEnvironment.setFontScale(1f)

    private fun page(): OverviewPageView {
        val components = BotPageTestKit.official()
        return OverviewPageView(
            context,
            components.first,
            dev.codyncspot.ui.common.BotDotFactory { dev.codyncspot.ui.avatar.BotDotView(it) },
            components.third,
            BotPageTestKit.clock,
        )
    }

    private fun bind(page: OverviewPageView, link: HostLink, scope: HostFilter = HostFilter.All) {
        val source = SpotFixtures.twoHosts.copy(
            hosts = SpotFixtures.twoHosts.hosts.map {
                if (it.host.id == SpotFixtures.work.id) it.copy(link = link) else it
            },
        )
        val projection = projectOverview(source, scope)
        // Deliberately pass all hosts: a Single warning must still filter its own scope.
        page.bind(projection.pages.first(), HostHealthSummary(source.hosts))
        BotPageTestKit.measure(page)
    }

    private fun assertNoWarning(header: View) {
        assertNull("header has no warning view or empty slot", header.findViewWithTag<View>("host-warning"))
    }

    @Test fun theGridStarts16pxBelowTheHeaderWithoutAHealthBand() {
        val page = page()
        bind(page, HostLink.Connected)
        assertEquals(null, page.notice.parent)
        assertEquals(16, page.cells.first().top - page.headerName.bottom)
        assertEquals(118, page.cells.first().avatarView.width)
        val review = page.cells.single { it.name.text.toString() == "Code Review" }
        // Owner now centres the name itself with a hanging dot; long names may ellipsize within the fixed slot.
        assertEquals(review.width / 2f, (review.name.left + review.name.right) / 2f, 0.5f)
        assertTrue(review.dotView.left >= review.labelLo && review.name.right <= review.labelHi)
        assertTrue(review.name.layout.getEllipsisCount(0) > 0)
    }

    @Test fun accessibleProblemDetailsUseTheSelectedHostsWithoutWarnings() {
        val page = page()
        bind(page, HostLink.Offline)
        assertNoWarning(page.header)
        val description = page.header.contentDescription.toString()
        assertTrue(description, description.contains("公司電腦") && description.contains("連不上"))
        assertTrue(description, description.contains("最後更新"))
        bind(page, HostLink.Offline, HostFilter.Single(SpotFixtures.mine.id))
        assertNoWarning(page.header)
        assertFalse(page.header.contentDescription.toString().contains("連不上"))
        bind(page, HostLink.Offline, HostFilter.Single(SpotFixtures.work.id))
        assertNoWarning(page.header)
    }

    @Test fun healthChangesDoNotMoveTheTitleArrowOrAnySlotAtEitherFont() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            val page = page()
            bind(page, HostLink.Connected, HostFilter.Single(SpotFixtures.work.id))
            assertNoWarning(page.header)
            assertEquals(240f, (page.header.icon.left + page.header.arrow.right) / 2f, 0.5f)
            val expected = page.cells.map { listOf(it.left, it.top, it.width, it.height) }
            val name = listOf(page.headerName.left, page.headerName.top, page.headerName.width)
            val arrow = listOf(page.header.arrow.left, page.header.arrow.top, page.header.arrow.width)

            for (link in listOf(
                HostLink.Offline,
                HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED),
                HostLink.UpdateNeeded(UpdateSide.APP),
                HostLink.Connected,
            )) {
                bind(page, link, HostFilter.Single(SpotFixtures.work.id))
                assertEquals(expected, page.cells.map { listOf(it.left, it.top, it.width, it.height) })
                assertEquals(name, listOf(page.headerName.left, page.headerName.top, page.headerName.width))
                assertEquals(arrow, listOf(page.header.arrow.left, page.header.arrow.top, page.header.arrow.width))
                assertNoWarning(page.header)
                assertEquals(null, page.notice.parent)
                for (cell in page.cells) {
                    assertEquals("stale uses dimming, no triangle overlay", 3, cell.childCount)
                }
            }
        }
    }

    @Test fun staleCellsKeepOnlyTheirAvatarDotAndNameWithoutATriangle() {
        val page = page()
        bind(page, HostLink.Connected, HostFilter.Single(SpotFixtures.work.id))
        val cells = page.cells.toList()
        val dots = cells.map { it.dotView.contentDescription }
        bind(page, HostLink.Offline, HostFilter.Single(SpotFixtures.work.id))
        for ((index, cell) in page.cells.withIndex()) {
            assertEquals("no stale triangle overlay", 3, cell.childCount)
            assertEquals(dots[index], cell.dotView.contentDescription)
        }
        assertTrue(page.cells.any { it.avatarView.alpha < 1f })
        assertTrue(page.cells.any { it.contentDescription.toString().contains("連不上") })
    }

    @Test fun menuExplainsOfflineTimePairingAndUpdateWithoutLosingForget() {
        for (link in listOf(
            HostLink.Offline,
            HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED),
            HostLink.UpdateNeeded(UpdateSide.HOST),
            HostLink.UpdateNeeded(UpdateSide.APP),
        )) {
            val host = SpotFixtures.host(SpotFixtures.work, SpotFixtures.workBots, link)
            val menu = HostSelectorView(context)
            menu.render(HostSelectorState(HostFilter.All, listOf(host)))
            val row = menu.rows.last()
            val detail = row.contentDescription.toString()
            when (link) {
                HostLink.Offline -> assertTrue(detail, detail.contains("連不上") && detail.contains("最後更新"))
                is HostLink.NeedsPairing -> assertTrue(detail, detail.contains("配對連結"))
                is HostLink.UpdateNeeded -> assertTrue(
                    detail,
                    detail.contains(
                        if (link.side == UpdateSide.APP) "App" else "電腦",
                    ),
                )
                else -> error("unreachable")
            }
            var forgotten = false
            menu.onForgetRequested = { forgotten = it == host.host.id }
            row.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, null)
            assertTrue(forgotten)
        }
    }

    @Test fun sameScopePinnedHeaderStillUpdatesItsDescriptionWhenAnotherHostFails() {
        val app = SpotPresentation(context, Clock { SpotFixtures.NOW }, TransientHostFilterStore())
        app.bind(SpotFixtures.twoHosts)
        val screen = app.screen
        val activity = host(screen)
        try {
            screen.showOverviewPage(1)
            idle(60)
            fun shownHeader() = (0 until screen.overviewPager.childCount).map { screen.overviewPager.getChildAt(it) }
                .single { child ->
                    screen.overviewPager.livePages.none { it.view === child } &&
                        child is dev.codyncspot.ui.overview.HostHeaderView && child.visibility == View.VISIBLE
                }
            val chrome = shownHeader()
            val name = (chrome as dev.codyncspot.ui.overview.HostHeaderView).name
            val x = IntArray(2).also { name.getLocationOnScreen(it) }.toList()
            app.bind(SpotFixtures.oneHostOffline)
            idle(60)
            val updated = shownHeader()
            assertTrue(updated === chrome)
            assertEquals(x, IntArray(2).also { name.getLocationOnScreen(it) }.toList())
            assertNoWarning(updated)
            assertTrue(updated.contentDescription.toString().contains("公司電腦"))
        } finally {
            screen.setForeground(false)
            activity.finish()
        }
    }

    @Test fun botHasNoWarningOrBlankBandAndKeepsTheHeaderNoninteractive() {
        val page = BotPageTestKit.page(context, BotPageTestKit.official())
        val ready = SpotFixtures.host(SpotFixtures.work, SpotFixtures.workBots)
        page.bind(SpotFixtures.workBots.first(), ready)
        BotPageTestKit.measure(page)
        assertNoWarning(page.header)
        assertEquals(2, page.header.childCount)
        assertEquals(page.header.icon.width + 6 + page.header.name.width, page.header.width)
        assertEquals(240, page.characterSize)
        assertEquals(120, page.avatar.view.top)
        val bounds = listOf(page.avatar.view.left, page.avatar.view.top, page.nameView.top)
        page.bind(SpotFixtures.workBots.first(), ready.copy(link = HostLink.Offline))
        BotPageTestKit.measure(page)
        assertNoWarning(page.header)
        assertEquals(bounds, listOf(page.avatar.view.left, page.avatar.view.top, page.nameView.top))
        assertTrue(page.avatar.view.alpha < 1f)
        assertFalse(page.header.isClickable)
        assertTrue(page.contentDescription.toString().contains("連不上"))
    }

    @Test fun theRemovedNoticeCannotReturnThroughActiveHiddenDetachOrLegacyReuse() {
        val page = page()
        val ready = SpotFixtures.host(SpotFixtures.mine, SpotFixtures.mineBots)
        val legacy = dev.codyncspot.model.OverviewPage(ready, ready.bots.take(4), 0, 1)
        page.bind(legacy)
        assertEquals(page, page.notice.parent)
        bind(page, HostLink.Offline)
        val activity = host(page)
        try {
            for (active in listOf(true, false, true, false)) {
                page.setActive(active)
                page.visibility = View.GONE
                page.visibility = View.VISIBLE
                idle(60)
                assertEquals(null, page.notice.parent)
                assertEquals(16, page.cells.first().top - page.headerName.bottom)
            }
        } finally {
            activity.finish()
        }
        assertEquals(null, page.notice.parent)
        page.bind(legacy)
        assertEquals(page, page.notice.parent)
        bind(page, HostLink.Connected)
        assertEquals(null, page.notice.parent)
    }

    @Test fun anUncachedProblemAndDuplicateNameRemainIdentifiable() {
        val first = SpotFixtures.twoHosts.hosts.first()
        val second = SpotFixtures.twoHosts.hosts.last().copy(
            host = SpotFixtures.work.copy(name = first.host.name),
            bots = emptyList(),
            link = HostLink.Offline,
            lastSeenMillis = null,
        )
        val source = SpotFixtures.twoHosts.copy(hosts = listOf(first, second))
        val page = page()
        page.bind(projectOverview(source).pages.first(), HostHealthSummary(source.hosts))
        BotPageTestKit.measure(page)
        assertNoWarning(page.header)
        val description = page.header.contentDescription.toString()
        assertTrue(
            description,
            description.contains(context.getString(R.string.selector_duplicate, first.host.name, 2)),
        )
        assertTrue(description, description.contains("尚無更新紀錄"))
    }

    @Test fun selectorTimeNeverInventsAnUpdateOrReportsAFutureClock() {
        val current = SpotFixtures.twoHosts.hosts.last().copy(
            link = HostLink.Offline,
            lastSeenMillis = SpotFixtures.NOW,
        )
        val detail = dev.codyncspot.ui.hostselector.selectorHealthDetails(context, current, SpotFixtures.NOW)
        val future = current.copy(lastSeenMillis = SpotFixtures.NOW + 3_600_000)
        assertEquals(detail, dev.codyncspot.ui.hostselector.selectorHealthDetails(context, future, SpotFixtures.NOW))
        val unknown = dev.codyncspot.ui.hostselector.selectorHealthDetails(
            context,
            current.copy(lastSeenMillis = null),
            SpotFixtures.NOW,
        )
        assertTrue(unknown.contains("尚無更新紀錄"))
        assertEquals(2, detail.lines().size)
    }

    @Test fun visibleMenuDetailsFitTheirRowsAndCircleAtBothFonts() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for (link in listOf(
                HostLink.Offline,
                HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED),
                HostLink.UpdateNeeded(UpdateSide.HOST),
                HostLink.UpdateNeeded(UpdateSide.APP),
            )) {
                val state = HostSelectorState(
                    HostFilter.All,
                    SpotFixtures.twoHosts.hosts.map {
                        if (it.host.id == SpotFixtures.work.id) it.copy(link = link) else it
                    },
                    SpotFixtures.work.id,
                )
                val menu = HostSelectorView(context)
                menu.render(state)
                menu.setOpen(true)
                BotPageTestKit.measure(menu)
                val rows = menu.rows.filter { it.visibility == View.VISIBLE }
                assertTrue(rows.size in 2..3)
                for (row in rows) assertMenuRow(row, scale, link)
            }
        }
    }
    private fun assertMenuRow(row: android.view.ViewGroup, scale: Float, link: HostLink) {
        assertTrue(row.height >= 64)
        for (index in 0 until row.childCount) {
            val text = row.getChildAt(index) as TextView
            assertTrue(text.top >= 0 && text.bottom <= row.height)
            for (line in 0 until text.lineCount) {
                assertEquals("font $scale $link text ${text.text}", 0, text.layout.getEllipsisCount(line))
            }
            dev.codyncspot.ui.shell.assertInsideCircle(
                "menu ${text.text}",
                row.left + text.left,
                row.top + text.top,
                row.left + text.right,
                row.top + text.bottom,
            )
        }
    }

    @Test fun anOpenMenuKeepsRowsFixedAndCentersTheVisibleBlockWhenDetailChanges() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            val menu = HostSelectorView(context)
            val ready = SpotFixtures.twoHosts.hosts.last()
            fun render(link: HostLink) {
                menu.render(HostSelectorState(HostFilter.All, listOf(ready.copy(link = link))))
                menu.setOpen(true)
                BotPageTestKit.measure(menu)
            }
            render(HostLink.Connected)
            val row = menu.rows.last()
            val title = row.getChildAt(0)
            val expected = listOf(row.top, row.height, title.left, title.width)
            for (link in listOf(
                HostLink.Offline,
                HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED),
                HostLink.Connected,
            )) {
                render(link)
                assertTrue(row === menu.rows.last())
                assertEquals(expected, listOf(row.top, row.height, title.left, title.width))
                val visible = (0 until row.childCount).map {
                    row.getChildAt(
                        it,
                    )
                }.filter { it.visibility == View.VISIBLE }
                val center = (visible.minOf { it.top } + visible.maxOf { it.bottom }) / 2f
                assertEquals(row.height / 2f, center, 0.5f)
            }
        }
    }
}
