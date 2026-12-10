package dev.codyncspot.spot

import dev.codyncspot.data.CachedRoster
import dev.codyncspot.data.CredentialStore
import dev.codyncspot.data.HostConnection
import dev.codyncspot.data.HostConnectionFactory
import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.data.RosterCache
import dev.codyncspot.fake.FakeClock
import dev.codyncspot.fake.FakeHostConnectionFactory
import dev.codyncspot.fake.FakePairer
import dev.codyncspot.fake.FakePairingInbox
import dev.codyncspot.fake.InMemoryCredentialStore
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostRef
import dev.codyncspot.model.PairFailure
import dev.codyncspot.startup.StartupTimeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** #82: what [SpotRepositoryImpl.start] does on the calling (main) thread, and the saved rosters. */
@OptIn(ExperimentalCoroutinesApi::class)
class StartupRepositoryTest {
    private fun host(id: String) = PairedHost(HostId(id), id, null, "fixture", emptyList(), 0)

    private val mineRef = HostRef(HostId("a"), "a", null)
    private val workRef = HostRef(HostId("b"), "b", null)
    private val mineBots = listOf(SpotFixtures.bot(mineRef, "m1", "甲"), SpotFixtures.bot(mineRef, "m2", "乙"))
    private val workBots = listOf(SpotFixtures.bot(workRef, "w1", "丙"))

    /** Records the thread of every Keystore unwrap. */
    private class ThreadRecordingStore(
        private val inner: InMemoryCredentialStore = InMemoryCredentialStore(),
    ) : CredentialStore by inner {
        val seedThreads: MutableList<Thread> = Collections.synchronizedList(mutableListOf())

        override fun deviceSeed(): ByteArray {
            seedThreads += Thread.currentThread()
            return inner.deviceSeed()
        }
    }

    /** Records the thread of every device key made (Ed25519). */
    private class ThreadRecordingFactory(
        private val expected: Int,
    ) : HostConnectionFactory {
        val inner = FakeHostConnectionFactory()
        val threads: MutableList<Thread> = Collections.synchronizedList(mutableListOf())
        val done = CountDownLatch(expected)

        override fun create(
            host: PairedHost,
            deviceSeed: ByteArray,
        ): HostConnection {
            threads += Thread.currentThread()
            return synchronized(inner) { inner.create(host, deviceSeed) }.also { done.countDown() }
        }
    }

    private class MemoryCache(
        var rosters: Map<HostId, CachedRoster> = emptyMap(),
    ) : RosterCache {
        val saves = mutableListOf<Map<HostId, CachedRoster>>()

        override fun load() = rosters

        override fun save(rosters: Map<HostId, CachedRoster>) {
            saves += rosters
            this.rosters = rosters
        }
    }

