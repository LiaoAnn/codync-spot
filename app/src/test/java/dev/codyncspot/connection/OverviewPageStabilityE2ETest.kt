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
import dev.codyncspot.ui.shell.ShellRoute
import dev.codyncspot.ui.shell.host
import dev.codyncspot.ui.shell.idle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
 * #84 end to end, opt-in (CODYNC_SPOT_E2E=1), against only this sandbox's two throwaway testhosts: the production
 * shell follows every live roster snapshot the way MainActivity does, and the overview stays on page 1 while bots are
 * added, change status, and a computer goes offline and comes back. Links and credentials stay in memory.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OverviewPageStabilityE2ETest {
    private val client = OkHttpClient.Builder().readTimeout(90, TimeUnit.SECONDS).build()
    private val credentials = InMemoryCredentialStore()
    private var binds = 0
    private val statusesSeen = mutableSetOf<String>()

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
            while (!runCatching { call(admin, "/health", post = false) }.isSuccess) delay(500)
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

    /** Binds every new snapshot (as MainActivity's collector does) until [done]; page 1 after each one. */
    private suspend fun follow(
        presentation: SpotPresentation,
        repository: SpotRepositoryImpl,
        step: String,
        timeoutMs: Long = 60_000,
        done: (SpotState) -> Boolean,
    ): SpotState = withTimeout(timeoutMs) {
        var last: SpotState? = null
        while (true) {
            val now = repository.state.value
            if (now !== last) {
                last = now
                presentation.bind(now)
                binds++
                now.hosts.flatMap { it.bots }.forEach { statusesSeen += it.status.name }
                idle(60)
                val screen = presentation.screen
                assertEquals("$step: route stays on page 1", 0, (screen.route as ShellRoute.Overview).pageIndex)
                assertEquals("$step: pager stays on page 1", 0, screen.overviewPager.currentIndex)
            }
            if (done(now)) break
            delay(100)
        }
        last!!
    }

    private fun bothLive(state: SpotState) =
        state.hosts.size == 2 && state.hosts.all { it.link == HostLink.Connected && it.rosterReady }

    /** Both throwaway testhosts restarted empty and paired; credentials stay in memory. */
    private suspend fun pairedAdmins(): Pair<String, String> {
        assumeTrue("opt in to sandbox-only E2E", System.getenv("CODYNC_SPOT_E2E") == "1")
        val a = System.getenv("CODYNC_TESTHOST_ADMIN")
        val b = System.getenv("CODYNC_TESTHOST2_ADMIN")
        assertTrue("both sandbox testhosts configured", !a.isNullOrBlank() && !b.isNullOrBlank())
        for (admin in listOf(a!!, b!!)) {
            call(admin, "/restart")
            ready(admin)
            credentials.saveHost(pair(admin))
        }
        return a to b
    }

    @Test fun overviewStaysOnPageOneThroughLiveUpdatesAndAReconnect() = runBlocking {
        val (a, b) = pairedAdmins()
        val repository = SpotRepositoryImpl(
            credentials,
            HostConnectionFactoryImpl(SystemClock),
            PairerImpl(),
            FakePairingInbox(),
            SystemClock,
        )
        val context = RuntimeEnvironment.getApplication()
        AndroidHostFilterStore(context).save(HostFilter.All).getOrThrow()
        val presentation = SpotPresentation(context, SystemClock, AndroidHostFilterStore(context))
        var activity: android.app.Activity? = null
        try {
            repository.start()
            val initial = withTimeout(60_000) {
                while (!bothLive(repository.state.value)) delay(100)
                repository.state.value
            }
            val startA = initial.hosts[0].bots.size
            val startB = initial.hosts[1].bots.size
            repeat(4) { call(a, "/fake-bot") }
            repeat(4) { call(b, "/fake-bot") }
            presentation.bind(repository.state.value)
            activity = host(presentation.screen)
            follow(presentation, repository, "adding bots") {
                it.hosts[0].bots.size == startA + 4 && it.hosts[1].bots.size == startB + 4
            }
            // Let the fake agents start up and report status while the overview stays put.
            val settleUntil = System.currentTimeMillis() + 8_000
            follow(presentation, repository, "status updates") { System.currentTimeMillis() > settleUntil }
            call(b, "/fake-bot")
            follow(presentation, repository, "a new bot on computer 2") { it.hosts[1].bots.size == startB + 5 }
            offlineAndBack(presentation, repository, listOf(a, b))
        } finally {
            presentation.screen.setForeground(false)
            activity?.finish()
            repository.stop()
            // Cleanup must not hide the test's own failure.
            for (admin in listOf(a, b)) runCatching { call(admin, "/start") }
        }
    }

    /**
     * The computer whose bot opens page 1 stops (its bots sort last, so the old anchor followed them to page 2) and
     * starts again (a new, empty host: it comes back as NeedsPairing).
     */
    private suspend fun offlineAndBack(
        presentation: SpotPresentation,
        repository: SpotRepositoryImpl,
        admins: List<String>,
    ) {
        val firstOnPage = presentation.screen.selection.projection.pages[0].slots.first()!!.key
        val at = repository.state.value.hosts.indexOfFirst { it.host.id == firstOnPage.host }
        val admin = admins[at]
        println("Page-stability E2E: page 1 opens with a bot of computer ${at + 1}")
        call(admin, "/stop")
        follow(presentation, repository, "its computer offline") { it.hosts[at].link == HostLink.Offline }
        val movedTo = presentation.screen.selection.projection.pages.indexOfFirst { p ->
            p.slots.any { it?.key == firstOnPage }
        }
        println("Page-stability E2E: the bot that opened page 1 is now on page ${movedTo + 1}")
        assertTrue("fixture: going offline re-sorted page 1's first bot to another page", movedTo > 0)
        call(admin, "/start")
        ready(admin)
        val back = follow(presentation, repository, "its computer coming back", timeoutMs = 90_000) {
            it.hosts[at].link != HostLink.Offline && it.hosts[at].link != HostLink.Connecting
        }
        println(
            "Page-stability E2E passed: $binds live binds, statuses seen $statusesSeen, " +
                "computer ${at + 1} came back as ${back.hosts[at].link::class.simpleName}",
        )
    }
}
