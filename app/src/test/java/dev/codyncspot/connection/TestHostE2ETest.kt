package dev.codyncspot.connection

import dev.codyncspot.data.HostConnection
import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.data.SystemClock
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairingState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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
        val pairing = Json.parseToJsonElement(withContext(Dispatchers.IO) { call(host, "POST", "/pair") }) as JsonObject
        val link = pairing.getValue("pairingUrl").jsonPrimitive.content
        var check: String? = null
        val result = PairerImpl().pair(link, seed) { state ->
            if (state is PairingState.AwaitingApproval) {
                check = state.checkCode
                call(host, "POST", "/approve/${state.checkCode}")
            }
        }
        assertTrue("paired", result is PairResult.Paired)
        return (result as PairResult.Paired).host to requireNotNull(check)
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
                a.until("host 1 connected with an empty roster") { it.link == HostLink.Connected && it.rosterReady }
                b.until("host 2 connected with an empty roster") { it.link == HostLink.Connected && it.rosterReady }
                assertEquals(0, a.status.value.bots.size)
                assertTrue(a.status.value.lastSeenMillis != null)

                call(two, "POST", "/fake-bot")
                b.until("host 2 shows its new bot") { it.bots.size == 1 }
                assertEquals("host 1 is untouched", 0, a.status.value.bots.size)
                assertEquals(pairedTwo.id, b.status.value.bots.single().key.host)

                call(two, "POST", "/stop")
                b.until("host 2 offline within 45 s", 45_000) { it.link == HostLink.Offline }
                assertEquals("host 2 keeps its last bots", 1, b.status.value.bots.size)
                assertEquals(HostLink.Connected, a.status.value.link)
                call(one, "POST", "/fake-bot")
                a.until("host 1 still follows its bots") { it.bots.size == 1 }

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
