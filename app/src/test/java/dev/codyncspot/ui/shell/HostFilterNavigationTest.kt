package dev.codyncspot.ui.shell

import dev.codyncspot.data.HostFilterStore
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class HostFilterNavigationTest {
    private class Store(var value: HostFilter = HostFilter.All) : HostFilterStore {
        val writes = mutableListOf<HostFilter>()
        var readFails = false
        var writeFails = false
        override fun load(): Result<HostFilter> = if (readFails) {
            Result.failure(
                IOException("test"),
            )
        } else {
            Result.success(value)
        }
        override fun save(filter: HostFilter): Result<Unit> {
            writes += filter
            return if (writeFails) {
                Result.failure(IOException("test"))
            } else {
                value = filter
                Result.success(Unit)
            }
        }
    }

    @Test fun allAndSingleUseMixedPagesAndSharedCounts() {
        val session = HostFilterSession(Store())
        session.bind(SpotFixtures.twoHosts)
        assertEquals(HostFilter.All, session.filter)
        assertEquals(2, session.projection.pages.size)
        assertEquals(7, session.bots.size)
        assertTrue(session.select(HostFilter.Single(SpotFixtures.work.id)))
        assertEquals(1, session.projection.pages.size)
        assertEquals(2, session.bots.size)
        assertTrue(session.bots.all { it.key.host == SpotFixtures.work.id })
        assertTrue(session.select(HostFilter.All))
        session.showOverview(1)
        assertFalse(session.select(HostFilter.All))
        assertEquals(1, (session.route as ShellRoute.Overview).pageIndex)
    }

    @Test fun restoreWaitsForInitializationAndKeepsOfflineHosts() {
        val store = Store(HostFilter.Single(SpotFixtures.work.id))
        val session = HostFilterSession(store)
        session.bind(SpotFixtures.unpaired, initialized = false)
        assertEquals(store.value, session.filter)
        assertTrue(store.writes.isEmpty())
        session.bind(SpotFixtures.oneHostOffline)
        assertEquals(HostFilter.Single(SpotFixtures.work.id), session.filter)
        assertEquals(2, session.bots.size)
        assertEquals(HostLink.Offline, session.bots.first().host.link)
        session.bind(SpotFixtures.oneBot)
        assertEquals(HostFilter.All, session.filter)
        assertEquals(listOf(HostFilter.All), store.writes)
    }

    @Test fun preferenceFailuresAreObservableAndNeverUndoTheSelection() {
        val store = Store().apply {
            readFails = true
            writeFails = true
        }
        val session = HostFilterSession(store)
        session.bind(SpotFixtures.twoHosts)
        assertEquals(HostFilter.All, session.filter)
        assertNotNull(session.preferenceError)
        assertTrue(store.writes.isEmpty())
        session.select(HostFilter.Single(SpotFixtures.work.id))
        assertEquals(HostFilter.Single(SpotFixtures.work.id), session.filter)
        assertNotNull(session.preferenceError)
        assertEquals(HostFilter.All, store.value)
    }

    @Test fun selectionPersistsAcrossPresentationSessionsAndInvalidRowsCannotSelect() {
        val store = Store()
        val one = HostFilterSession(store)
        one.bind(SpotFixtures.twoHosts)
        assertTrue(one.select(HostFilter.Single(SpotFixtures.work.id)))
        val two = HostFilterSession(store)
        two.bind(SpotFixtures.twoHosts)
        assertEquals(one.filter, two.filter)
        assertFalse(two.select(HostFilter.Single(HostId("missing"))))
        assertEquals(one.filter, two.filter)
    }

    @Test fun overviewUpdatesKeepThePageNumber() {
        val mine = SpotFixtures.mine
        val original = (1..8).map { SpotFixtures.bot(mine, "b$it", "Bot $it", position = it) }
        val session = HostFilterSession(Store())
        session.bind(SpotState(listOf(SpotFixtures.host(mine, original)), PairingState.Idle))
        session.showOverview(1)
        val attention = (1..4).map {
            SpotFixtures.bot(SpotFixtures.work, "new$it", "New $it", BotStatus.NEEDS_YOU, position = it)
        }
        val shifted = SpotState(
            listOf(SpotFixtures.host(mine, original), SpotFixtures.host(SpotFixtures.work, attention)),
            PairingState.Idle,
        )
        session.bind(shifted)
        assertEquals(original[4].key, session.projection.pages[2].slots.first()!!.key)
        assertEquals("#84: new bots never page the overview", 1, (session.route as ShellRoute.Overview).pageIndex)
    }

    @Test fun botTraversalFreezesKeysRemovesKeysAndReturnsToLatestMixedPage() {
        val session = HostFilterSession(Store())
        session.bind(SpotFixtures.twoHosts)
        assertEquals(7, session.bots.size)
        val order = session.bots.map { it.key }
        val current = order.first()
        assertTrue(session.openBot(current))
        val extra = SpotFixtures.bot(SpotFixtures.work, "new", "New", BotStatus.NEEDS_YOU)
        val next = SpotFixtures.twoHosts.copy(
            hosts = SpotFixtures.twoHosts.hosts.map {
                if (it.host.id == SpotFixtures.work.id) it.copy(bots = it.bots + extra) else it
            },
        )
        session.bind(next)
        assertEquals(order, session.bots.map { it.key })
        session.bind(
            next.copy(hosts = next.hosts.map { it.copy(bots = it.bots.filterNot { bot -> bot.key == current }) }),
        )
        assertEquals(ShellRoute.Bot(order[1]), session.route)
        assertFalse(session.bots.any { it.key == extra.key })
        session.back()
        assertTrue(session.route is ShellRoute.Overview)
        assertEquals(7, session.bots.size)
        assertTrue(session.bots.any { it.key == extra.key })
    }
}
