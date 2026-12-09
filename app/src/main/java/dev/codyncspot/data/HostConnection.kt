package dev.codyncspot.data

import dev.codyncspot.model.HostSnapshot
import kotlinx.coroutines.flow.StateFlow

/** One host's encrypted connection and roster. Implemented by #17; one instance per host, independent of others. */
interface HostConnection {
    /** The host's link state and last roster. Starts at [dev.codyncspot.model.HostLink.Connecting]. */
    val status: StateFlow<HostSnapshot>

    /** Connect, and keep reconnecting by [ReconnectPolicy] until [stop]. */
    fun start()

    /** Disconnect and release everything (sockets, coroutines, timers). */
    fun stop()
}

/** Makes one [HostConnection] per paired host (#17), so #14 can merge them with fakes in tests. */
fun interface HostConnectionFactory {
    fun create(
        host: PairedHost,
        deviceSeed: ByteArray,
    ): HostConnection
}
