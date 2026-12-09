package dev.codyncspot.connection

import dev.codyncspot.data.HostConnection
import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.data.SystemClock
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairingState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * End to end against this worktree's two throwaway test hosts (`./dev/testhost`, codync-host v2.58.3), never a real
 * host. Opt in with `CODYNC_SPOT_E2E=1` inside the dev container; skipped otherwise (a skip is not a pass).
 *
 * The pairing link, its code and the check code stay in memory: nothing here prints them, and failure messages are
 * fixed text. It restarts both test hosts (each start is a new, empty host).
 */
class TestHostE2ETest {
    private val admin = OkHttpClient.Builder().readTimeout(90, TimeUnit.SECONDS).build()
    private val seed = ByteArray(32).also(SecureRandom()::nextBytes)

    private class TestHost(
        val admin: String,
    )

    private fun hosts(): List<TestHost> {
        assumeTrue("set CODYNC_SPOT_E2E=1 in the dev container to run", System.getenv("CODYNC_SPOT_E2E") == "1")
        val one = System.getenv("CODYNC_TESTHOST_ADMIN")
        val two = System.getenv("CODYNC_TESTHOST2_ADMIN")
        assertTrue("both test host admin URLs are set", !one.isNullOrBlank() && !two.isNullOrBlank())
        return listOf(TestHost(one!!), TestHost(two!!))
    }

    private fun call(
        host: TestHost,
        method: String,
        path: String,
    ): String {
        val request = Request
            .Builder()
            .url(host.admin + path)
            .apply { if (method == "POST") post(ByteArray(0).toRequestBody()) }
            .build()
        admin.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            // Fixed text only: the body of /pair holds the link.
            assertTrue("a test host admin request failed", response.isSuccessful)
            return body
        }
    }

    private suspend fun ready(host: TestHost) =
        withContext(Dispatchers.IO) {
            withTimeout(120_000) {
                while (true) {
                    val ok = runCatching {
                        admin.newCall(
                            Request.Builder().url(host.admin + "/health").build(),
                        ).execute().use { it.isSuccessful }
                    }
                    if (ok.getOrDefault(false)) break
                    Thread.sleep(1_000)
                }
            }
        }

    /** Pairs with [host] through the real pairing channel; the computer's approval comes from its CLI. */
    private suspend fun pair(host: TestHost): Pair<PairedHost, String> {
        // `codync-host pair --json` prints the JSON on its first line; a tip about reaching the host may follow.
        val output = withContext(Dispatchers.IO) { call(host, "POST", "/pair") }
        val pairing = Json.parseToJsonElement(output.lineSequence().first { it.startsWith("{") }) as JsonObject
        val link = pairing.getValue("pairingUrl").jsonPrimitive.content
        val check = CompletableDeferred<String>()
        val result = coroutineScope {
            // Like the person at the computer: once the Spot shows the code, approve it as soon as the computer asks
            // (the question appears only when the `pair` request has arrived).
            val approver = launch(Dispatchers.IO) { approve(host, check.await()) }
            try {
                PairerImpl().pair(link, seed) { state ->
                    if (state is PairingState.AwaitingApproval) check.complete(state.checkCode)
                }
            } finally {
                approver.cancel()
            }
        }
        assertTrue("paired", result is PairResult.Paired)
        return (result as PairResult.Paired).host to check.await()
    }

    private suspend fun approve(
        host: TestHost,
        code: String,
    ) {
        withTimeout(60_000) {
            while (true) {
                val request = Request
                    .Builder()
                    .url("${host.admin}/approve/$code")
                    .post(ByteArray(0).toRequestBody())
                    .build()
                // The body may name the code: it is never read here.
                if (admin.newCall(request).execute().use { it.isSuccessful }) break
                delay(500)
            }
        }
    }

    private suspend fun HostConnection.until(
        what: String,
        millis: Long = 60_000,
        predicate: (HostSnapshot) -> Boolean,
    ): HostSnapshot =
        try {
            withTimeout(millis) { status.first(predicate) }
        } catch (error: Exception) {
            throw AssertionError("timed out waiting for: $what (now ${status.value.link})", error)
        }

    @Test
    fun pairsConnectsFollowsBotsAndSurvivesTheOtherHostGoingAway() =
        runBlocking {
            val (one, two) = hosts()
            for (host in listOf(one, two)) {
                call(host, "POST", "/restart")
                ready(host)
            }
            val (pairedOne, checkOne) = pair(one)
            val (pairedTwo, checkTwo) = pair(two)
            assertNotEquals("two independent identities", pairedOne.id, pairedTwo.id)

            // The helper's access log saw the real approvals, and names neither check code.
            val logs = call(one, "GET", "/logs") + call(two, "GET", "/logs")
            assertTrue("approvals are logged", logs.contains("POST /approve/<redacted> 200"))
            assertFalse("no check code in the logs", Regex("/approve/[0-9]").containsMatchIn(logs))
            assertTrue("both pairings showed a check code", checkOne.length == 6 && checkTwo.length == 6)

            val factory = HostConnectionFactoryImpl(SystemClock)
            val a = factory.create(pairedOne, seed)
            val b = factory.create(pairedTwo, seed)
            try {
                a.start()
                b.start()
                a.until("host 1 connected, roster caught up") { it.link == HostLink.Connected && it.rosterReady }
                b.until("host 2 connected, roster caught up") { it.link == HostLink.Connected && it.rosterReady }
                assertTrue(a.status.value.lastSeenMillis != null)
                // A new host may come with bots of its own: count from what each showed first.
                val startA = a.status.value.bots.size
                val startB = b.status.value.bots.size
                println("E2E: both connected; bots at start: host 1 = $startA, host 2 = $startB")

                call(two, "POST", "/fake-bot")
                b.until("host 2 shows its new bot") { it.bots.size == startB + 1 }
                assertEquals("host 1 is untouched", startA, a.status.value.bots.size)
                assertTrue(b.status.value.bots.all { it.key.host == pairedTwo.id })
                assertTrue(a.status.value.bots.all { it.key.host == pairedOne.id })

                val stopped = System.nanoTime()
                call(two, "POST", "/stop")
                b.until("host 2 offline within 45 s", 45_000) { it.link == HostLink.Offline }
                println("E2E: host 2 stopped -> Offline after ${(System.nanoTime() - stopped) / 1_000_000} ms")
                assertEquals("host 2 keeps its last bots", startB + 1, b.status.value.bots.size)
                assertEquals(HostLink.Connected, a.status.value.link)
                call(one, "POST", "/fake-bot")
                a.until("host 1 still follows its bots") { it.bots.size == startA + 1 }
                println("E2E: host 1 still connected and updated while host 2 was down")

                // A start is a new host with a new identity: this pairing is gone.
                call(two, "POST", "/start")
                ready(two)
                val after = b.until("host 2 needs pairing again", 90_000) { it.link is HostLink.NeedsPairing }
                println("E2E: restarted host 2 -> ${after.link}")
                assertEquals(HostLink.Connected, a.status.value.link)
            } finally {
                a.stop()
                b.stop()
            }
        }
}
