package dev.codyncspot.connection

import dev.codyncspot.data.PairResult
import dev.codyncspot.fake.FakeClock
import dev.codyncspot.model.HostId
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import dev.codyncspot.protocol.Base64Url
import dev.codyncspot.protocol.DeviceKey
import dev.codyncspot.protocol.PairingLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class PairerImplTest {
    private val url = "http://desk.test:19222"
    private val seed = ByteArray(32) { 5 }
    private val code = Base64Url.encode(ByteArray(16) { 3 })

    private fun link(
        host: FakeHost,
        version: String = "4",
        urls: String = url,
    ) = "codync://pair?v=$version&name=Desk&id=${host.computerId}&sk=${host.signKey}&code=$code&urls=" +
        URLEncoder.encode(urls, "UTF-8")

    private fun TestScope.pairer(dialer: SocketDialer) =
        PairerImpl(
            dialer = dialer,
            clock = FakeClock(77),
            context = StandardTestDispatcher(testScheduler),
        )

    @Test
    fun pairsAsksTheComputerThenConfirmsWithANormalConnection() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val states = mutableListOf<PairingState>()
        val result = async { pairer(FakeDialer(mapOf(url to host))).pair(link(host), seed) { states += it } }

        val pairing = host.accept()
        assertEquals(true, pairing.handshake()["pair"]?.let { it.toString() == "true" })
        val request = requireNotNull(pairing.receiveInner())
        assertEquals("pair", request.text("m"))
        assertEquals(code, request.body().text("code"))
        assertEquals("android", request.body().text("platform"))
        assertEquals(PairerImpl.DEVICE_NAME, request.body().text("name"))
        assertFalse("no account proof: a signed-out device", "certificate" in request.body())
        assertFalse("claim" in request.body())
        val check = PairingLink.parse(link(host)).pairCheck(DeviceKey(seed))
        assertEquals(listOf(PairingState.Contacting("Desk"), PairingState.AwaitingApproval("Desk", check)), states)
        pairing.ok(
            request,
            buildJsonObject {
                put("computerId", host.computerId)
                put("name", "Desk")
            },
        )
        pairing.close(4100)
        assertNull("nothing after pair, not even cancel", pairing.receiveInner())

        val normal = host.accept()
        assertNull(normal.handshake()["pair"])
        val hello = requireNotNull(normal.receiveInner())
        assertEquals("hello", hello.text("m"))
        normal.ok(
            hello,
            buildJsonObject {
                put("computerId", host.computerId)
                put("name", "Desk Mac")
                put("device", "macstudio")
            },
        )
        val paired = (result.await() as PairResult.Paired).host
        assertEquals(HostId(host.computerId), paired.id)
        assertEquals("Desk Mac", paired.name)
        assertEquals("macstudio", paired.device)
        assertEquals(host.signKey, paired.signKey)
        assertEquals(listOf(url), paired.urls)
        assertEquals(77L, paired.pairedAtMillis)
        runCurrent()
        assertTrue(pairing.pipe.deviceClosed != null && normal.pipe.deviceClosed != null)
    }

    private suspend fun TestScope.failureAfterPair(answer: suspend (HostSide, JsonObject) -> Unit): PairResult {
        val host = FakeHost(1)
        val result = async { pairer(FakeDialer(mapOf(url to host))).pair(link(host), seed) {} }
        val side = host.accept()
        side.handshake()
        answer(side, requireNotNull(side.receiveInner()))
        return result.await()
    }

    @Test
    fun the403sAreToldApartByTheHostsOwnMessages() = runTest(timeout = 15.seconds) {
        val cases = mapOf(
            PairerImpl.EXPIRED to PairFailure.EXPIRED,
            PairerImpl.IN_AN_ACCOUNT to PairFailure.IN_ACCOUNT,
            PairerImpl.DECLINED to PairFailure.DENIED,
            "Something new" to PairFailure.DENIED,
        )
        for ((message, failure) in cases) {
            val result = failureAfterPair { side, request ->
                side.err(request, 403, message)
                side.close(4001)
            }
            assertEquals(message, PairResult.Failed(failure), result)
        }
    }

    @Test
    fun aComputerThatDoesntAnswerInTimeIsDenied() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val result = async { pairer(FakeDialer(mapOf(url to host))).pair(link(host), seed) {} }
        val side = host.accept()
        side.handshake()
        requireNotNull(side.receiveInner())
        advanceTimeBy(ConnectionTiming().pairMillis + 1)
        assertEquals(PairResult.Failed(PairFailure.DENIED), result.await())
        assertNull("a pairing channel never sends cancel", side.receiveInner())
    }

    @Test
    fun rejectsAndClosesMapToTheirFailures() = runTest(timeout = 15.seconds) {
        val cases = listOf(
            Triple("pairingClosed", 4410, PairFailure.CLOSED),
            Triple("rateLimited", 4008, PairFailure.RATE_LIMITED),
            Triple("unsupportedVersion", 4400, PairFailure.UPDATE_NEEDED),
        )
        for ((code, close, failure) in cases) {
            val host = FakeHost(1)
            val result = async { pairer(FakeDialer(mapOf(url to host))).pair(link(host), seed) {} }
            val side = host.accept()
            side.receiveWire()
            side.reject(code, close)
            assertEquals(code, PairResult.Failed(failure), result.await())
        }
        val expired = failureAfterPair { side, _ -> side.close(4410) }
        assertEquals(PairResult.Failed(PairFailure.EXPIRED), expired)
    }

    @Test
    fun badLinksAndUnreachableHosts() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val pairer = pairer(FakeDialer(emptyMap()))
        assertEquals(PairResult.Failed(PairFailure.BAD_LINK), pairer.pair("https://example.test", seed) {})
        assertEquals(PairResult.Failed(PairFailure.UPDATE_NEEDED), pairer.pair(link(host, version = "3"), seed) {})
        val states = mutableListOf<PairingState>()
        assertEquals(PairResult.Failed(PairFailure.UNREACHABLE), pairer.pair(link(host), seed) { states += it })
        assertEquals(listOf(PairingState.Contacting("Desk")), states)
    }

    @Test
    fun anotherKeyAnsweringIsABadLinkAndNotPaired() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val result = async { pairer(FakeDialer(mapOf(url to host))).pair(link(host), seed) {} }
        host.accept().handshake(signSeed = ByteArray(32) { 99 })
        assertEquals(PairResult.Failed(PairFailure.BAD_LINK), result.await())
    }

    @Test
    fun aPairingTheNormalConnectionCantConfirmIsNotPaired() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val result = async { pairer(FakeDialer(mapOf(url to host))).pair(link(host), seed) {} }
        val pairing = host.accept()
        pairing.handshake()
        val request = requireNotNull(pairing.receiveInner())
        pairing.ok(
            request,
            buildJsonObject {
                put("computerId", host.computerId)
            },
        )
        pairing.close(4100)
        repeat(PairerImpl.CONFIRM_TRIES) {
            val normal = host.accept()
            normal.receiveWire()
            normal.reject("unauthorized", 4001)
        }
        assertEquals(PairResult.Failed(PairFailure.UNREACHABLE), result.await())
        assertNull("no more tries", host.pending())
    }

    @Test
    fun aConfirmationThatDropsOnceIsTriedAgain() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val result = async { pairer(FakeDialer(mapOf(url to host))).pair(link(host), seed) {} }
        val pairing = host.accept()
        pairing.handshake()
        val request = requireNotNull(pairing.receiveInner())
        pairing.ok(
            request,
            buildJsonObject {
                put("computerId", host.computerId)
            },
        )
        pairing.close(4100)
        host.accept().close(1006)
        val normal = host.accept()
        normal.handshake()
        val hello = requireNotNull(normal.receiveInner())
        normal.ok(
            hello,
            buildJsonObject {
                put("computerId", host.computerId)
            },
        )
        assertTrue(result.await() is PairResult.Paired)
    }

    @Test
    fun cancellingPropagatesAndClosesTheSocket() = runTest(timeout = 15.seconds) {
        val host = FakeHost(1)
        val result = async { pairer(FakeDialer(mapOf(url to host))).pair(link(host), seed) {} }
        val side = host.accept()
        side.handshake()
        requireNotNull(side.receiveInner())
        result.cancel()
        runCurrent()
        assertTrue(result.isCancelled)
        assertTrue(runCatching { result.await() }.exceptionOrNull() is CancellationException)
        assertTrue(side.pipe.deviceClosed != null)
    }
}
