package dev.codyncspot

import android.view.View
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.bot.BotPageView
import dev.codyncspot.ui.common.SpotType
import dev.codyncspot.ui.overview.OverviewPageView
import dev.codyncspot.ui.shell.SpotScreenView
import dev.codyncspot.ui.shell.TransientHostFilterStore
import dev.codyncspot.ui.shell.host
import dev.codyncspot.ui.shell.idle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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
class OverviewBalanceTest {
    @After fun restore() = RuntimeEnvironment.setFontScale(1f)

    private fun withScreen(source: SpotState = SpotFixtures.twoHosts, run: (SpotScreenView) -> Unit) {
        val app =
            SpotPresentation(
                RuntimeEnvironment.getApplication(),
                Clock { SpotFixtures.NOW },
                TransientHostFilterStore(),
            )
        app.bind(source)
        val screen = app.screen
        val activity = host(screen)
        try {
            screen.applyBurnIn(0, 0)
            idle(60)
            run(screen)
        } finally {
            screen.setForeground(false)
            activity.finish()
        }
    }

    @Test fun bothComputerHeadingsUse18spRegularAndOnlyTheFooterShowsPagination() = withScreen { screen ->
        fun overview() = screen.overviewPager.pageAt(screen.overviewPager.currentIndex)!!.view as OverviewPageView
        assertEquals(18f, overview().headerName.textSize, 0.01f)
        assertSame(SpotType.typeface(), overview().headerName.typeface)
        assertEquals("", overview().headerPage.text.toString())
        assertEquals("1/2", screen.indicator.label)
        screen.showOverviewPage(1)
        idle(60)
        assertEquals("", overview().headerPage.text.toString())
        assertEquals("2/2", screen.indicator.label)
        screen.openBot(SpotFixtures.workBots.first().key)
        idle(300)
        val bot = screen.botPager.pageAt(screen.botPager.currentIndex)!!.view as BotPageView
        assertEquals(18f, bot.hostView.textSize, 0.01f)
        assertSame(SpotType.typeface(), bot.hostView.typeface)
        assertFalse(bot.hostView.typeface.isBold || bot.hostView.paint.isFakeBoldText)
    }

    @Test fun theUpperSelectorNeverDisplaysAPageCount() = withScreen { screen ->
        for (index in 0..1) {
            screen.showOverviewPage(index)
            idle(60)
            val page = screen.overviewPager.pageAt(index)!!.view as OverviewPageView
            assertEquals("", page.headerPage.text.toString())
            assertEquals("${index + 1}/2", screen.indicator.label)
        }
    }

    @Test fun overviewFooterAndHeaderHaveRoomWithoutWideningColumns() = withScreen { screen ->
        for (index in 0..1) {
            screen.showOverviewPage(index)
            idle(60)
            val page = screen.overviewPager.pageAt(index)!!.view as OverviewPageView
            val footerTop = top(screen.indicator)
            assertTrue(
                "names need >=24px before footer",
                footerTop - page.cells.maxOf { top(it.name) + it.name.height } >= 24,
            )
            assertTrue(
                "characters need >=60px before footer",
                footerTop - page.cells.maxOf {
                    top(it.avatarView) + it.avatarView.height
                } >= 60,
            )
            assertTrue(
                "header gap",
                page.cells.minOf {
                    top(it.avatarView)
                } - (top(page.headerName) + page.headerName.height) >= 16,
            )
            val cells = page.cells
            assertEquals(64, left(cells[1].avatarView) - (left(cells[0].avatarView) + cells[0].avatarView.width))
            cells.forEach { assertEquals(23f, it.name.textSize, 0.01f) }
        }
    }

    @Test fun aConnectionProblemKeepsTheSameGridAnd64pxNoticeTarget() {
        val state = SpotFixtures.twoHosts
        withScreen { screen ->
            val original = screen.overviewPager.pageAt(0)!!.view as OverviewPageView
            val boxes = original.cells.map { listOf(left(it), top(it), it.width, it.height) }
            // Preserve projection order: the same roster, only a connection state changes.
            screen.bind(state.copy(hosts = state.hosts.map { it.copy(link = HostLink.Offline) }))
            idle(60)
            val page = screen.overviewPager.pageAt(0)!!.view as OverviewPageView
            assertEquals(boxes, page.cells.map { listOf(left(it), top(it), it.width, it.height) })
            assertTrue(page.notice.height >= 64)
            assertTrue(top(page.notice) + page.notice.height <= page.cells.minOf { top(it.avatarView) })
        }
    }

    @Test fun sparsePagesKeepTheFullGridEvenWhenTheFooterDisappears() = withScreen { screen ->
        val full = screen.overviewPager.pageAt(0)!!.view as OverviewPageView
        val expected = full.cells.map { listOf(left(it.avatarView), top(it.avatarView), it.avatarView.width) }
        for (count in 1..4) {
            screen.bind(
                SpotFixtures.twoHosts.copy(
                    hosts = listOf(SpotFixtures.host(SpotFixtures.mine, SpotFixtures.mineBots.take(count))),
                ),
            )
            idle(60)
            val sparse = screen.overviewPager.pageAt(0)!!.view as OverviewPageView
            assertEquals(
                expected.take(count),
                sparse.cells.map {
                    listOf(left(it.avatarView), top(it.avatarView), it.avatarView.width)
                },
            )
        }
    }

