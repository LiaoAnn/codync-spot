package dev.codyncspot.connection

import dev.codyncspot.data.CachedRoster
import dev.codyncspot.data.CredentialStore
import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.data.RosterCache
import dev.codyncspot.data.SpotRepository
import dev.codyncspot.data.SystemClock
import dev.codyncspot.fake.FakePairingInbox
import dev.codyncspot.fake.InMemoryCredentialStore
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.protocol.DeviceKey
import dev.codyncspot.spot.SpotRepositoryImpl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * Startup timing against this worktree's two throwaway test hosts (#82). JVM numbers on the dev VM, NOT the Spot:
 * only the before/after ratio means anything. Opt in with `CODYNC_SPOT_E2E=1 CODYNC_SPOT_BENCH=1` inside the dev
 * container. Prints only milliseconds and counts (no link, code, address or name).
 */
class StartupBenchE2ETest {
    private val admin = OkHttpClient.Builder().readTimeout(90, TimeUnit.SECONDS).build()

    private fun hosts(): List<String> {
        assumeTrue("set CODYNC_SPOT_E2E=1 to run", System.getenv("CODYNC_SPOT_E2E") == "1")
        assumeTrue("set CODYNC_SPOT_BENCH=1 to run", System.getenv("CODYNC_SPOT_BENCH") == "1")
        val one = System.getenv("CODYNC_TESTHOST_ADMIN")
        val two = System.getenv("CODYNC_TESTHOST2_ADMIN")
        assertTrue("both test host admin URLs are set", !one.isNullOrBlank() && !two.isNullOrBlank())
        return listOf(one!!, two!!)
    }

    private fun call(
        host: String,
        path: String,
        post: Boolean = true,
    ): String {
        val request = Request.Builder().url(host + path).apply { if (post) post(ByteArray(0).toRequestBody()) }.build()
        admin.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            assertTrue("a test host admin request failed", response.isSuccessful)
            return body
        }
    }

    private suspend fun ready(host: String) =
        withContext(Dispatchers.IO) {
            withTimeout(120_000) {
                while (!runCatching { call(host, "/health", post = false) }.isSuccess) Thread.sleep(500)
            }
        }

    private suspend fun pair(
        host: String,
        seed: ByteArray,
    ): PairedHost {
        val output = withContext(Dispatchers.IO) { call(host, "/pair") }
        val fields = Json.parseToJsonElement(output.lineSequence().first { it.startsWith("{") }) as JsonObject
        val link = fields.getValue("pairingUrl").jsonPrimitive.content
        val check = CompletableDeferred<String>()
        val result = coroutineScope {
            val approver = launch(Dispatchers.IO) {
                val code = check.await()
                withTimeout(60_000) {
                    while (!runCatching { call(host, "/approve/$code") }.isSuccess) delay(200)
                }
            }
            try {
                PairerImpl().pair(link, seed) { if (it is PairingState.AwaitingApproval) check.complete(it.checkCode) }
            } finally {
                approver.cancel()
            }
        }
        assertTrue("paired", result is PairResult.Paired)
        return (result as PairResult.Paired).host
    }

    private data class Run(
        val startCallMs: Double,
        val botsShownMs: Double,
        val liveMs: Double,
    )

    /** One cold-ish app start: a new repository (new OkHttp client, connections) over the same saved credentials. */
    private fun measure(repository: SpotRepository): Run {
        val t0 = System.nanoTime()
        repository.start()
        val startCall = System.nanoTime() - t0
        var botsShown: Long? = null
        val deadline = t0 + TimeUnit.SECONDS.toNanos(60)
        try {
            while (System.nanoTime() < deadline) {
                val state: SpotState = repository.state.value
                val now = System.nanoTime() - t0
                if (botsShown == null && state.hosts.isNotEmpty() && state.hosts.all { it.bots.isNotEmpty() }) {
                    botsShown = now
                }
                if (state.hosts.isNotEmpty() && state.hosts.all { it.link == HostLink.Connected && it.rosterReady }) {
                    return Run(startCall.ms, (botsShown ?: now).ms, now.ms)
                }
                Thread.sleep(0, 200_000)
            }
            throw AssertionError("both hosts did not come up within 60 s")
        } finally {
            repository.stop()
        }
    }

    private val Long.ms: Double get() = this / 1_000_000.0

    @Test
    fun startupToFirstBotsAndLiveRosters() =
        runBlocking {
            val (one, two) = hosts()
            // Cold costs first, before anything else in this JVM touches the classes.
            val okhttp = timed { OkHttpClient.Builder().build() }
            val seed = ByteArray(32).also(java.security.SecureRandom()::nextBytes)
            val deviceKeyCold = timed { DeviceKey(seed) }
            val deviceKeyWarm = timed { DeviceKey(seed) }
            val xwingCold = timed { dev.codyncspot.protocol.CryptoWarmup.run() }
            val cold = "okhttpInit=%.1fms deviceKeyCold=%.1fms deviceKeyWarm=%.2fms cryptoWarmup=%.1fms"
            println(
                "STARTUP BENCH (JVM, not the Spot): " + cold.format(okhttp, deviceKeyCold, deviceKeyWarm, xwingCold),
            )

            for (host in listOf(one, two)) {
                call(host, "/restart")
                ready(host)
                repeat(BOTS_PER_HOST) { call(host, "/fake-bot") }
            }
            val store = InMemoryCredentialStore()
            val deviceSeed = store.deviceSeed()
            store.saveHost(pair(one, deviceSeed))
            store.saveHost(pair(two, deviceSeed))

            // A pause between launches, as between real ones (and so the last launch's save is on disk).
            val runs = (0 until RUNS).map {
                Thread.sleep(PAUSE_MS)
                measure(newRepository(store))
            }
            runs.forEachIndexed { index, run ->
                println(
                    "STARTUP BENCH run=%d startCall=%.1fms botsShown=%.1fms allLive=%.1fms"
                        .format(index, run.startCallMs, run.botsShownMs, run.liveMs),
                )
            }
            val rest = runs.drop(1)
            println(
                "STARTUP BENCH median(runs 1..%d) startCall=%.1fms botsShown=%.1fms allLive=%.1fms".format(
                    rest.size,
                    rest.map { it.startCallMs }.median(),
                    rest.map { it.botsShownMs }.median(),
                    rest.map { it.liveMs }.median(),
                ),
            )
        }

    // After #82: the real saved-roster file and background work, as SpotApp wires them.
    private fun newRepository(store: CredentialStore): SpotRepository =
        SpotRepositoryImpl(
            store,
            HostConnectionFactoryImpl(SystemClock),
            PairerImpl(),
            FakePairingInbox(),
            SystemClock,
            rosterCache = cache,
            background = Dispatchers.IO,
        )

    // In memory: the file format uses Android's org.json, which this plain JVM test doesn't have
    // (AndroidRosterCacheTest covers the file under Robolectric). Measured here: the startup path, not the file read.
    private val cache =
        object : RosterCache {
            @Volatile var saved: Map<HostId, CachedRoster> = emptyMap()

            override fun load() = saved

            override fun save(rosters: Map<HostId, CachedRoster>) {
                saved = rosters
            }
        }

    private inline fun timed(block: () -> Unit): Double {
        val t = System.nanoTime()
        block()
        return (System.nanoTime() - t).ms
    }

    private fun List<Double>.median(): Double = sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }

    private companion object {
        const val RUNS = 9
        const val PAUSE_MS = 500L
        const val BOTS_PER_HOST = 3
    }
}
