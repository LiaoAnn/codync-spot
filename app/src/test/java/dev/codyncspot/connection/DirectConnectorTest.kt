package dev.codyncspot.connection

import dev.codyncspot.protocol.DeviceKey
import dev.codyncspot.protocol.ProtocolException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class DirectConnectorTest {
    private val deviceKey = DeviceKey(ByteArray(32) { 4 })
    private val timing = ConnectionTiming()

    /** A normal (not pairing) connection to [host] at [urls]; its session's reader runs on [scope]. */
    private suspend fun DirectConnector.connectTo(
        host: FakeHost,
        urls: List<String>,
        scope: CoroutineScope,
    ) = connect(HostTarget(host.computerId, host.signKey, urls), deviceKey, pair = false, scope = scope)

    /** Why connecting failed; a failing connect never starts a session reader, so its scope stays unused. */
    private suspend fun DirectConnector.failureTo(
        host: FakeHost,
        vararg urls: String,
    ): Throwable? =
        runCatching { connectTo(host, urls.toList(), CoroutineScope(EmptyCoroutineContext)) }.exceptionOrNull()

    @Test
    fun theFirstFinishedHandshakeWinsNotTheFirstSocketAndTheOthersAreClosed() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val slow = "http://lan.test:1"
        val fast = "http://tailnet.test:2"
        val connector = DirectConnector(FakeDialer(mapOf(slow to host, fast to host)), timing)
        val session = async { connector.connectTo(host, listOf(slow, fast), backgroundScope) }
        val first = host.accept()
        val second = host.accept()
        val (upgradedOnly, answering) = if (first.pipe.url == slow) first to second else second to first
        upgradedOnly.receiveWire()
        answering.handshake()
        val won = session.await()
        runCurrent()
        assertEquals(slow, upgradedOnly.pipe.url)
        assertTrue("the loser is closed", upgradedOnly.pipe.deviceClosed != null)
        assertNull("the winner stays open", answering.pipe.deviceClosed)
        won.close()
    }

    @Test
    fun whenBothHandshakesFinishOnlyOneSessionLivesAndTheOtherSocketIsClosed() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val urls = listOf("http://a.test:1", "http://b.test:2")
        val connector = DirectConnector(FakeDialer(urls.associateWith { host }), timing)
        val session = async { connector.connectTo(host, urls, backgroundScope) }
        val sides = listOf(host.accept(), host.accept())
        // One handshake at a time (#82): past the grace, both addresses are handshaking.
        advanceTimeBy(timing.handshakeGraceMillis + 1)
        sides.forEach { it.handshake() }
        val won = session.await()
        runCurrent()
        assertEquals("exactly one stays open", 1, sides.count { it.pipe.deviceClosed == null })
        won.close()
        runCurrent()
        assertTrue(sides.all { it.pipe.deviceClosed != null })
    }

    @Test
    fun cancellingMidRaceClosesEverySocket() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val urls = listOf("http://a.test:1", "http://b.test:2")
        val connector = DirectConnector(FakeDialer(urls.associateWith { host }), timing)
        val session = async { connector.connectTo(host, urls, backgroundScope) }
        val sides = listOf(host.accept(), host.accept())
        sides.forEach { it.receiveWire() }
        session.cancel()
        runCurrent()
        assertTrue(sides.all { it.pipe.deviceClosed != null })
    }

    @Test
    fun nothingAnsweringIsAnIOExceptionAndSilenceRunsOutAtTheRaceDeadline() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        assertTrue(DirectConnector(FakeDialer(emptyMap()), timing).failureTo(host, "http://a.test:1") is IOException)

        val silent = DirectConnector(FakeDialer(emptyMap(), silent = setOf("http://b.test:1")), timing)
        val attempt = async { silent.failureTo(host, "http://b.test:1") }
        advanceTimeBy(timing.raceMillis - 1)
        assertTrue(attempt.isActive)
        advanceTimeBy(2)
        assertTrue(attempt.await() is DeadlineExceeded)
    }

    @Test
    fun aHostThatDoesntWelcomeInTimeFailsThatAddress() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val connector = DirectConnector(
            FakeDialer(mapOf("http://a.test:1" to host)),
            timing.copy(welcomeMillis = 1_000),
        )
        val attempt = async { connector.failureTo(host, "http://a.test:1") }
        val side = host.accept()
        side.receiveWire()
        advanceTimeBy(1_001)
        assertTrue(attempt.await() is DeadlineExceeded)
        runCurrent()
        assertTrue(side.pipe.deviceClosed != null)
    }

    @Test
    fun theHostsOwnAnswerIsReportedOverAnAddressThatDidntAnswer() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val connector = DirectConnector(FakeDialer(mapOf("http://a.test:1" to host)), timing)
        val attempt = async { connector.failureTo(host, "http://down.test:1", "http://a.test:1") }
        val side = host.accept()
        side.receiveWire()
        side.reject("revoked", 4003)
        val error = attempt.await()
        assertTrue(error is HostRejected)
        assertEquals("revoked", (error as HostRejected).code)
    }

    @Test
    fun aWrongKeyOnAnyAddressEndsTheRaceAtOnce() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val connector = DirectConnector(
            FakeDialer(mapOf("http://a.test:1" to host), silent = setOf("http://b.test:1")),
            timing,
        )
        val attempt = async { connector.failureTo(host, "http://a.test:1", "http://b.test:1") }
        host.accept().handshake(signSeed = ByteArray(32) { 8 })
        runCurrent()
        assertEquals(ProtocolException.Kind.IdentityChanged, (attempt.await() as ProtocolException).kind)
    }

    @Test
    fun channelUrlsAreTheHostRootsChannelPath() {
        assertEquals("http://h.test:19222/channel?v=1", channelUrl("http://h.test:19222"))
        assertEquals("https://h.test/channel?v=1", channelUrl("https://h.test/"))
        assertNull(channelUrl("codync://pair"))
    }
}
