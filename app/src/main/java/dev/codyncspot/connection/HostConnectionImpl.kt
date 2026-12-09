package dev.codyncspot.connection

import dev.codyncspot.data.Clock
import dev.codyncspot.data.CloseOutcome
import dev.codyncspot.data.HostConnection
import dev.codyncspot.data.HostConnectionFactory
import dev.codyncspot.data.PairedHost
import dev.codyncspot.data.ReconnectPolicy
import dev.codyncspot.data.Roster
import dev.codyncspot.data.RosterResult
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostRef
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.UpdateSide
import dev.codyncspot.protocol.DeviceKey
import dev.codyncspot.protocol.ProtocolException
import dev.codyncspot.roster.ReconnectPolicyImpl
import dev.codyncspot.roster.RosterImpl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import java.io.IOException
import kotlin.coroutines.CoroutineContext

/**
 * Makes one independent [HostConnection] per paired host: each its own [Roster], [ReconnectPolicy], coroutines,
 * socket and timers. [dialer] may be shared (one OkHttp client): stopping a connection never shuts it down.
 */
class HostConnectionFactoryImpl(
    private val clock: Clock,
    private val dialer: SocketDialer = OkHttpSocketDialer(),
    private val rosterFactory: (HostId) -> Roster = { RosterImpl(it) },
    private val reconnectFactory: () -> ReconnectPolicy = { ReconnectPolicyImpl(clock) },
    private val context: CoroutineContext = Dispatchers.IO,
    private val timing: ConnectionTiming = ConnectionTiming(),
) : HostConnectionFactory {
    override fun create(
        host: PairedHost,
        deviceSeed: ByteArray,
    ): HostConnection =
        HostConnectionImpl(
            host,
            DeviceKey(deviceSeed),
            rosterFactory(host.id),
            reconnectFactory(),
            DirectConnector(dialer, timing),
            clock,
            context,
        )
}

/**
 * One host: connect, `hello`, subscribe to `events` (from the roster's last revision), feed every event to its
 * [roster] and keep reconnecting by its [policy] until [stop] or a close code that says not to. The last bots stay
 * while it is away. One coroutine at a time does all of this, so the roster is only ever touched serially.
 */
