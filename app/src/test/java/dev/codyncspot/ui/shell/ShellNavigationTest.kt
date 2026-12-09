package dev.codyncspot.ui.shell

import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.fake.SpotFixtures.host
import dev.codyncspot.fake.SpotFixtures.mine
import dev.codyncspot.fake.SpotFixtures.mineBots
import dev.codyncspot.fake.SpotFixtures.work
import dev.codyncspot.fake.SpotFixtures.workBots
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import org.junit.Assert.assertEquals
import org.junit.Test

class ShellNavigationTest {
    private val two = SpotFixtures.twoHosts
    private fun key(id: String) = (mineBots + workBots).first { it.key.botId == id }.key

    private fun state(vararg hosts: dev.codyncspot.model.HostSnapshot) = SpotState(hosts.toList(), PairingState.Idle)

    @Test fun backFromABotGoesToTheOverviewPageHoldingIt() {
        // mine: 5 bots -> pages 0 (4 bots) and 1 (m-notes); work: page 2.
        assertEquals(ShellRoute.Overview(1, mine.id, 1), ShellNavigation.backFrom(key("m-notes"), two))
        assertEquals(ShellRoute.Overview(0, mine.id, 0), ShellNavigation.backFrom(key("m-lead"), two))
        assertEquals(ShellRoute.Overview(2, work.id, 0), ShellNavigation.backFrom(key("w-ci"), two))
    }

    @Test fun botPageStaysOnItsKeyWhenTheListChanges() {
        val route = ShellRoute.Bot(key("m-review"))
        val newBot = SpotFixtures.bot(mine, "m-new", "新來的", pinned = true)
        val grown = state(host(mine, listOf(newBot) + mineBots.reversed()), host(work, workBots))
        assertEquals(route, ShellNavigation.reconcile(route, two, grown))
    }

    @Test fun removedBotGivesWayToTheNextBotOnItsHost() {
        val route = ShellRoute.Bot(key("m-review"))
        val shrunk = state(host(mine, mineBots.filterNot { it.key == key("m-review") }), host(work, workBots))
        assertEquals(ShellRoute.Bot(key("m-ops")), ShellNavigation.reconcile(route, two, shrunk))
    }

    @Test fun removedLastBotGivesWayToThePreviousOne() {
        val route = ShellRoute.Bot(key("w-ci"))
        val shrunk = state(host(mine, mineBots), host(work, workBots.take(1)))
        assertEquals(ShellRoute.Bot(key("w-review")), ShellNavigation.reconcile(route, two, shrunk))
    }

    @Test fun hostWithNoBotsLeftGoesToThatHostsOverview() {
        val route = ShellRoute.Bot(key("w-ci"))
        val empty = state(host(mine, mineBots), host(work, emptyList()))
        assertEquals(ShellRoute.Overview(2, work.id, 0), ShellNavigation.reconcile(route, two, empty))
    }

    @Test fun forgottenHostWhileOnItsBotGoesToAValidOverviewPage() {
        val route = ShellRoute.Bot(key("w-ci"))
        val onlyMine = state(host(mine, mineBots))
        assertEquals(ShellRoute.Overview(1, mine.id, 1), ShellNavigation.reconcile(route, two, onlyMine))
    }

    @Test fun overviewStaysOnItsHostWhenPagesBeforeItGoAway() {
        val route = ShellRoute.Overview(2, work.id, 0)
        val fewer = state(host(mine, mineBots.take(2)), host(work, workBots))
        assertEquals(ShellRoute.Overview(1, work.id, 0), ShellNavigation.reconcile(route, two, fewer))
    }

    @Test fun overviewClampsPageWithinItsHost() {
        val route = ShellRoute.Overview(1, mine.id, 1)
        val fewer = state(host(mine, mineBots.take(3)), host(work, workBots))
        assertEquals(ShellRoute.Overview(0, mine.id, 0), ShellNavigation.reconcile(route, two, fewer))
    }

    @Test fun overviewOfAForgottenHostClampsToTheOldPlace() {
        val route = ShellRoute.Overview(2, work.id, 0)
        val onlyMine = state(host(mine, mineBots))
        assertEquals(ShellRoute.Overview(1, mine.id, 1), ShellNavigation.reconcile(route, two, onlyMine))
    }

    @Test fun noHostsMeansTheStart() {
        assertEquals(
            ShellNavigation.START,
            ShellNavigation.reconcile(ShellRoute.Bot(key("m-lead")), two, SpotFixtures.unpaired),
        )
        assertEquals(ShellNavigation.START, ShellNavigation.overviewAt(SpotFixtures.unpaired, 3))
    }

    @Test fun sameBotIdOnAnotherHostIsADifferentBot() {
        val twin = SpotFixtures.bot(work, "m-lead", "同名不同電腦")
        val withTwin = state(host(mine, mineBots.drop(1)), host(work, workBots + twin))
        val route = ShellRoute.Bot(BotKey(mine.id, "m-lead"))
        assertEquals(ShellRoute.Bot(key("m-research")), ShellNavigation.reconcile(route, two, withTwin))
    }
}
