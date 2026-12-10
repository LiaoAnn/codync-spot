package dev.codyncspot.ui.shell

import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #84: with no touch, the overview stays on the page number the user left it on. A roster update (a status change
 * that re-sorts the mixed list, a computer going offline and coming back, new bots) never moves it; only a page that
 * no longer exists falls back to the last page. A bot page keeps the bot it shows.
 */
class OverviewPageStabilityTest {
    private val mine = SpotFixtures.mine
    private val work = SpotFixtures.work

    // Mixed order puts work's working bots on page 1 and mine's idle bots on page 2.
    private val mineIdle = (1..4).map { SpotFixtures.bot(mine, "m$it", "M $it", BotStatus.IDLE, position = it) }
    private val workBusy = (1..4).map { SpotFixtures.bot(work, "w$it", "W $it", BotStatus.WORKING, position = it) }

    private fun state(
        mineBots: List<BotSummary> = mineIdle,
        workBots: List<BotSummary> = workBusy,
        workLink: HostLink = HostLink.Connected,
        workReady: Boolean = true,
    ) = SpotState(
        listOf(SpotFixtures.host(mine, mineBots), SpotFixtures.host(work, workBots, workLink, workReady)),
        PairingState.Idle,
    )

    private fun session(): HostFilterSession = HostFilterSession(TransientHostFilterStore()).apply { bind(state()) }

    private val HostFilterSession.page get() = (route as ShellRoute.Overview).pageIndex

    private fun HostFilterSession.pageOf(id: String) =
        projection.pages.indexOfFirst { page -> page.slots.any { it?.key?.botId == id } }

    @Test fun aStatusChangeThatMovesThePagesFirstBotKeepsThePage() {
        val session = session()
        assertEquals("fixture: w1 opens page 1", "w1", session.projection.pages[0].slots[0]!!.key.botId)
        val w1Idle = workBusy.map { if (it.key.botId == "w1") it.copy(status = BotStatus.IDLE) else it }
        session.bind(state(workBots = w1Idle))
        assertEquals("fixture: w1 moved to page 2", 1, session.pageOf("w1"))
        assertEquals("the overview stays on page 1", 0, session.page)
    }

    @Test fun aComputerGoingOfflineAndComingBackKeepsThePage() {
        val session = session()
        session.bind(state(workLink = HostLink.Offline))
        assertEquals("fixture: offline bots sort last", 1, session.pageOf("w1"))
        assertEquals("offline: still page 1", 0, session.page)
        session.bind(state(workLink = HostLink.Connecting, workReady = false))
        assertEquals("reconnecting: still page 1", 0, session.page)
        session.bind(state())
        assertEquals("back: still page 1", 0, session.page)

        session.showOverview(1)
        session.bind(state(workLink = HostLink.Offline))
        assertEquals("offline from page 2: still page 2", 1, session.page)
        session.bind(state())
        assertEquals("back from page 2: still page 2", 1, session.page)
    }

    @Test fun newBotsKeepThePage() {
        val session = session()
        session.showOverview(1)
        val attention = (1..4).map {
            SpotFixtures.bot(work, "new$it", "New $it", BotStatus.NEEDS_YOU, position = 10 + it)
        }
        session.bind(state(workBots = workBusy + attention))
        assertEquals(3, session.projection.pages.size)
        assertEquals("new attention bots don't push the overview to page 3", 1, session.page)
    }

    @Test fun onlyAPageThatNoLongerExistsFallsBackToTheLastPage() {
        val session = session()
        session.showOverview(1)
        session.bind(state(mineBots = mineIdle.take(1), workBots = workBusy.take(2)))
        assertEquals(1, session.projection.pages.size)
        assertEquals("page 2 is gone: the last page", 0, session.page)
        session.bind(state())
        assertEquals("pages coming back don't move it either", 0, session.page)
        session.bind(SpotFixtures.unpaired)
        assertEquals(ShellNavigation.START, session.route)
    }

    @Test fun aBotPageKeepsItsBotThroughReordersAndReconnects() {
        val session = session()
        assertTrue(session.openBot(workBusy[0].key))
        val order = session.bots.map { it.key }
        val w1Idle = workBusy.map { if (it.key.botId == "w1") it.copy(status = BotStatus.IDLE) else it }
        for (next in listOf(
            state(workBots = w1Idle),
            state(workLink = HostLink.Offline),
            state(workLink = HostLink.Connecting, workReady = false),
            state(),
        )) {
            session.bind(next)
            assertEquals(ShellRoute.Bot(workBusy[0].key), session.route)
            assertEquals("the swipe order stays as it was opened", order, session.bots.map { it.key })
        }
    }
}