    @Test fun mixedGridFitsBothFontsAndAllExtremeBurnInPosesWithoutStatusJumps() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            withScreen { screen ->
                for (dx in listOf(-4, 0, 4)) {
                    for (dy in listOf(-4, 0, 4)) {
                        screen.applyBurnIn(dx, dy)
                        idle(60)
                        var expected: List<List<Int>>? = null
                        for (source in listOf(
                            SpotFixtures.twoHosts,
                            SpotFixtures.allOffline,
                            SpotFixtures.needsPairingAndUpdate,
                        )) {
                            screen.bind(source)
                            idle(60)
                            val page = screen.overviewPager.pageAt(0)!!.view as OverviewPageView
                            assertEquals(4, page.cells.size)
                            val boxes = page.cells.map { listOf(left(it), top(it), it.width, it.height) }
                            if (expected == null) expected = boxes
                            assertEquals("font $scale shift($dx,$dy)", expected, boxes)
                            for (cell in page.cells) {
                                for (view in listOf(cell.avatarView, cell.name, cell.dotView)) {
                                    dev.codyncspot.ui.shell.assertInsideCircle(
                                        "font $scale shift($dx,$dy) ${cell.name.text}",
                                        left(view),
                                        top(view),
                                        left(view) + view.width,
                                        top(view) + view.height,
                                    )
                                    assertTrue(top(view) + view.height < top(screen.indicator))
                                }
                            }
                            val gap = top(screen.indicator) - page.cells.maxOf { top(it.name) + it.name.height }
                            assertTrue("footer gap $gap at font $scale", gap >= if (scale == 1f) 24 else 1)
                            assertTrue(
                                "font $scale notice band ${top(page.notice)}+${page.notice.height}",
                                page.cells.minOf { top(it.avatarView) } >= top(page.notice) + page.notice.height,
                            )
                            assertTrue(
                                page.cells.minOf {
                                    top(it.avatarView)
                                } - (top(page.headerName) + page.headerName.height) >= 16,
                            )
                        }
                    }
                }
            }
        }
    }

    @Test fun numericPaginationAndSinglePageUseIdenticalSlotsAtBothFonts() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            withScreen { screen ->
                val original = screen.overviewPager.pageAt(0)!!.view as OverviewPageView
                val expected = boxes(original)
                for (count in listOf(9, 100, 1000)) checkNumeric(screen, count, expected, scale)
                for (count in 1..4) {
                    screen.bind(
                        SpotFixtures.twoHosts.copy(
                            hosts = listOf(SpotFixtures.host(SpotFixtures.mine, SpotFixtures.mineBots.take(count))),
                        ),
                    )
                    idle(60)
                    assertEquals(View.GONE, screen.indicator.visibility)
                    val sparse = screen.overviewPager.pageAt(0)!!.view as OverviewPageView
                    assertEquals("sparse font $scale count $count", expected.take(count), boxes(sparse))
                }
            }
        }
    }

    private fun checkNumeric(screen: SpotScreenView, count: Int, expected: List<List<Int>>, scale: Float) {
        val bots = (0 until count * 4).map { i ->
            SpotFixtures.bot(SpotFixtures.mine, "many-$i", "Bot $i", position = i)
        }
        screen.bind(
            SpotFixtures.twoHosts.copy(hosts = listOf(SpotFixtures.host(SpotFixtures.mine, bots))),
        )
        idle(60)
        assertEquals(count, screen.selection.projection.pages.size)
        assertFalse(screen.indicator.showsDots)
        for (index in listOf(0, count - 1)) {
            screen.showOverviewPage(index)
            idle(60)
            val page = screen.overviewPager.pageAt(index)!!.view as OverviewPageView
            assertEquals("numeric $index/$count font $scale", expected, boxes(page))
            val gap = top(screen.indicator) - page.cells.maxOf { top(it.name) + it.name.height }
            assertTrue("numeric $index/$count footer gap $gap at font $scale", gap > 0)
        }
    }

    private fun boxes(page: OverviewPageView) = page.cells.map { listOf(left(it), top(it), it.width, it.height) }

    @Test fun normalSingleBotUsesTheRequested1point2Scale() = withScreen { screen ->
        screen.openBot(SpotFixtures.workBots.first().key)
        idle(300)
        val page = screen.botPager.pageAt(screen.botPager.currentIndex)!!.view as BotPageView
        assertEquals("200px x 1.2", 240, page.characterSize)
        assertTrue(page.header.bottom <= page.avatar.view.top)
        assertTrue(page.avatar.view.bottom + 10 <= page.nameView.top)
        assertTrue(top(page.nameView) + page.nameView.height <= top(screen.indicator))
        assertTrue(left(page.avatar.view) >= 72 && left(page.avatar.view) + page.characterSize <= 408)
    }

    private fun top(view: View) = IntArray(2).also { view.getLocationOnScreen(it) }[1]
    private fun left(view: View) = IntArray(2).also { view.getLocationOnScreen(it) }[0]
}
