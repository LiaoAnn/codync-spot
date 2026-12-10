package dev.codyncspot.ui.shell

import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #84 in the shell: what the pager shows, not only the route, stays on the page the user left it on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OverviewPageStabilityViewTest {
    private val context = RuntimeEnvironment.getApplication()
    private val mine = SpotFixtures.mine
    private val work = SpotFixtures.work
    private val mineIdle = (1..4).map { SpotFixtures.bot(mine, "m$it", "M $it", BotStatus.IDLE, position = it) }
    private val workBusy = (1..4).map { SpotFixtures.bot(work, "w$it", "W $it", BotStatus.WORKING, position = it) }

    private fun state(
        workBots: List<BotSummary> = workBusy,
        workLink: HostLink = HostLink.Connected,
        workReady: Boolean = true,
    ) = SpotState(
        listOf(SpotFixtures.host(mine, mineIdle), SpotFixtures.host(work, workBots, workLink, workReady)),
        PairingState.Idle,
    )

    private fun shown(): SpotScreenView =
        SpotScreenView(
            context,
            { FakeOverviewPage(it) },
            { FakeBotPage(it) },
            Clock { SpotFixtures.NOW },
            FakeScheduler(),
        ).also {
            it.bind(state())
            host(it)
            idle(FRAME_SETTLE_MS)
        }

    private fun SpotScreenView.assertOnFirstPage(why: String) {
        assertEquals(why, 0, (route as ShellRoute.Overview).pageIndex)
        assertEquals(why, 0, overviewPager.currentIndex)
        assertEquals(why, 0f, overviewPager.pageAt(0)!!.view.x, 0f)
        assertEquals(why, "1/2", indicator.label)
    }

    @Test fun rosterUpdatesWithoutTouchKeepTheFirstPage() {
        val view = shown()
        view.assertOnFirstPage("start")
        val w1Idle = workBusy.map { if (it.key.botId == "w1") it.copy(status = BotStatus.IDLE) else it }
        view.bind(state(workBots = w1Idle))
        idle(FRAME_SETTLE_MS)
        view.assertOnFirstPage("after w1 went idle")
        view.bind(state(workLink = HostLink.Offline))
        idle(FRAME_SETTLE_MS)
        view.assertOnFirstPage("after work went offline")
        view.bind(state(workLink = HostLink.Connecting, workReady = false))
        view.bind(state())
        idle(FRAME_SETTLE_MS)
        view.assertOnFirstPage("after work came back")
    }

    @Test fun anUpdateDuringADragWaitsAndThenKeepsThePage() {
        val view = shown()
        val t = Touch(view)
        t.swipe(400f, 240f, 340f, 240f, durationMs = 300, release = false)
        view.bind(state(workLink = HostLink.Offline))
        assertEquals("deferred while dragging", 8, view.selection.projection.bots.count { it.isFresh })
        t.move(400f, 240f, afterMs = 300)
        t.up(400f, 240f, afterMs = 300)
        idle(400)
        assertEquals("applied after release", 4, view.selection.projection.bots.count { !it.isFresh })
        view.assertOnFirstPage("after the drag snapped back")
    }

    @Test fun theSecondPageStaysTheSecondPage() {
        val view = shown()
        view.showOverviewPage(1)
        idle(FRAME_SETTLE_MS)
        val w1Idle = workBusy.map { if (it.key.botId == "w1") it.copy(status = BotStatus.IDLE) else it }
        view.bind(state(workBots = w1Idle))
        idle(FRAME_SETTLE_MS)
        assertEquals("fixture: m1 moved to page 1", "m1", view.selection.projection.pages[0].slots[3]!!.key.botId)
        assertEquals(1, (view.route as ShellRoute.Overview).pageIndex)
        assertEquals(1, view.overviewPager.currentIndex)
        // #79 moves the pages themselves; the selected page must actually fill the viewport.
        assertEquals(0f, view.overviewPager.pageAt(1)!!.view.x, 0f)
        assertEquals(-480f, view.overviewPager.pageAt(0)!!.view.x, 0f)
        assertEquals("2/2", view.indicator.label)
    }

    @Test fun aSwipeToPageTwoWithAnUpdateOnTheWayLandsAndStaysOnPageTwo() {
        val view = shown()
        val t = Touch(view)
        t.swipe(400f, 240f, 250f, 240f, durationMs = 300, release = false)
        view.bind(state(workLink = HostLink.Offline))
        t.move(150f, 240f)
        t.up(150f, 240f)
        idle(400)
        assertEquals("applied after the settle", 4, view.selection.projection.bots.count { !it.isFresh })
        assertEquals(1, (view.route as ShellRoute.Overview).pageIndex)
        assertEquals(1, view.overviewPager.currentIndex)
        assertEquals(0f, view.overviewPager.pageAt(1)!!.view.x, 0f)
        assertEquals(-480f, view.overviewPager.pageAt(0)!!.view.x, 0f)
        assertEquals("2/2", view.indicator.label)
    }

    @Test fun aBotPageKeepsShowingItsBot() {
        val view = shown()
        view.openBot(workBusy[1].key)
        idle(400)
        val index = view.botPager.currentIndex
        val label = view.indicator.label
        val w2Idle = workBusy.map { if (it.key.botId == "w2") it.copy(status = BotStatus.IDLE) else it }
        for (next in listOf(state(workBots = w2Idle), state(workLink = HostLink.Offline), state())) {
            view.bind(next)
            idle(FRAME_SETTLE_MS)
            assertEquals(ShellRoute.Bot(workBusy[1].key), view.route)
            assertEquals(index, view.botPager.currentIndex)
            assertEquals(label, view.indicator.label)
            val shown = view.botPager.pageAt(index) as FakeBotPage
            assertEquals(workBusy[1].key, shown.bot?.key)
        }
    }
}