@Suppress("LongParameterList") // Built only by HostConnectionFactoryImpl; each dependency is injected for tests.
internal class HostConnectionImpl(
    private val host: PairedHost,
    private val deviceKey: DeviceKey,
    private val roster: Roster,
    private val policy: ReconnectPolicy,
    private val connector: DirectConnector,
    private val clock: Clock,
    private val context: CoroutineContext,
) : HostConnection {
    private val lock = Any()
    private val flow = MutableStateFlow(
        HostSnapshot(HostRef(host.id, host.name, host.device), HostLink.Connecting, emptyList(), false, null),
    )
    override val status: StateFlow<HostSnapshot> = flow.asStateFlow()
    private val target = HostTarget(host.id.computerId, host.signKey, host.urls)
    private var scope: CoroutineScope? = null
    private var job: Job? = null
    private var generation = 0L

    override fun start() {
        synchronized(lock) {
            if (job != null) return
            val previous = scope
            val current = CoroutineScope(context + SupervisorJob())
            val gen = ++generation
            scope = current
            job = current.launch {
                // A stopped run may still be finishing a step on another thread: never two on the roster at once.
                previous?.coroutineContext?.get(Job)?.cancelAndJoin()
                run(gen)
            }
        }
    }

    override fun stop() {
        synchronized(lock) {
            generation++
            job = null
            scope?.coroutineContext?.get(Job)?.cancel()
        }
    }

    private suspend fun run(gen: Long) {
        while (true) {
            when (val outcome = attempt(gen)) {
                CloseOutcome.Backoff -> {
                    update(gen) { it.copy(link = HostLink.Offline) }
                    delay(policy.nextDelayMillis())
                }
                CloseOutcome.ReconnectNow -> update(gen) { it.copy(link = HostLink.Connecting) }
                is CloseOutcome.Stop -> {
                    update(gen) { it.copy(link = outcome.link) }
                    synchronized(lock) { if (gen == generation) job = null }
                    return
                }
            }
        }
    }

    /** One connection, from the race to its end: what to do next. Any failure is mapped to a [CloseOutcome]. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun attempt(gen: Long): CloseOutcome =
        try {
            coroutineScope {
                val session = connector.connect(target, deviceKey, pair = false, scope = this) { seen(gen) }
                try {
                    policy.onConnected()
                    follow(session, gen)
                } finally {
                    session.close()
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            outcomeOf(error)
        }

    /** `hello`, then the `events` subscription until it ends; never returns normally. */
    private suspend fun follow(
        session: EncryptedSession,
        gen: Long,
    ): Nothing {
        val hello = session.call("hello", buildJsonObject {}, connector.timing.callMillis) as? JsonObject
            ?: malformed("hello answered without an object")
        if (hello.text("computerId") != host.id.computerId) {
            throw ProtocolException(ProtocolException.Kind.IdentityChanged, "Another computer answered")
        }
        update(gen) {
            it.copy(
                host = HostRef(
                    host.id,
                    hello.text("name")?.takeIf(String::isNotBlank) ?: it.host.name,
                    HostRef.deviceFromWire(hello.text("device")) ?: it.host.device,
                ),
                link = HostLink.Connected,
            )
        }
        var since = roster.rev
        while (true) {
            val subscription = session.subscribeEvents(since)
            if (!consume(subscription, gen)) throw IOException("The host ended the events stream")
            // `resync`: drop this stream, forget everything and start again from 0 (data/Roster.kt).
            session.unsubscribe(subscription)
            roster.reset()
            since = 0
        }
    }

    /** Applies events until the host asks for a resync (true) or ends the stream (false). */
    private suspend fun consume(
        subscription: EncryptedSession.Subscription,
        gen: Long,
    ): Boolean {
        for (event in subscription.events) {
            when (val result = roster.apply(event)) {
                RosterResult.Loading -> update(gen) { it.copy(rosterReady = false) }
                is RosterResult.Ready -> update(gen) { it.copy(bots = result.bots, rosterReady = true) }
                RosterResult.ResyncRequested -> return true
            }
        }
        return false
    }

    private fun outcomeOf(error: Exception): CloseOutcome =
        when (error) {
            is ChannelClosed -> policy.onClose(error.code)
            is HostRejected -> rejected(error)
            is ProtocolException ->
                when (error.kind) {
                    ProtocolException.Kind.IdentityChanged ->
                        CloseOutcome.Stop(HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED))
                    ProtocolException.Kind.RekeyNeeded -> policy.onClose(REKEY)
                    else -> policy.onClose(PROTOCOL_ERROR)
                }
            // An address that didn't answer, a timeout, an RPC error: wait, then try again.
            else -> CloseOutcome.Backoff
        }

    private fun rejected(error: HostRejected): CloseOutcome {
        val outcome = error.closeCode?.let(policy::onClose) ?: return CloseOutcome.Backoff
        val link = (outcome as? CloseOutcome.Stop)?.link
        // A host from before 2.58.1 says no version: it is the one to update (remote-relay section 6.2).
        return if (link is HostLink.UpdateNeeded && error.hostVersion == null) {
            CloseOutcome.Stop(HostLink.UpdateNeeded(UpdateSide.HOST))
        } else {
            outcome
        }
    }

    private fun seen(gen: Long) {
        val now = clock.nowMillis()
        update(gen) { it.copy(lastSeenMillis = now) }
    }

    private fun update(
        gen: Long,
        change: (HostSnapshot) -> HostSnapshot,
    ) {
        synchronized(lock) {
            if (gen == generation) flow.value = change(flow.value)
        }
    }

    private companion object {
        const val REKEY = 4011
        const val PROTOCOL_ERROR = 4002
    }
}
