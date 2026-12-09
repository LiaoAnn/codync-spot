package dev.codyncspot.spot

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
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

/** Owns only its child jobs. Shared state and dependency mutations are serialized by lock. */
class SpotRepositoryImpl(
    private val store: CredentialStore,
    private val factory: HostConnectionFactory,
    private val pairer: Pairer,
    private val inbox: PairingInbox,
    private val clock: Clock,
    private val context: CoroutineContext = Dispatchers.Default,
) : SpotRepository {
    private val lock = Any()
    private val flow = MutableStateFlow(SpotState(emptyList(), PairingState.Idle))
    override val state = flow.asStateFlow()
    private var scope: CoroutineScope? = null
    private val connections = linkedMapOf<HostId, HostConnection>()
    private val collectors = mutableMapOf<HostId, Job>()
    private val forgotten = mutableMapOf<HostId, Long>()
    private var pairing: Job? = null
    private var pairingToken: Any? = null

    override fun start() {
        synchronized(lock) {
            if (scope != null) return
            val active = CoroutineScope(context + SupervisorJob(context[Job]))
            scope = active
            flow.value = SpotState(emptyList(), PairingState.Idle)
            store.hosts().forEach { connect(it, active) }
            active.launch(start = CoroutineStart.UNDISPATCHED) {
                inbox.links.collect { submitPairingLink(it) }
            }
            inbox.open()
        }
    }

    override fun stop() {
        synchronized(lock) {
            inbox.close()
            cancelPairing()
            scope?.cancel()
            scope = null
            collectors.clear()
            connections.values.forEach { it.stop() }
            connections.clear()
        }
    }

    override fun cancelPairing() {
        synchronized(lock) {
            pairingToken = null
            pairing?.cancel()
            pairing = null
            flow.value = flow.value.copy(pairing = PairingState.Idle)
        }
    }

    override fun forget(host: HostId) {
        synchronized(lock) {
            forgotten[host] = (forgotten[host] ?: 0) + 1
            collectors.remove(host)?.cancel()
            connections.remove(host)?.stop()
            store.removeHost(host)
            flow.value = flow.value.copy(hosts = flow.value.hosts.filterNot { it.host.id == host })
        }
    }

    override fun submitPairingLink(link: String) {
        synchronized(lock) {
            val active = scope ?: return
            if (pairingToken != null) return
            val token = Any()
            val versions = forgotten.toMap()
            pairingToken = token
            pairing = active.launch(start = CoroutineStart.LAZY) {
                try {
                    val result = pairer.pair(link, store.deviceSeed()) { progress ->
                        synchronized(lock) {
                            if (pairingToken === token) flow.value = flow.value.copy(pairing = progress)
                        }
                    }
                    synchronized(lock) {
                        if (pairingToken === token) finishPairing(result, active, versions)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    synchronized(lock) {
                        if (pairingToken === token) {
                            flow.value = flow.value.copy(pairing = PairingState.Failed(PairFailure.UNREACHABLE))
                        }
                    }
                } finally {
                    synchronized(lock) {
                        if (pairingToken === token) {
                            pairingToken = null
                            pairing = null
                        }
                    }
                }
            }
            pairing?.start()
        }
    }

    private fun finishPairing(result: PairResult, active: CoroutineScope, versions: Map<HostId, Long>) {
        when (result) {
            is PairResult.Failed -> flow.value = flow.value.copy(pairing = PairingState.Failed(result.reason))
            is PairResult.Paired -> {
                val host = result.host
                if (forgotten[host.id] != versions[host.id]) {
                    flow.value = flow.value.copy(pairing = PairingState.Idle)
                    return
                }
                val old = store.hosts().firstOrNull { it.id == host.id }
                if (old == null && store.hosts().size >= MAX_HOSTS) {
                    flow.value = flow.value.copy(pairing = PairingState.Failed(PairFailure.TOO_MANY_HOSTS))
                    return
                }
                val saved = host.copy(pairedAtMillis = old?.pairedAtMillis ?: clock.nowMillis())
                store.saveHost(saved)
                collectors.remove(host.id)?.cancel()
                connections.remove(host.id)?.stop()
                connect(saved, active)
                flow.value = flow.value.copy(pairing = PairingState.Paired(host.name))
            }
        }
    }

    private fun connect(host: PairedHost, active: CoroutineScope) {
        val connection = factory.create(host, store.deviceSeed())
        connections[host.id] = connection
        update(host.id, connection.status.value)
        collectors[host.id] = active.launch {
            connection.status.collect { snapshot ->
                synchronized(lock) {
                    if (connections[host.id] === connection) update(host.id, snapshot)
                }
            }
        }
        connection.start()
    }

    private fun update(id: HostId, snapshot: HostSnapshot) {
        val hosts = flow.value.hosts.toMutableList()
        val index = hosts.indexOfFirst { it.host.id == id }
        if (index < 0) hosts += snapshot else hosts[index] = snapshot
        flow.value = flow.value.copy(hosts = hosts)
    }

    private companion object {
        const val MAX_HOSTS = 4
    }
}
