package dev.codyncspot.spot

import dev.codyncspot.data.HostConnectionFactory
import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.data.Pairer
import dev.codyncspot.fake.FakeClock
import dev.codyncspot.fake.FakeHostConnectionFactory
import dev.codyncspot.fake.FakePairingInbox
import dev.codyncspot.fake.InMemoryCredentialStore
import dev.codyncspot.model.HostId
import dev.codyncspot.model.PairingState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RepositoryLifecycleTest {
    private val host = PairedHost(HostId("fixture"), "Fixture", null, "fixture", emptyList(), 1)

    @Test
    fun cancellationDiscardsLateProgressAndNeverDeletesExistingHosts() = runTest {
        val store = InMemoryCredentialStore().also { it.saveHost(host) }
        val factory = FakeHostConnectionFactory()
        var progress: ((PairingState) -> Unit)? = null
        var attempts = 0
        var cancelled = 0
        val pairer = object : Pairer {
            override suspend fun pair(
                link: String,
                deviceSeed: ByteArray,
                onState: (PairingState) -> Unit,
            ): PairResult {
                attempts++
                progress = onState
                onState(PairingState.AwaitingApproval("Fixture", "000000"))
                try {
                    awaitCancellation()
                } finally {
                    cancelled++
                }
            }
        }
        val parent = Job()
        val inbox = FakePairingInbox()
        val repository = SpotRepositoryImpl(
            store,
            factory,
            pairer,
            inbox,
            FakeClock(),
            StandardTestDispatcher(testScheduler) + parent,
        )
        repository.start()
        repository.submitPairingLink("fixture")
        repository.submitPairingLink("ignored")
        runCurrent()
        assertEquals(1, attempts)
        assertTrue(repository.state.value.pairing is PairingState.AwaitingApproval)
        repository.cancelPairing()
        progress?.invoke(PairingState.Contacting("Late"))
        runCurrent()
        assertEquals(1, cancelled)
        assertEquals(PairingState.Idle, repository.state.value.pairing)
        assertEquals(listOf(host), store.hosts())
        assertTrue(factory.created.single().started)
        repository.submitPairingLink("fixture")
        runCurrent()
        assertEquals(2, attempts)
        repository.stop()
        runCurrent()
        progress?.invoke(PairingState.Contacting("Late"))
        assertEquals(PairingState.Idle, repository.state.value.pairing)
        assertFalse(parent.children.any())
        assertTrue(parent.isActive)
        assertEquals(2, cancelled)
        repository.start()
        runCurrent()
        assertEquals(2, factory.created.size)
        repository.stop()
        runCurrent()
        assertFalse(parent.children.any())
        parent.cancel()
    }

    @Test
    fun savePrecedesConnectionAndForgottenHostCannotBeResurrected() = runTest {
        val store = InMemoryCredentialStore()
        val factory = FakeHostConnectionFactory()
        val checkedFactory = HostConnectionFactory { paired, seed ->
            assertTrue(store.hosts().any { it == paired })
            factory.create(paired, seed)
        }
        val result = CompletableDeferred<PairResult>()
        val pairer = object : Pairer {
            override suspend fun pair(
                link: String,
                deviceSeed: ByteArray,
                onState: (PairingState) -> Unit,
            ): PairResult =
                result.await()
        }
        val clock = FakeClock(123)
        val repository = SpotRepositoryImpl(
            store,
            checkedFactory,
            pairer,
            FakePairingInbox(),
            clock,
            StandardTestDispatcher(testScheduler),
        )
        repository.start()
        repository.submitPairingLink("fixture")
        runCurrent()
        result.complete(PairResult.Paired(host))
        runCurrent()
        assertEquals(123L, store.hosts().single().pairedAtMillis)
        assertTrue(factory.created.single().started)
        repository.stop()
        runCurrent()

        val late = CompletableDeferred<PairResult>()
        val latePairer = object : Pairer {
            override suspend fun pair(
                link: String,
                deviceSeed: ByteArray,
                onState: (PairingState) -> Unit,
            ): PairResult =
                late.await()
        }
        val other = SpotRepositoryImpl(
            store,
            factory,
            latePairer,
            FakePairingInbox(),
            clock,
            StandardTestDispatcher(testScheduler),
        )
        other.start()
        other.submitPairingLink("fixture")
        runCurrent()
        other.forget(host.id)
        late.complete(PairResult.Paired(host))
        runCurrent()
        assertTrue(store.hosts().isEmpty())
        assertTrue(other.state.value.hosts.isEmpty())
        other.stop()
        runCurrent()
    }
}
