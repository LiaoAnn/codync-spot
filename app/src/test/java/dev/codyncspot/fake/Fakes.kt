package dev.codyncspot.fake

import dev.codyncspot.data.Clock
import dev.codyncspot.data.CredentialStore
import dev.codyncspot.data.HostConnection
import dev.codyncspot.data.HostConnectionFactory
import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.data.Pairer
import dev.codyncspot.data.PairingInbox
import dev.codyncspot.data.SpotRepository
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostRef
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.SecureRandom

/** A [SpotRepository] whose state tests set directly ([emit]); calls are recorded in [calls] (links never are). */
class FakeSpotRepository(
    initial: SpotState = SpotFixtures.unpaired,
) : SpotRepository {
    private val flow = MutableStateFlow(initial)
    override val state: StateFlow<SpotState> = flow
    val calls = mutableListOf<String>()

    fun emit(state: SpotState) {
        flow.value = state
    }

    override fun start() {
        calls += "start"
    }

    override fun stop() {
        calls += "stop"
    }

    override fun submitPairingLink(link: String) {
        calls += "submitPairingLink"
    }

    override fun cancelPairing() {
        calls += "cancelPairing"
    }

    override fun forget(host: HostId) {
        calls += "forget:${host.computerId}"
    }
}

/** A [CredentialStore] in memory. */
class InMemoryCredentialStore : CredentialStore {
    private var seed: ByteArray? = null
    private val saved = mutableListOf<PairedHost>()

    override fun deviceSeed(): ByteArray = (
        seed ?: ByteArray(SEED_BYTES).also {
            SecureRandom().nextBytes(it)
        }.also { seed = it }
        ).copyOf()

    override fun hosts(): List<PairedHost> = saved.toList()

    override fun saveHost(host: PairedHost) {
        val at = saved.indexOfFirst { it.id == host.id }
        if (at >= 0) saved[at] = host else saved += host
    }

    override fun removeHost(id: HostId) {
        saved.removeAll { it.id == id }
    }

    override fun clearAll() {
        saved.clear()
        seed = null
    }

    private companion object {
        const val SEED_BYTES = 32
    }
}

/** A [HostConnection] whose snapshot tests set ([emit]). Starts [HostLink.Connecting] with no bots. */
class FakeHostConnection(
    val host: PairedHost,
) : HostConnection {
    private val flow =
        MutableStateFlow(
            HostSnapshot(
                HostRef(host.id, host.name, host.device),
                HostLink.Connecting,
                emptyList(),
                rosterReady = false,
                lastSeenMillis = null,
            ),
        )
    override val status: StateFlow<HostSnapshot> = flow
    var started = false
        private set

    fun emit(snapshot: HostSnapshot) {
        flow.value = snapshot
    }

    override fun start() {
        started = true
    }

    override fun stop() {
        started = false
    }
}

/** Makes [FakeHostConnection]s and keeps them in [created]. */
class FakeHostConnectionFactory : HostConnectionFactory {
    val created = mutableListOf<FakeHostConnection>()

    override fun create(
        host: PairedHost,
        deviceSeed: ByteArray,
    ): HostConnection = FakeHostConnection(host).also { created += it }
}

/** A [Pairer] that reports [steps] and ends with [result]; links it was given are in [links] (test data only). */
class FakePairer(
    private val steps: List<PairingState>,
    private val result: PairResult,
) : Pairer {
    val links = mutableListOf<String>()

    override suspend fun pair(
        link: String,
        deviceSeed: ByteArray,
        onState: (PairingState) -> Unit,
    ): PairResult {
        links += link
        steps.forEach(onState)
        return result
    }
}

/** A [PairingInbox] tests feed with [deliver]; links come through only while open. */
class FakePairingInbox : PairingInbox {
    private val flow = MutableSharedFlow<String>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val links: Flow<String> = flow
    var isOpen = false
        private set

    /** Offer [link]; false when closed. */
    fun deliver(link: String): Boolean = isOpen && flow.tryEmit(link)

    override fun open() {
        isOpen = true
    }

    override fun close() {
        isOpen = false
    }
}

/** A [Clock] that moves only by [advance]. */
class FakeClock(
    private var now: Long = 0L,
) : Clock {
    override fun nowMillis(): Long = now

    fun advance(millis: Long) {
        now += millis
    }
}
