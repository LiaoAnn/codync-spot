package dev.codyncspot

import android.view.View
import android.view.ViewGroup
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostId
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.hostselector.HostSelectorView
import dev.codyncspot.ui.overview.OverviewPageView
import dev.codyncspot.ui.shell.ShellRoute
import dev.codyncspot.ui.shell.ShellScreen
import dev.codyncspot.ui.shell.SpotScreenView
import dev.codyncspot.ui.shell.Touch
import dev.codyncspot.ui.shell.host
import dev.codyncspot.ui.shell.idle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
class HostSelectorIntegrationTest {
    @Test fun productionHeaderOpensAllComputerSelectorAndScopesTheGrid() {
        val context = RuntimeEnvironment.getApplication()
        val presentation = SpotPresentation(context, Clock { SpotFixtures.NOW })
        presentation.bind(SpotFixtures.twoHosts)
        val screen = presentation.screen
        host(screen)
        assertEquals(2, screen.overviewPager.adapter!!.count)
        val header = screen.overviewPager.pageAt(0)!!.fixedChrome!!
        assertEquals(context.getString(R.string.selector_all), header.contentDescription.toString())
        assertTrue(header.performClick())
        idle(60)
        val selector = descendants(screen).filterIsInstance<HostSelectorView>().singleOrNull()
        assertNotNull(selector)
        assertEquals(View.VISIBLE, selector!!.visibility)
        selector.rows.first { it.contentDescription.toString().startsWith(SpotFixtures.work.name) }.performClick()
        idle(60)
        assertEquals(View.GONE, selector.visibility)
        assertEquals(1, screen.overviewPager.adapter!!.count)
        assertEquals(
            SpotFixtures.work.name,
            screen.overviewPager.pageAt(0)!!.fixedChrome!!.contentDescription.toString(),
        )
    }

    private fun shown(state: SpotState = SpotFixtures.twoHosts): SpotPresentation {
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(state)
        host(presentation.screen)
        presentation.screen.applyBurnIn(0, 0)
        idle(60)
        return presentation
    }

    private fun menu(screen: SpotScreenView): HostSelectorView = screen.selector.view as HostSelectorView

    private fun withNewAttentionBot(): SpotState {
        val bot = SpotFixtures.bot(SpotFixtures.work, "new", "New", BotStatus.NEEDS_YOU, pinned = true)
        return SpotFixtures.twoHosts.copy(
            hosts = SpotFixtures.twoHosts.hosts.map {
                if (it.host.id == SpotFixtures.work.id) it.copy(bots = it.bots + bot) else it
            },
        )
    }

