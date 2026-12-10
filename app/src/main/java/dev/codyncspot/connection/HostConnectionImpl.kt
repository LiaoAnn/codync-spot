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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import java.io.IOException
import kotlin.coroutines.CoroutineContext

/**
 * Makes one independent [HostConnection] per paired host: each its own [Roster], [ReconnectPolicy], coroutines,
 * socket and timers. [dialer] may be shared (one OkHttp client): stopping a connection never shuts it down.
 */
@Suppress("LongParameterList") // Every dependency is injected for tests; SpotApp passes clock, dialer and events.
class HostConnectionFactoryImpl(
    private val clock: Clock,
    private val dialer: SocketDialer = OkHttpSocketDialer(),
    private val rosterFactory: (HostId) -> Roster = { RosterImpl(it) },
    private val reconnectFactory: () -> ReconnectPolicy = { ReconnectPolicyImpl(clock) },
    private val context: CoroutineContext = Dispatchers.IO,
    private val timing: ConnectionTiming = ConnectionTiming(),
    private val events: (HostId) -> ConnectionEvents = { ConnectionEvents.NONE },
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
            events(host.id),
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
    private val events: ConnectionEvents = ConnectionEvents.NONE,
) : HostConnection {
    private val lock = Any()
    private val flow = MutableStateFlow(
        HostSnapshot(HostRef(host.id, host.name, host.device), HostLink.Connecting, emptyList(), false, null),
    )
    override val status: StateFlow<HostSnapshot> = flow.asStateFlow()
    private val target = HostTarget(host.id.computerId, host.signKey, host.urls)
    private var scope: CoroutineScope? = null
    private var job: Job? = null
    private var lastRun: Job? = null
    private var generation = 0L

    /** What to do after a connection attempt. */
    private sealed interface Next {
        /** Show [link], wait for the policy's delay, try again. */
        data class Wait(
            val link: HostLink,
        ) : Next

        /** Try again at once (4011, 4100). */
        data object Now : Next

        /** Show [link] and stop trying. */
        data class Halt(
            val link: HostLink,
        ) : Next
    }

    override fun start() {
        synchronized(lock) {
            if (job != null) return
            val previous = lastRun
            val current = CoroutineScope(context + SupervisorJob())
            val gen = ++generation
            scope = current
            // Atomic, and joining without cancellation: a run stopped before it began still waits for the one before
            // it, so however fast start and stop alternate, only one run ever touches the roster.
            job = current.launch(start = CoroutineStart.ATOMIC) {
                withContext(NonCancellable) { previous?.join() }
                run(gen)
            }
            lastRun = job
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
            when (val next = attempt(gen)) {
                is Next.Wait -> {
                    update(gen) { it.copy(link = next.link) }
                    delay(policy.nextDelayMillis())
                }
                Next.Now -> update(gen) { it.copy(link = HostLink.Connecting) }
                is Next.Halt -> {
                    synchronized(lock) {
                        update(gen) { it.copy(link = next.link) }
                        if (gen == generation) job = null
                    }
                    return
                }
            }
        }
    }

    /** One connection, from the race to its end: what to do next. Every failure becomes a [Next]. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun attempt(gen: Long): Next =
        try {
            coroutineScope {
                val trace = events.newAttempt()
                trace.mark(AttemptTrace.Phase.START)
                val session = try {
                    connector.connect(
                        target,
                        deviceKey,
                        pair = false,
                        scope = this,
                        onReceived = { seen(gen) },
                        events = events,
                        trace = trace,
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    return@coroutineScope beforeWelcome(error)
                }
                try {
                    policy.onConnected()
                    follow(session, gen, trace)
                } finally {
                    session.close()
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            when (val outcome = outcomeOf(error)) {
                CloseOutcome.Backoff -> Next.Wait(HostLink.Offline)
                CloseOutcome.ReconnectNow -> Next.Now
                is CloseOutcome.Stop -> Next.Halt(outcome.link)
            }
        }

    /**
     * No connection was made. A `reject` or close before a verified `welcome` is unsigned: anyone at a stale address
     * can send it. So it is shown, but the connection keeps trying with backoff (upstream keeps retrying a saved
     * computer after a plain direct reject too). Only a welcome signed by another key stops it.
     */
    private fun beforeWelcome(error: Exception): Next {
        val outcome = outcomeOf(error)
        return when {
            outcome is CloseOutcome.Stop && outcome.link == HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED) ->
                Next.Halt(outcome.link)
            outcome is CloseOutcome.Stop -> Next.Wait(outcome.link)
            else -> Next.Wait(HostLink.Offline)
        }
    }

    /** `hello`, then the `events` subscription until it ends; never returns normally. */
    private suspend fun follow(
        session: EncryptedSession,
        gen: Long,
        trace: AttemptTrace,
    ): Nothing {
        val hello = session.call("hello", buildJsonObject {}, connector.timing.callMillis) as? JsonObject
            ?: malformed("hello answered without an object")
        if (hello.text("computerId") != host.id.computerId) {
            throw ProtocolException(ProtocolException.Kind.IdentityChanged, "Another computer answered")
        }
        events.helloAnswered()
        trace.mark(AttemptTrace.Phase.HELLO_COMPLETED)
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
            if (!consume(subscription, gen, trace)) throw IOException("The host ended the events stream")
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
        trace: AttemptTrace,
    ): Boolean {
        for (event in subscription.events) {
            if (trace.collecting) trace.event(event.plaintextBytes)
            when (val result = roster.apply(event.body)) {
                RosterResult.Loading -> update(gen) { it.copy(rosterReady = false) }
                is RosterResult.Ready -> {
                    events.rosterReady()
                    if (trace.collecting) trace.ready()
                    update(gen) { it.copy(bots = result.bots, rosterReady = true) }
                }
                RosterResult.ResyncRequested -> return true
            }
        }
        return false
    }

    private fun outcomeOf(error: Exception): CloseOutcome =
        when (error) {
            is ChannelClosed -> policy.onClose(error.code)
            is HostRejected -> error.closeCode?.let { sided(policy.onClose(it), error) } ?: CloseOutcome.Backoff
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

        /** A host from before 2.58.1 says no version: it is the one to update (remote-relay section 6.2). */
        fun sided(
            outcome: CloseOutcome,
            error: HostRejected,
        ): CloseOutcome {
            val update = (outcome as? CloseOutcome.Stop)?.link is HostLink.UpdateNeeded
            val hostSide = CloseOutcome.Stop(HostLink.UpdateNeeded(UpdateSide.HOST))
            return if (update && error.hostVersion == null) hostSide else outcome
        }
    }
}
