package dev.codyncspot.connection

import dev.codyncspot.SpotPresentation
import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.data.SystemClock
import dev.codyncspot.fake.FakePairingInbox
import dev.codyncspot.fake.InMemoryCredentialStore
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.spot.SpotRepositoryImpl
import dev.codyncspot.storage.AndroidHostFilterStore
import dev.codyncspot.ui.hostselector.HostSelectorView
import dev.codyncspot.ui.shell.host
import dev.codyncspot.ui.shell.idle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.TimeUnit

/**
 * Opt-in, serial E2E against only this sandbox's two throwaway testhosts. Real pairing, repository and app views.
 * Links, approvals and credentials stay in memory; assertions/log lines never include them or host addresses.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HostSelectorIntegrationE2ETest {
    private val client = OkHttpClient.Builder().readTimeout(90, TimeUnit.SECONDS).build()
    private val credentials = InMemoryCredentialStore()

    private fun call(admin: String, path: String, post: Boolean = true): String {
        val request = Request.Builder().url(admin + path)
            .apply { if (post) post(ByteArray(0).toRequestBody()) }.build()
        client.newCall(request).execute().use {
            assertTrue("testhost admin request succeeded", it.isSuccessful)
            return it.body?.string().orEmpty()
        }
    }

    private suspend fun ready(admin: String) {
        withTimeout(120_000) {
            while (true) {
                val ok = runCatching { call(admin, "/health", post = false) }.isSuccess
                if (ok) return@withTimeout
                delay(500)
            }
        }
    }

    private suspend fun pair(admin: String): PairedHost {
        val output = call(admin, "/pair")
        val data = Json.parseToJsonElement(output.lineSequence().first { it.startsWith("{") }) as JsonObject
        val link = data.getValue("pairingUrl").jsonPrimitive.content
        val check = CompletableDeferred<String>()
        val result = coroutineScope {
            val approver = launch(Dispatchers.IO) {
                val code = check.await()
                withTimeout(60_000) {
                    while (true) {
                        val request = Request.Builder().url(admin + "/approve/" + code)
                            .post(ByteArray(0).toRequestBody()).build()
                        if (client.newCall(request).execute().use { it.isSuccessful }) break
                        delay(500)
                    }
                }
            }
            try {
                PairerImpl().pair(link, credentials.deviceSeed()) {
                    if (it is PairingState.AwaitingApproval) check.complete(it.checkCode)
                }
            } finally {
                approver.cancel()
            }
        }
        assertTrue("paired through the real channel", result is PairResult.Paired)
        return (result as PairResult.Paired).host
    }

    private suspend fun until(repository: SpotRepositoryImpl, predicate: (SpotState) -> Boolean): SpotState =
        withTimeout(60_000) { repository.state.first(predicate) }

    private fun choose(presentation: SpotPresentation, filter: HostFilter) {
        val screen = presentation.screen
        screen.requestSelector()
        idle(60)
        assertTrue("selector opens in the production shell", screen.selectorOpen)
        val menu = screen.selector.view as HostSelectorView
        // The real rows are ordered All + the complete paired-host list. Use the stable host order, not labels.
        val at = if (filter == HostFilter.All) {
            0
        } else {
            val id = (filter as HostFilter.Single).hostId
            credentials.hosts().indexOfFirst { it.id == id } + 1
        }
        assertTrue("requested row exists", at in menu.rows.indices)
        menu.rows[at].performClick()
        idle(60)
        assertEquals("scope changed", filter, screen.selection.filter)
    }

    @Test fun allSingleRestoreAndOneOfflineThroughRealConnections() = runBlocking {
        val (a, b) = pairedAdmins()
        val repository = SpotRepositoryImpl(
            credentials,
            HostConnectionFactoryImpl(SystemClock),
            PairerImpl(),
            FakePairingInbox(),
            SystemClock,
        )
        val context = RuntimeEnvironment.getApplication()
        val filterStore = AndroidHostFilterStore(context)
        filterStore.save(HostFilter.All).getOrThrow()
        var presentation = SpotPresentation(context, SystemClock, filterStore)
        var activity: android.app.Activity? = null
        try {
            repository.start()
            val initial = until(
                repository,
            ) { it.hosts.size == 2 && it.hosts.all { h -> h.link == HostLink.Connected && h.rosterReady } }
            val startA = initial.hosts[0].bots.size
            val startB = initial.hosts[1].bots.size
            repeat(5) { call(a, "/fake-bot") }
            call(b, "/fake-bot")
            val loaded = until(
                repository,
            ) { it.hosts[0].bots.size == startA + 5 && it.hosts[1].bots.size == startB + 1 }
            presentation.bind(loaded)
            presentation.screen.onCancelPairing = { repository.cancelPairing() }
            activity = host(presentation.screen)
            assertEquals(
                "All includes both real rosters",
                startA + startB + 6,
                presentation.screen.selection.projection.bots.size,
            )
            val selected = HostFilter.Single(loaded.hosts[1].host.id)
            choose(presentation, selected)
            assertEquals(
                "Single contains only host two",
                startB + 1,
                presentation.screen.selection.projection.bots.size,
            )
            assertTrue("filter never disconnects host one", repository.state.value.hosts[0].link == HostLink.Connected)
            presentation.screen.setForeground(false)
            activity.finish()
            presentation = SpotPresentation(context, SystemClock, AndroidHostFilterStore(context))
            presentation.bind(loaded)
            activity = host(presentation.screen)
            assertEquals("new store and presentation restore Single", selected, presentation.screen.selection.filter)
            assertEquals(startB + 1, presentation.screen.selection.projection.bots.size)
            checkOffline(presentation, repository, a to b, startA to startB)
            println("Selector E2E: All, Single, persistent restore, offline cache and independent live updates passed")
        } finally {
            presentation.screen.setForeground(false)
            activity?.finish()
            repository.stop()
            call(b, "/start")
            ready(b)
        }
    }
    private suspend fun pairedAdmins(): Pair<String, String> {
        assumeTrue("opt in to sandbox-only E2E", System.getenv("CODYNC_SPOT_E2E") == "1")
        val one = System.getenv("CODYNC_TESTHOST_ADMIN")
        val two = System.getenv("CODYNC_TESTHOST2_ADMIN")
        assertTrue("both sandbox testhosts configured", !one.isNullOrBlank() && !two.isNullOrBlank())
        val a = one!!
        val b = two!!
        for (admin in listOf(a, b)) {
            call(admin, "/restart")
            ready(admin)
            credentials.saveHost(pair(admin))
        }
        return a to b
    }

    private suspend fun checkOffline(
        presentation: SpotPresentation,
        repository: SpotRepositoryImpl,
        admins: Pair<String, String>,
        initialCounts: Pair<Int, Int>,
    ) {
        val (a, b) = admins
        val (startA, startB) = initialCounts
        call(b, "/stop")
        val offline = until(repository) { it.hosts[1].link == HostLink.Offline }
        val selected = HostFilter.Single(offline.hosts[1].host.id)
        presentation.bind(offline)
        idle(60)
        assertEquals("offline selection survives", selected, presentation.screen.selection.filter)
        assertEquals("offline cached bots remain", startB + 1, presentation.screen.selection.projection.bots.size)
        choose(presentation, HostFilter.All)
        assertEquals("All reports the offline host", 1, presentation.screen.selection.projection.health.offline)
        assertEquals("other host remains live", HostLink.Connected, repository.state.value.hosts[0].link)
        call(a, "/fake-bot")
        val newer = until(repository) { it.hosts[0].bots.size == startA + 6 }
        presentation.bind(newer)
        idle(60)
        assertEquals(
            "live host still updates while its peer is offline",
            startA + startB + 7,
            presentation.screen.selection.projection.bots.size,
        )
    }
}
