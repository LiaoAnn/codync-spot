package dev.codyncspot.spot

import dev.codyncspot.data.Clock
import dev.codyncspot.data.CredentialStore
import dev.codyncspot.data.HostConnection
import dev.codyncspot.data.HostConnectionFactory
import dev.codyncspot.data.NoRosterCache
import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.data.Pairer
import dev.codyncspot.data.PairingInbox
import dev.codyncspot.data.RosterCache
import dev.codyncspot.data.SpotRepository
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostRef
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.startup.StartupTimeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

/**
 * Owns only its child jobs. Shared state and dependency mutations are serialized by lock.
 *
 * Startup (#82): [start] reads only the paired-host list and the saved rosters on the caller's (main) thread and
 * publishes every host at once, with its saved bots ([SavedRosterOverlay]). The device seed (Android Keystore), the
 * device keys (Ed25519) and the connections are made on [background]. Live rosters are saved to [rosterCache] there
 * too, so the next launch can show them at once.
 */
@Suppress("LongParameterList") // Each dependency is injected for tests; SpotApp builds the real one.
class SpotRepositoryImpl(
    private val store: CredentialStore,
    private val factory: HostConnectionFactory,
    private val pairer: Pairer,
    private val inbox: PairingInbox,
    private val clock: Clock,
    private val context: CoroutineContext = Dispatchers.Default,
    private val rosterCache: RosterCache = NoRosterCache,
    private val background: CoroutineContext = context,
    private val timeline: StartupTimeline? = null,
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

    private val rosters = SavedRosters(rosterCache, background)

    override fun start() {
        synchronized(lock) {
            if (scope != null) return
            val active = CoroutineScope(context + SupervisorJob(context[Job]))
            scope = active
            var savedCount = 0
            val hosts = timeline.step(StartupTimeline.Step.STORE_READ) {
                store.hosts().also { list -> savedCount = rosters.begin(list.map { it.id }.toSet()) }
            }
            timeline?.count("hosts", hosts.size)
            timeline?.count("savedRosters", savedCount)
            // Every host at once, with its saved bots: the first frame needs no network, no Keystore and no crypto.
            val shown = hosts.map { host ->
                val ref = HostRef(host.id, host.name, host.device)
                rosters.present(HostSnapshot(ref, HostLink.Connecting, emptyList(), false, null))
            }
            flow.value = SpotState(shown, PairingState.Idle)
            if (hosts.isNotEmpty()) connectSaved(hosts, active, forgotten.toMap())
            active.launch(start = CoroutineStart.UNDISPATCHED) {
                inbox.links.collect { submitPairingLink(it) }
            }
            inbox.open()
        }
    }

    /** One Keystore unwrap for every host, then each host's connection (device key); all on [background]. */
    private fun connectSaved(
        hosts: List<PairedHost>,
        active: CoroutineScope,
        versions: Map<HostId, Long>,
    ) {
        active.launch(background) {
            val seed = timeline.step(StartupTimeline.Step.KEYSTORE) { store.deviceSeed() }
            try {
                timeline.step(StartupTimeline.Step.DEVICE_KEYS) {
                    for (host in hosts) {
                        if (!isActive) break
                        val connection = factory.create(host, seed)
                        synchronized(lock) {
                            val current = scope === active && forgotten[host.id] == versions[host.id]
                            if (current && host.id !in connections) install(host, connection, active)
                        }
                    }
                }
            } finally {
                seed.fill(0)
            }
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
            rosters.end()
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
            rosters.forget(host)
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

    /** From pairing (off the main thread): the new connection replaces any earlier one of this host. */
    private fun connect(host: PairedHost, active: CoroutineScope) {
        install(host, factory.create(host, store.deviceSeed()), active)
    }

    private fun install(host: PairedHost, connection: HostConnection, active: CoroutineScope) {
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
        rosters.observe(snapshot)
        val shown = rosters.present(snapshot)
        val hosts = flow.value.hosts.toMutableList()
        val index = hosts.indexOfFirst { it.host.id == id }
        if (index < 0) hosts += shown else hosts[index] = shown
        flow.value = flow.value.copy(hosts = hosts)
    }

    private companion object {
        const val MAX_HOSTS = 4
    }
}

private inline fun <T> StartupTimeline?.step(
    step: StartupTimeline.Step,
    crossinline block: () -> T,
): T = if (this == null) block() else measure(step) { block() }