    @Test
    fun startLeavesKeystoreAndDeviceKeysToAnotherThreadAndUnwrapsTheSeedOnce() {
        val store = ThreadRecordingStore()
        store.saveHost(host("a"))
        store.saveHost(host("b"))
        val factory = ThreadRecordingFactory(expected = 2)
        val repository = SpotRepositoryImpl(
            store,
            factory,
            FakePairer(emptyList(), PairResult.Failed(PairFailure.BAD_LINK)),
            FakePairingInbox(),
            FakeClock(),
            Dispatchers.Default,
        )
        val caller = Thread.currentThread()
        try {
            repository.start()
            // The caller already sees both hosts, connecting, before any key exists.
            assertEquals(listOf("a", "b"), repository.state.value.hosts.map { it.host.id.computerId })
            assertTrue("connections made", factory.done.await(10, TimeUnit.SECONDS))
            assertEquals("one Keystore unwrap for every host", 1, store.seedThreads.size)
            assertFalse("no Keystore on the calling thread", store.seedThreads.any { it === caller })
            assertFalse("no Ed25519 device key on the calling thread", factory.threads.any { it === caller })
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (factory.inner.created.any { !it.started } && System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue(factory.inner.created.all { it.started })
        } finally {
            repository.stop()
        }
    }

    private fun TestScope.repository(
        store: CredentialStore,
        factory: HostConnectionFactory,
        cache: RosterCache,
        timeline: StartupTimeline? = null,
    ): SpotRepositoryImpl {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return SpotRepositoryImpl(
            store,
            factory,
            FakePairer(emptyList(), PairResult.Failed(PairFailure.BAD_LINK)),
            FakePairingInbox(),
            FakeClock(),
            dispatcher,
            rosterCache = cache,
            background = dispatcher,
            timeline = timeline,
        )
    }

    private fun twoHostStore() = InMemoryCredentialStore().apply {
        saveHost(host("a"))
        saveHost(host("b"))
    }

    @Test
    fun firstStateShowsSavedBotsAsReconnectingBeforeAnyConnectionExists() = runTest {
        val cache = MemoryCache(
            mapOf(HostId("a") to CachedRoster(mineBots, 1_000), HostId("b") to CachedRoster(workBots, 2_000)),
        )
        val factory = FakeHostConnectionFactory()
        val repository = repository(twoHostStore(), factory, cache)
        repository.start()
        // No dispatch yet: no Keystore, no connection; the first frame already has the saved bots.
        assertTrue(factory.created.isEmpty())
        val (a, b) = repository.state.value.hosts
        assertEquals(mineBots, a.bots)
        assertEquals(workBots, b.bots)
        assertTrue(repository.state.value.hosts.all { it.link == HostLink.Connecting && !it.rosterReady })
        runCurrent()
        assertEquals(2, factory.created.size)
        // Still the saved bots while each connection is only connecting.
        assertEquals(mineBots, repository.state.value.hosts[0].bots)
        repository.stop()
    }

    @Test
    fun connectedWithoutItsRosterStillShowsSavedBotsAsConnecting() = runTest {
        val cache = MemoryCache(mapOf(HostId("a") to CachedRoster(mineBots, 1_000)))
        val factory = FakeHostConnectionFactory()
        val repository = repository(InMemoryCredentialStore().apply { saveHost(host("a")) }, factory, cache)
        repository.start()
        runCurrent()
        val connection = factory.created.single()
        connection.emit(connection.status.value.copy(link = HostLink.Connected, lastSeenMillis = 5_000))
        runCurrent()
        val shown = repository.state.value.hosts.single()
        assertEquals("saved bots never look live", HostLink.Connecting, shown.link)
        assertEquals(mineBots, shown.bots)
        assertFalse(shown.rosterReady)
        repository.stop()
    }

    @Test
    fun liveRosterReplacesSavedOneAndIsSavedForTheNextLaunch() = runTest {
        val cache = MemoryCache(mapOf(HostId("a") to CachedRoster(mineBots, 1_000)))
        val factory = FakeHostConnectionFactory()
        val repository = repository(InMemoryCredentialStore().apply { saveHost(host("a")) }, factory, cache)
        repository.start()
        runCurrent()
        val connection = factory.created.single()
        val fresh = listOf(mineBots[0].copy(status = BotStatus.WORKING))
        connection.emit(
            connection.status.value.copy(
                link = HostLink.Connected,
                bots = fresh,
                rosterReady = true,
                lastSeenMillis = 7_000,
            ),
        )
        runCurrent()
        val shown = repository.state.value.hosts.single()
        assertEquals(HostLink.Connected, shown.link)
        assertEquals(fresh, shown.bots)
        assertTrue(shown.rosterReady)
        assertEquals(CachedRoster(fresh, 7_000), cache.rosters[HostId("a")])
        // Only "last heard from" changed: nothing written.
        val writes = cache.saves.size
        connection.emit(connection.status.value.copy(lastSeenMillis = 8_000))
        runCurrent()
        assertEquals(writes, cache.saves.size)
        // Stopping keeps the newest time for "最後更新".
        repository.stop()
        runCurrent()
        assertEquals(CachedRoster(fresh, 8_000), cache.rosters[HostId("a")])
    }

    @Test
    fun anEmptyLiveRosterIsNeverReplacedBySavedBotsEvenWhenTheHostGoesAway() = runTest {
        val cache = MemoryCache(mapOf(HostId("a") to CachedRoster(mineBots, 1_000)))
        val factory = FakeHostConnectionFactory()
        val repository = repository(InMemoryCredentialStore().apply { saveHost(host("a")) }, factory, cache)
        repository.start()
        runCurrent()
        val connection = factory.created.single()
        connection.emit(connection.status.value.copy(link = HostLink.Connected, bots = emptyList(), rosterReady = true))
        runCurrent()
        connection.emit(connection.status.value.copy(link = HostLink.Offline))
        runCurrent()
        assertEquals(emptyList<Any>(), repository.state.value.hosts.single().bots)
        assertEquals(emptyList<Any>(), cache.rosters.getValue(HostId("a")).bots)
        repository.stop()
    }

    @Test
    fun anUnreachableHostAtLaunchShowsItsSavedBotsWithTheSavedTime() = runTest {
        val cache = MemoryCache(mapOf(HostId("a") to CachedRoster(mineBots, 1_234)))
        val factory = FakeHostConnectionFactory()
        val repository = repository(InMemoryCredentialStore().apply { saveHost(host("a")) }, factory, cache)
        repository.start()
        runCurrent()
        val connection = factory.created.single()
        connection.emit(connection.status.value.copy(link = HostLink.Offline))
        runCurrent()
        val shown = repository.state.value.hosts.single()
        assertEquals(HostLink.Offline, shown.link)
        assertEquals(mineBots, shown.bots)
        assertEquals(1_234L, shown.lastSeenMillis)
        repository.stop()
    }

    @Test
    fun forgettingAHostDeletesItsSavedRosterAndUnpairedOnesAreIgnored() = runTest {
        val stray = HostId("gone")
        val cache = MemoryCache(
            mapOf(
                HostId("a") to CachedRoster(mineBots, 1),
                HostId("b") to CachedRoster(workBots, 2),
                stray to CachedRoster(workBots, 3),
            ),
        )
        val factory = FakeHostConnectionFactory()
        val repository = repository(twoHostStore(), factory, cache)
        repository.start()
        runCurrent()
        assertEquals(listOf("a", "b"), repository.state.value.hosts.map { it.host.id.computerId })
        repository.forget(HostId("a"))
        runCurrent()
        assertNull(cache.rosters[HostId("a")])
        assertNull("a host no longer paired is not kept", cache.rosters[stray])
        assertEquals(workBots, cache.rosters.getValue(HostId("b")).bots)
        repository.stop()
    }

    @Test
    fun restartInTheSameProcessShowsTheNewestRosterAtOnce() = runTest {
        val cache = MemoryCache()
        val factory = FakeHostConnectionFactory()
        val repository = repository(InMemoryCredentialStore().apply { saveHost(host("a")) }, factory, cache)
        repository.start()
        runCurrent()
        val first = factory.created.single()
        first.emit(first.status.value.copy(link = HostLink.Connected, bots = mineBots, rosterReady = true))
        runCurrent()
        repository.stop()
        repository.start()
        val shown = repository.state.value.hosts.single()
        assertEquals(mineBots, shown.bots)
        assertEquals(HostLink.Connecting, shown.link)
        runCurrent()
        repository.stop()
    }

    @Test
    fun startupTimesTheStepsWithoutNamesOrAddresses() = runTest {
        val lines = mutableListOf<String>()
        val timeline = StartupTimeline(log = { lines += it })
        val cache = MemoryCache(mapOf(HostId("a") to CachedRoster(mineBots, 1)))
        val repository = repository(twoHostStore(), FakeHostConnectionFactory(), cache, timeline)
        repository.start()
        runCurrent()
        timeline.report()
        val line = lines.single()
        assertTrue(line, line.contains("hosts=2") && line.contains("savedRosters=1"))
        assertTrue(line, Regex("storeRead=\\d+ms@").containsMatchIn(line))
        assertTrue(line, Regex("keystore=\\d+ms@bg").containsMatchIn(line))
        assertTrue(line, Regex("deviceKeys=\\d+ms@bg").containsMatchIn(line))
        assertFalse(line, line.contains("甲") || line.contains("fixture"))
        repository.stop()
    }

    @Test
    fun aNewConnectionWithoutItsRosterNeverOverwritesTheSavedOne() = runTest {
        val cache = MemoryCache()
        val factory = FakeHostConnectionFactory()
        val repository = repository(InMemoryCredentialStore().apply { saveHost(host("a")) }, factory, cache)
        repository.start()
        runCurrent()
        val connection = factory.created.single()
        connection.emit(connection.status.value.copy(link = HostLink.Connected, bots = mineBots, rosterReady = true))
        runCurrent()
        // As after re-pairing: a fresh connection, connecting, no roster yet.
        connection.emit(
            connection.status.value.copy(link = HostLink.Connecting, bots = emptyList(), rosterReady = false),
        )
        runCurrent()
        repository.stop()
        runCurrent()
        assertEquals(mineBots, cache.rosters.getValue(HostId("a")).bots)
    }

    @Test
    fun savedBotsKeepTheirOwnTimeEvenAfterTheHandshakeWasHeard() = runTest {
        val cache = MemoryCache(mapOf(HostId("a") to CachedRoster(mineBots, 1_234)))
        val factory = FakeHostConnectionFactory()
        val repository = repository(InMemoryCredentialStore().apply { saveHost(host("a")) }, factory, cache)
        repository.start()
        runCurrent()
        val connection = factory.created.single()
        connection.emit(connection.status.value.copy(link = HostLink.Offline, lastSeenMillis = 9_999))
        runCurrent()
        assertEquals(1_234L, repository.state.value.hosts.single().lastSeenMillis)
        repository.stop()
    }

    @Test
    fun rostersOfComputersNoLongerPairedLeaveTheDiskAtStart() = runTest {
        val cache = MemoryCache(mapOf(HostId("gone") to CachedRoster(workBots, 3)))
        val repository = repository(InMemoryCredentialStore(), FakeHostConnectionFactory(), cache)
        repository.start()
        runCurrent()
        assertEquals(emptyMap<HostId, CachedRoster>(), cache.rosters)
        repository.stop()
    }
}
