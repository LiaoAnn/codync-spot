package dev.codyncspot.spot

import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.fake.FakeClock
import dev.codyncspot.fake.FakeHostConnectionFactory
import dev.codyncspot.fake.FakePairer
import dev.codyncspot.fake.FakePairingInbox
import dev.codyncspot.fake.InMemoryCredentialStore
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpotRepositoryImplTest {
    private fun host(id: String) = PairedHost(HostId(id), id, null, "fixture", emptyList(), 0)

    @Test
    fun startsZeroOneTwoAndFourHostsInStoreOrderAndStopsAll() = runTest {
        for (count in listOf(0, 1, 2, 4)) {
            val store = InMemoryCredentialStore()
            repeat(count) { store.saveHost(host("$it")) }
            val factory = FakeHostConnectionFactory()
            val inbox = FakePairingInbox()
            val repository = SpotRepositoryImpl(
                store,
                factory,
                FakePairer(emptyList(), PairResult.Failed(PairFailure.BAD_LINK)),
                inbox,
                FakeClock(),
                StandardTestDispatcher(testScheduler),
            )
            repository.start()
            repository.start()
            runCurrent()
            assertEquals(count, factory.created.size)
            assertEquals(store.hosts().map { it.id }, repository.state.value.hosts.map { it.host.id })
            assertTrue(factory.created.all { it.started })
            if (count >= 2) {
                val first = factory.created[0]
                val second = factory.created[1]
                first.emit(first.status.value.copy(link = HostLink.Offline))
                val bot = dev.codyncspot.fake.SpotFixtures.bot(second.status.value.host, "bot", "Bot")
                second.emit(
                    second.status.value.copy(link = HostLink.Connected, bots = listOf(bot), lastSeenMillis = 42),
                )
                runCurrent()
                assertEquals(HostLink.Offline, repository.state.value.hosts[0].link)
                assertEquals(42L, repository.state.value.hosts[1].lastSeenMillis)
                assertEquals(listOf(bot), repository.state.value.hosts[1].bots)
                val changed = bot.copy(status = dev.codyncspot.model.BotStatus.WORKING)
                second.emit(second.status.value.copy(bots = listOf(changed)))
                runCurrent()
                assertEquals(listOf(changed), repository.state.value.hosts[1].bots)
                repository.forget(first.host.id)
                runCurrent()
                assertFalse(first.started)
                assertTrue(second.started)
                assertEquals(count - 1, store.hosts().size)
            }
            repository.cancelPairing()
            assertEquals(PairingState.Idle, repository.state.value.pairing)
            repository.stop()
            runCurrent()
            assertFalse(inbox.isOpen)
            assertTrue(factory.created.none { it.started })
        }
    }

    @Test
    fun pairingSuccessSavesAndReplacesInPlaceAndCapacityUsesExistingFailure() = runTest {
        for (existing in listOf(false, true)) {
            val store = InMemoryCredentialStore()
            repeat(4) { store.saveHost(host("$it")) }
            val factory = FakeHostConnectionFactory()
            val result = host(if (existing) "1" else "new").copy(name = "Replacement")
            val repository = SpotRepositoryImpl(
                store,
                factory,
                FakePairer(listOf(PairingState.Contacting("Fixture")), PairResult.Paired(result)),
                FakePairingInbox(),
                FakeClock(),
                StandardTestDispatcher(testScheduler),
            )
            repository.start()
            runCurrent()
            repository.submitPairingLink("fixture")
            runCurrent()
            assertEquals(4, store.hosts().size)
            if (existing) {
                assertEquals("Replacement", store.hosts()[1].name)
                assertFalse(factory.created[1].started)
                assertTrue(factory.created.last().started)
                assertEquals(PairingState.Paired("Replacement"), repository.state.value.pairing)
            } else {
                assertEquals(PairingState.Failed(PairFailure.TOO_MANY_HOSTS), repository.state.value.pairing)
                assertEquals(4, factory.created.size)
            }
            repository.stop()
            runCurrent()
        }
    }

    @Test
    fun everyPairFailureIsPreservedAndInboxCloses() = runTest {
        for (failure in PairFailure.entries) {
            val inbox = FakePairingInbox()
            val repository = SpotRepositoryImpl(
                InMemoryCredentialStore(),
                FakeHostConnectionFactory(),
                FakePairer(emptyList(), PairResult.Failed(failure)),
                inbox,
                FakeClock(),
                StandardTestDispatcher(testScheduler),
            )
            repository.start()
            runCurrent()
            assertTrue(inbox.deliver("fixture"))
            runCurrent()
            assertEquals(PairingState.Failed(failure), repository.state.value.pairing)
            repository.stop()
            runCurrent()
            assertFalse(inbox.deliver("fixture"))
        }
    }
}
