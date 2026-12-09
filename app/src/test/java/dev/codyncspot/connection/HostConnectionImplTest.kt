package dev.codyncspot.connection

import dev.codyncspot.data.CloseOutcome
import dev.codyncspot.data.HostConnection
import dev.codyncspot.data.ReconnectPolicy
import dev.codyncspot.fake.FakeClock
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.UpdateSide
import dev.codyncspot.roster.ReconnectPolicyImpl
import dev.codyncspot.roster.RosterImpl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class HostConnectionImplTest {
    private val url = "http://desk.test:19222"
    private val clock = FakeClock(1_000)

    /** A policy whose delay is always [delay] (the real one's jitter is #14's, tested there). */
    private class FixedPolicy(
        private val delay: Long = 5_000,
    ) : ReconnectPolicy {
        private val real = ReconnectPolicyImpl(FakeClock(), Random(1))
        val closes = mutableListOf<Int>()
        var connects = 0

        override fun nextDelayMillis() = delay

        override fun onConnected() {
            connects++
        }

        override fun onClose(code: Int): CloseOutcome = real.onClose(code).also { closes += code }
    }

    private fun TestScope.connection(
        host: FakeHost,
        policy: ReconnectPolicy = FixedPolicy(),
        dialer: SocketDialer = FakeDialer(mapOf(url to host)),
        urls: List<String> = listOf(url),
    ): HostConnection =
        HostConnectionFactoryImpl(
            clock = clock,
            dialer = dialer,
            rosterFactory = { RosterImpl(it) },
            reconnectFactory = { policy },
            context = StandardTestDispatcher(testScheduler),
        ).create(host.paired(*urls.toTypedArray()), ByteArray(32) { 9 })

    @Test
    fun connectsSaysHelloSubscribesFromZeroAndShowsTheRoster() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val connection = connection(host)
        assertEquals(HostLink.Connecting, connection.status.value.link)
        connection.start()
        val side = host.accept()
        val sub = side.serveUntilSubscribed(name = "Desk", device = "macmini")
        assertEquals("events", sub.text("sub"))
        assertEquals(0L, sub.body().number("since"))
        assertEquals("android", sub.body().text("client"))
        runCurrent()
        assertEquals(HostLink.Connected, connection.status.value.link)
        assertEquals("Desk", connection.status.value.host.name)
        assertEquals("macmini", connection.status.value.host.device)
        assertFalse(connection.status.value.rosterReady)

        clock.advance(500)
        side.event(sub, hostHello(rev = 3, catchUp = 1))
        side.event(sub, botEvent("b1", rev = 3, name = "Bot", status = "needsYou"))
        runCurrent()
        val snapshot = connection.status.value
        assertTrue(snapshot.rosterReady)
        assertEquals(listOf("b1"), snapshot.bots.map { it.key.botId })
        assertEquals(BotStatus.NEEDS_YOU, snapshot.bots.single().status)
        assertEquals(1_500L, snapshot.lastSeenMillis)
        connection.stop()
    }

    @Test
    fun aDroppedConnectionKeepsTheBotsGoesOfflineAndResumesFromTheAppliedRevision() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val policy = FixedPolicy(delay = 5_000)
        val connection = connection(host, policy)
        connection.start()
        val first = host.accept()
        val sub = first.serveUntilSubscribed()
        first.event(sub, hostHello(rev = 7, catchUp = 1))
        first.event(sub, botEvent("b1", rev = 7))
        runCurrent()
        assertTrue(connection.status.value.rosterReady)

        first.close(1001)
        runCurrent()
        assertEquals(HostLink.Offline, connection.status.value.link)
        assertEquals(listOf("b1"), connection.status.value.bots.map { it.key.botId })
        assertNull("no new attempt before the backoff delay", host.pending())

        advanceTimeBy(5_001)
        val second = host.accept()
        val again = second.serveUntilSubscribed()
        assertEquals(7L, again.body().number("since"))
        second.event(again, hostHello(rev = 7, catchUp = 0))
        runCurrent()
        assertEquals(HostLink.Connected, connection.status.value.link)
        assertEquals(listOf("b1"), connection.status.value.bots.map { it.key.botId })
        assertEquals(2, policy.connects)
        connection.stop()
    }

    @Test
    fun resyncCancelsTheOldStreamResetsAndSubscribesAgainFromZero() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val connection = connection(host)
        connection.start()
        val side = host.accept()
        val sub = side.serveUntilSubscribed()
        side.event(sub, hostHello(rev = 4, catchUp = 1))
        side.event(sub, botEvent("old", rev = 4))
        side.event(sub, buildJsonObject { put("type", "resync") })
        val cancelled = requireNotNull(side.receiveInner())
        val resubscribed = requireNotNull(side.receiveInner())
        assertEquals("the old stream is cancelled first", true, cancelled.containsKey("cancel"))
        assertEquals(sub.id(), cancelled.id())
        assertEquals("events", resubscribed.text("sub"))
        assertEquals(0L, resubscribed.body().number("since"))
        assertTrue(resubscribed.id() > sub.id())

        // A late event on the cancelled stream changes nothing; the new one rebuilds the list.
        side.event(sub, botEvent("ghost", rev = 5))
        side.event(resubscribed, hostHello(rev = 5, catchUp = 1))
        side.event(resubscribed, botEvent("new", rev = 5))
        runCurrent()
        assertEquals(listOf("new"), connection.status.value.bots.map { it.key.botId })
        connection.stop()
    }

    @Test
    fun closeCodesThatNeedPairingStopRetrying() = runTest(timeout = 15.seconds) {
        for ((code, loss) in listOf(
            4001 to PairingLoss.REVOKED,
            4003 to PairingLoss.REVOKED,
            4410 to PairingLoss.EXPIRED,
        )) {
            val host = FakeHost(1)
            val dialer = FakeDialer(mapOf(url to host))
            val connection = connection(host, dialer = dialer)
            connection.start()
            host.accept().apply { serveUntilSubscribed() }.close(code)
            advanceTimeBy(120_000)
            assertEquals(HostLink.NeedsPairing(loss), connection.status.value.link)
            assertEquals("close $code: no retry", 1, dialer.dialed.size)
            connection.stop()
        }
    }

    @Test
    fun unsignedRejectsShowTheLinkButKeepTrying() = runTest(timeout = 15.seconds) {
        val cases = listOf(
            Triple("unauthorized", null, HostLink.NeedsPairing(PairingLoss.REVOKED)),
            Triple("revoked", null, HostLink.NeedsPairing(PairingLoss.REVOKED)),
            Triple("unsupportedVersion", null, HostLink.UpdateNeeded(UpdateSide.HOST)),
            Triple("unsupportedVersion", "2.60.0", HostLink.UpdateNeeded(UpdateSide.APP)),
        )
        for ((code, version, link) in cases) {
            val host = FakeHost(1)
            val connection = connection(host)
            connection.start()
            val side = host.accept()
            side.receiveWire()
            side.reject(code, HostRejected(code, version).closeCode!!, version)
            runCurrent()
            assertEquals("$code/$version", link, connection.status.value.link)
            // Anyone at a stale address can send a reject before a signed welcome: try again after the backoff.
            advanceTimeBy(5_001)
            runCurrent()
            assertTrue("$code/$version: retried", host.pending() != null)
            connection.stop()
        }
    }

    @Test
    fun rapidStartStopNeverRunsTwoLoopsAtOnce() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val connection = connection(host)
        repeat(5) {
            connection.start()
            connection.stop()
        }
        connection.start()
        runCurrent()
        val side = host.accept()
        side.serveUntilSubscribed()
        runCurrent()
        assertNull("one live connection", host.pending())
        connection.stop()
    }

    @Test
    fun rekeyReconnectsAtOnceWithoutBackoff() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val connection = connection(host, FixedPolicy(delay = 60_000))
        connection.start()
        host.accept().apply { serveUntilSubscribed() }.close(4011)
        runCurrent()
        assertEquals(HostLink.Connecting, connection.status.value.link)
        host.accept().serveUntilSubscribed()
        connection.stop()
    }

    @Test
    fun aWelcomeNotSignedByThePinnedKeyNeedsPairingAndNeverTriesAnotherAddress() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val other = "http://other.test:19222"
        val dialer = FakeDialer(mapOf(url to host), silent = setOf(other))
        val connection = connection(host, dialer = dialer, urls = listOf(url, other))
        connection.start()
        val side = host.accept()
        side.handshake(signSeed = ByteArray(32) { 42 })
        advanceTimeBy(120_000)
        assertEquals(HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED), connection.status.value.link)
        assertEquals(2, dialer.dialed.size)
        assertEquals("the pairing must be redone, not retried", null, host.pending())
        connection.stop()
    }

    @Test
    fun aBrokenFrameIsAProtocolErrorClosedWith4002ThenBackoff() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val connection = connection(host)
        connection.start()
        val side = host.accept()
        side.serveUntilSubscribed()
        side.sendRaw("""{"t":"f","c":0,"d":"AAAAAAAAAAAAAAAAAAAAAAAA"}""")
        runCurrent()
        assertEquals(4002, side.pipe.deviceClosed)
        assertEquals(HostLink.Offline, connection.status.value.link)
        connection.stop()
    }

    @Test
    fun stopClosesTheSocketAndNothingChangesAfterwardsAndStartConnectsAgain() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val connection = connection(host)
        connection.start()
        connection.start()
        val side = host.accept()
        val sub = side.serveUntilSubscribed()
        runCurrent()
        assertNull("start twice is one connection", host.pending())
        connection.stop()
        connection.stop()
        runCurrent()
        assertTrue(side.pipe.deviceClosed != null)
        val before = connection.status.value
        side.event(sub, hostHello(rev = 1, catchUp = 1))
        side.event(sub, botEvent("late", rev = 1))
        advanceTimeBy(120_000)
        assertEquals(before, connection.status.value)
        assertNull(host.pending())

        connection.start()
        host.accept().serveUntilSubscribed()
        connection.stop()
    }

    @Test
    fun aHostThatEndsTheEventsStreamIsReconnected() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val connection = connection(host, FixedPolicy(delay = 1_000))
        connection.start()
        val side = host.accept()
        val sub = side.serveUntilSubscribed()
        side.sendInner(
            buildJsonObject {
                put("id", sub.id())
                put("end", true)
            },
        )
        runCurrent()
        assertEquals(HostLink.Offline, connection.status.value.link)
        advanceTimeBy(1_001)
        host.accept().serveUntilSubscribed()
        connection.stop()
    }

    @Test
    fun twoHostsAreIndependent() = runTest(timeout = 15.seconds) {
        val a = FakeHost(1)
        val b = FakeHost(2)
        val urlA = "http://a.test:1"
        val urlB = "http://b.test:2"
        val dialer = FakeDialer(mapOf(urlA to a, urlB to b))
        val one = connection(a, dialer = dialer, urls = listOf(urlA))
        val two = connection(b, dialer = dialer, urls = listOf(urlB))
        one.start()
        two.start()
        val sideA = a.accept()
        val sideB = b.accept()
        val subA = sideA.serveUntilSubscribed(name = "A")
        val subB = sideB.serveUntilSubscribed(name = "B")
        sideA.event(subA, hostHello(rev = 1, catchUp = 1))
        sideA.event(subA, botEvent("same", rev = 1, name = "on A"))
        sideB.event(subB, hostHello(rev = 1, catchUp = 1))
        sideB.event(subB, botEvent("same", rev = 1, name = "on B"))
        runCurrent()

        sideA.close(4003)
        sideB.event(subB, botEvent("same", rev = 2, name = "on B", status = "working"))
        runCurrent()
        assertEquals(HostLink.NeedsPairing(PairingLoss.REVOKED), one.status.value.link)
        assertEquals("on A", one.status.value.bots.single().name)
        assertEquals(HostLink.Connected, two.status.value.link)
        assertEquals("on B", two.status.value.bots.single().name)
        assertEquals(BotStatus.WORKING, two.status.value.bots.single().status)
        assertEquals(b.computerId, two.status.value.bots.single().key.host.computerId)
        assertTrue(sideB.pipe.deviceClosed == null)

        one.stop()
        runCurrent()
        assertTrue("stopping one never touches the other", sideB.pipe.deviceClosed == null)
        two.stop()
    }

    @Test
    fun aNormalConnectionSendsOnlyHelloEventsAndCancel() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val connection = connection(host)
        connection.start()
        val side = host.accept()
        val hello = side.handshake()
        assertNull("a normal hello has no pair flag", hello["pair"])
        val first = requireNotNull(side.receiveInner())
        assertEquals("hello", first.text("m"))
        connection.stop()
    }
}
