package dev.codyncspot.fake

import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FakesTest {
    private fun paired(
        id: String,
        name: String = id,
    ) = PairedHost(HostId(id), name, null, "c2s", listOf("http://192.0.2.1:19222"), 0L)

    @Test
    fun theCredentialStoreKeepsSeveralHostsInPairingOrder() {
        val store = InMemoryCredentialStore()
        val seed = store.deviceSeed()
        assertEquals(32, seed.size)
        assertArrayEquals(seed, store.deviceSeed())

        store.saveHost(paired("a"))
        store.saveHost(paired("b"))
        store.saveHost(paired("a", name = "A again"))
        assertEquals(listOf("a", "b"), store.hosts().map { it.id.computerId })
        assertEquals("A again", store.hosts().first().name)

        store.removeHost(HostId("a"))
        assertEquals(listOf("b"), store.hosts().map { it.id.computerId })
        assertArrayEquals(seed, store.deviceSeed())

        store.clearAll()
        assertTrue(store.hosts().isEmpty())
        assertFalse(seed.contentEquals(store.deviceSeed()))
    }

    @Test
    fun theDeviceSeedIsACopy() {
        val store = InMemoryCredentialStore()
        val seed = store.deviceSeed()
        seed[0] = (seed[0] + 1).toByte()
        assertNotSame(seed, store.deviceSeed())
        assertFalse(seed.contentEquals(store.deviceSeed()))
    }

    @Test
    fun theFakeRepositorySendsStatesInOrderAndRecordsCalls() =
        runTest {
            val repo = FakeSpotRepository()
            val seen = mutableListOf<Any>()
            val job = launch { repo.state.take(3).toList(seen) }
            testScheduler.runCurrent()
            repo.emit(SpotFixtures.unpaired.copy(pairing = PairingState.WaitingForLink))
            testScheduler.runCurrent()
            repo.emit(SpotFixtures.twoHosts)
            job.join()
            assertEquals(
                listOf(
                    SpotFixtures.unpaired,
                    SpotFixtures.unpaired.copy(pairing = PairingState.WaitingForLink),
                    SpotFixtures.twoHosts,
                ),
                seen,
            )

            repo.start()
            repo.submitPairingLink("codync://pair?v=4&test")
            repo.forget(HostId("c-mine"))
            repo.cancelPairing()
            repo.stop()
            assertEquals(
                listOf("start", "submitPairingLink", "forget:c-mine", "cancelPairing", "stop"),
                repo.calls,
            )
        }

    @Test
    fun theConnectionFactoryRecordsEachConnection() =
        runTest {
            val factory = FakeHostConnectionFactory()
            val one = factory.create(paired("a"), ByteArray(32)) as FakeHostConnection
            factory.create(paired("b"), ByteArray(32))
            assertEquals(listOf("a", "b"), factory.created.map { it.host.id.computerId })
            assertEquals(HostLink.Connecting, one.status.value.link)
            one.start()
            assertTrue(one.started)
            one.emit(one.status.value.copy(link = HostLink.Offline))
            assertEquals(HostLink.Offline, one.status.first().link)
            one.stop()
            assertFalse(one.started)
        }

    @Test
    fun theFakePairerPlaysItsScript() =
        runTest {
            val states = mutableListOf<PairingState>()
            val ok =
                FakePairer(
                    listOf(PairingState.Contacting("我的電腦"), PairingState.AwaitingApproval("我的電腦", "123456")),
                    PairResult.Paired(paired("a")),
                )
            assertEquals(PairResult.Paired(paired("a")), ok.pair("codync://pair?v=4&x", ByteArray(32)) { states += it })
            assertEquals(
                listOf(PairingState.Contacting("我的電腦"), PairingState.AwaitingApproval("我的電腦", "123456")),
                states,
            )
            assertEquals(listOf("codync://pair?v=4&x"), ok.links)

            val failed = FakePairer(emptyList(), PairResult.Failed(PairFailure.IN_ACCOUNT))
            assertEquals(PairResult.Failed(PairFailure.IN_ACCOUNT), failed.pair("x", ByteArray(32)) {})
        }

    @Test
    fun theFakeInboxDeliversLinksOnlyWhileOpen() =
        runTest {
            val inbox = FakePairingInbox()
            assertFalse(inbox.deliver("ignored"))
            inbox.open()
            val got = mutableListOf<String>()
            val job = launch { inbox.links.take(1).toList(got) }
            testScheduler.runCurrent()
            assertTrue(inbox.deliver("codync://pair?v=4&y"))
            job.join()
            assertEquals(listOf("codync://pair?v=4&y"), got)
            inbox.close()
            assertFalse(inbox.isOpen)
        }

    @Test
    fun theFakeClockMovesOnlyWhenTold() {
        val clock = FakeClock(1_000L)
        assertEquals(1_000L, clock.nowMillis())
        clock.advance(500L)
        assertEquals(1_500L, clock.nowMillis())
    }
}
