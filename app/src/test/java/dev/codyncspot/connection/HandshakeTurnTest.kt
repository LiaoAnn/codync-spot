package dev.codyncspot.connection

import dev.codyncspot.protocol.DeviceKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/**
 * #82: every address is dialled at once, but a host's handshakes (the slow crypto on the Spot) run one at a time while
 * the current one is going well: the next starts when it fails, or after the grace.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HandshakeTurnTest {
    private val deviceKey = DeviceKey(ByteArray(32) { 4 })
    private val timing = ConnectionTiming()
    private val urls = listOf("http://lan.test:1", "http://tailnet.test:2", "http://name.test:3")

    private class Counting : ConnectionEvents {
        var opened = 0
        var failed = 0
        var secured = 0

        override fun socketOpened() {
            opened++
        }

        override fun attemptFailed() {
            failed++
        }

        override fun secured(
            helloMillis: Long,
            finishMillis: Long,
        ) {
            secured++
        }
    }

    private fun TestScope.race(
        host: FakeHost,
        events: ConnectionEvents,
    ) = async {
        DirectConnector(FakeDialer(urls.associateWith { host }), timing).connect(
            HostTarget(host.computerId, host.signKey, urls),
            deviceKey,
            pair = false,
            scope = backgroundScope,
            events = events,
        )
    }

    private suspend fun FakeHost.sides() = List(urls.size) { accept() }

    private fun List<HostSide>.saidHello() = filter { !it.pipe.toHost.isEmpty }

    @Test
    fun aHealthyStartDoesOneHandshakeNotOnePerAddress() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val events = Counting()
        val session = race(host, events)
        val sides = host.sides()
        runCurrent()
        assertEquals("every address dialled and open", 3, events.opened)
        val talking = sides.saidHello()
        assertEquals("one handshake at a time", 1, talking.size)
        talking.single().handshake()
        val won = session.await()
        runCurrent()
        assertEquals(1, events.secured)
        assertTrue(
            "no other handshake started",
            (sides - talking.single()).none { it.pipe.toHost.tryReceive().isSuccess },
        )
        won.close()
    }

    @Test
    fun aFailedHandshakeHandsTheTurnOverAtOnce() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val events = Counting()
        val session = race(host, events)
        val sides = host.sides()
        runCurrent()
        val first = sides.saidHello().single()
        first.receiveWire()
        first.reject("rateLimited", 4008)
        runCurrent()
        val next = (sides - first).saidHello()
        assertEquals("the next address starts without waiting", 1, next.size)
        assertTrue(currentTime < timing.handshakeGraceMillis)
        next.single().handshake()
        session.await().close()
        assertEquals(1, events.failed)
    }

    @Test
    fun aStalledHandshakeCostsOnlyTheGrace() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val session = race(host, Counting())
        val sides = host.sides()
        runCurrent()
        val stalled = sides.saidHello().single()
        advanceTimeBy(timing.handshakeGraceMillis - 1)
        assertEquals(listOf(stalled), sides.saidHello())
        advanceTimeBy(2)
        val others = (sides - stalled).saidHello()
        assertEquals("the others start after the grace", 2, others.size)
        others.first().handshake()
        session.await().close()
    }
}