    @Test fun menuClosesOnBackgroundAndRestoresAccessibilityWithoutARebind() {
        val screen = shown().screen
        screen.requestSelector()
        assertTrue(screen.selectorOpen)
        screen.setForeground(false)
        assertEquals(View.GONE, menu(screen).visibility)
        screen.setForeground(true)
        val base = screen.overviewPager.parent as ViewGroup
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, base.importantForAccessibility)
        assertEquals(ViewGroup.FOCUS_AFTER_DESCENDANTS, base.descendantFocusability)
        assertTrue(screen.overviewPager.navigationEnabled)
    }

    @Test fun outsideArrowTapClosesMenuWithoutTurningTheUnderlyingPage() {
        val screen = shown().screen
        screen.requestSelector()
        idle(60)
        assertTrue(!screen.overviewPager.navigationEnabled)
        Touch(screen).apply {
            down(440f, 240f)
            up(440f, 240f)
        }
        idle(300)
        assertTrue(!screen.selectorOpen)
        assertEquals(0, screen.overviewPager.currentIndex)
        assertTrue(screen.route is ShellRoute.Overview)
    }

    @Test fun scopeStaysFrozenWhileMenuIsOpenThenAppliesTheLatestSnapshot() {
        val presentation = shown()
        val screen = presentation.screen
        screen.showOverviewPage(1)
        val anchor = screen.selection.projection.pages[1].slots.first()!!.key
        screen.requestSelector()
        presentation.bind(withNewAttentionBot())
        assertEquals(7, screen.selection.projection.bots.size)
        screen.handleBack()
        assertEquals(8, screen.selection.projection.bots.size)
        val at = (screen.route as ShellRoute.Overview).pageIndex
        assertTrue(screen.selection.projection.pages[at].slots.any { it?.key == anchor })
    }

    @Test fun cellDownKeepsItsIdentityAcrossAReorderUntilRelease() {
        val presentation = shown()
        val screen = presentation.screen
        val key = screen.selection.projection.pages[0].slots[0]!!.key
        val cell = (screen.overviewPager.pageAt(0)!!.view as OverviewPageView).cells.first()
        val at = IntArray(2).also { cell.getLocationOnScreen(it) }
        val x = at[0] + cell.width / 2f
        val y = at[1] + cell.height / 2f
        val touch = Touch(screen)
        touch.down(x, y)
        presentation.bind(withNewAttentionBot())
        assertEquals(7, screen.selection.projection.bots.size)
        touch.up(x, y)
        idle(250)
        assertEquals(ShellRoute.Bot(key), screen.route)
        assertEquals(8, screen.selection.projection.bots.size)
        assertEquals(7, screen.selection.bots.size)
    }

    @Test fun queuedMenuRequestCannotReopenAfterBotEntryAndReturn() {
        val screen = shown().screen
        val cell = (screen.overviewPager.pageAt(0)!!.view as OverviewPageView).cells.first()
        val at = IntArray(2).also { cell.getLocationOnScreen(it) }
        val touch = Touch(screen)
        touch.down(at[0] + cell.width / 2f, at[1] + cell.height / 2f)
        screen.requestSelector()
        touch.up(at[0] + cell.width / 2f, at[1] + cell.height / 2f)
        idle(250)
        assertTrue(screen.route is ShellRoute.Bot)
        screen.handleBack()
        idle(250)
        assertTrue(!screen.selectorOpen)
    }

    @Test fun backgroundAbandonsAnInterruptedTouchAndAppliesPendingDataOnReturn() {
        val presentation = shown()
        val screen = presentation.screen
        Touch(screen).down(240f, 240f)
        presentation.bind(withNewAttentionBot())
        screen.setForeground(false)
        screen.setForeground(true)
        idle(60)
        assertEquals(8, screen.selection.projection.bots.size)
    }

    @Test fun forgetUsesTheNamedHostConfirmationAndCancelPreservesTheScope() {
        val presentation = shown()
        val screen = presentation.screen
        val forgotten = mutableListOf<HostId>()
        screen.onForgetHost = { forgotten += it }
        fun requestForget() {
            screen.requestSelector()
            idle(60)
            menu(screen).rows.last().performAccessibilityAction(
                android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK,
                null,
            )
        }
        screen.requestSelector()
        idle(60)
        menu(screen).rows.last().performClick()
        assertEquals(HostFilter.Single(SpotFixtures.work.id), screen.selection.filter)
        requestForget()
        assertEquals(SpotFixtures.work.id, (screen.overlay.screen as ShellScreen.Forget).host.id)
        assertTrue(forgotten.isEmpty())
        screen.overlay.onCancelForget()
        assertEquals(HostFilter.Single(SpotFixtures.work.id), screen.selection.filter)
        requestForget()
        screen.overlay.onConfirmForget()
        assertEquals(listOf(SpotFixtures.work.id), forgotten)
        assertEquals(HostFilter.All, screen.selection.filter)
    }

    @Test fun removingAHostCancelsItsPendingHoldAndSavedScope() {
        val presentation = shown()
        val screen = presentation.screen
        screen.requestSelector()
        idle(60)
        menu(screen).rows.last().performClick()
        screen.requestSelector()
        idle(60)
        val row = menu(screen).rows.last()
        val at = IntArray(2).also { row.getLocationOnScreen(it) }
        Touch(screen).down(at[0] + row.width / 2f, at[1] + row.height / 2f)
        presentation.bind(SpotFixtures.oneBot)
        idle(3_100)
        assertTrue(!screen.selectorOpen)
        assertEquals(HostFilter.All, screen.selection.filter)
        assertEquals(null, screen.overlay.screen)
    }

    @Test fun paginationStaysInTheFooterForAllAndSingleScopes() {
        val screen = shown().screen
        fun counter(): String {
            val page = screen.overviewPager.pageAt(screen.overviewPager.currentIndex)!!.view as OverviewPageView
            return page.headerPage.text.toString()
        }
        assertEquals("", counter())
        assertEquals("1/2", screen.indicator.label)
        screen.showOverviewPage(1)
        assertEquals("", counter())
        assertEquals("2/2", screen.indicator.label)
        screen.requestSelector()
        menu(screen).rows.last().performClick()
        assertEquals("", counter())
        assertEquals(View.GONE, screen.indicator.visibility)
    }

    @Test fun headerWarningRevealsAnUncachedHostWithoutChangingAllScope() {
        val target = SpotFixtures.work.copy(id = HostId("uncached-target"), name = "離線目標")
        val extra = SpotFixtures.mine.copy(id = HostId("healthy-extra"), name = "另一台")
        val state = SpotFixtures.twoHosts.copy(
            hosts = SpotFixtures.twoHosts.hosts + listOf(
                SpotFixtures.host(extra, emptyList()),
                SpotFixtures.host(
                    target,
                    emptyList(),
                    dev.codyncspot.model.HostLink.Offline,
                    rosterReady = false,
                    lastSeenMillis = null,
                ),
            ),
        )
        val screen = shown(state).screen
        val page = screen.overviewPager.pageAt(0)!!.view as OverviewPageView
        assertEquals(null, page.header.findViewWithTag<android.view.View>("host-warning"))
        assertTrue(page.header.performClick())
        idle(60)
        assertTrue(screen.selectorOpen)
        assertEquals(View.VISIBLE, menu(screen).rows.last().visibility)
        assertEquals(View.GONE, menu(screen).rows.first().visibility)
        assertEquals(HostFilter.All, screen.selection.filter)
        menu(screen).rows.last().performClick()
        assertEquals(0, screen.selection.projection.bots.size)
        assertEquals(1, screen.selection.projection.health.offline)
    }

    @Test fun rowRequiresThreeSecondsAndBotHeaderRemainsDisplayOnly() {
        val screen = shown().screen
        screen.openBot(SpotFixtures.mineBots.first().key)
        idle(250)
        assertTrue(!screen.botPager.pageAt(screen.botPager.currentIndex)!!.fixedChrome!!.isClickable)
        screen.handleBack()
        idle(250)
        screen.requestSelector()
        idle(60)
        val row = menu(screen).rows.last()
        val at = IntArray(2).also { row.getLocationOnScreen(it) }
        Touch(screen).down(at[0] + row.width / 2f, at[1] + row.height / 2f)
        idle(2_900)
        assertEquals(null, screen.overlay.screen)
        idle(200)
        assertEquals(SpotFixtures.work.id, (screen.overlay.screen as ShellScreen.Forget).host.id)
    }

    private fun descendants(view: View): List<View> = listOf(view) + if (view is ViewGroup) {
        (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) }
    } else {
        emptyList()
    }
}
