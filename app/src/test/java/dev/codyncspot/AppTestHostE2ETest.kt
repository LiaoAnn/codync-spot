package dev.codyncspot

import android.content.Intent
import android.os.Looper
import dev.codyncspot.connection.HostConnectionFactoryImpl
import dev.codyncspot.connection.PairerImpl
import dev.codyncspot.data.SystemClock
import dev.codyncspot.fake.InMemoryCredentialStore
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingState
import dev.codyncspot.pairing.PairingActivity
import dev.codyncspot.spot.SpotRepositoryImpl
import dev.codyncspot.ui.overview.OverviewPageView
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Full Activity -> inbox -> repository -> real crypto/socket/roster -> formal pages.
 * Uses only this worktree's disposable hosts; opt in with CODYNC_SPOT_E2E=1.
 * The Keystore boundary is replaced with an in-memory store (#15 tests cover its Android implementation).
 * Links/codes/host names/addresses are never printed, including in assertion failures.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = IntegrationTestApp::class, qualifiers = "w480dp-h480dp-round-mdpi")
class AppTestHostE2ETest {
    private val http = OkHttpClient.Builder().readTimeout(90, TimeUnit.SECONDS).build()
    private val app = RuntimeEnvironment.getApplication() as IntegrationTestApp
    private var returnToMain: () -> Unit = {}
    private var pauseMain: () -> Unit = {}

    private fun call(admin: String, path: String, post: Boolean = false): String {
        val request = Request.Builder().url(admin + path)
            .apply { if (post) post(ByteArray(0).toRequestBody()) }.build()
        return http.newCall(request).execute().use {
            assertTrue("testhost helper request succeeded", it.isSuccessful)
            it.body?.string().orEmpty()
        }
    }

    private suspend fun ready(admin: String) {
        withTimeout(120_000) {
            while (!runCatching {
                    call(admin, "/health")
                    true
                }.getOrDefault(false)
                ) delay(500)
        }
    }

    private suspend fun until(what: String, timeoutMillis: Long = 90_000, predicate: () -> Boolean) {
        try {
            withTimeout(timeoutMillis) {
                while (!predicate()) {
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                    delay(50)
                }
                shadowOf(Looper.getMainLooper()).idle()
            }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("timed out: $what")
        }
    }

    private suspend fun pair(admin: String, repository: SpotRepositoryImpl): Pair<HostId, String> {
        val output = call(admin, "/pair", post = true)
        val fields = Json.parseToJsonElement(output.lineSequence().first { it.startsWith("{") }) as JsonObject
        val link = fields.getValue("pairingUrl").jsonPrimitive.content
        val before = repository.state.value.pairing
        val intent = Intent(app, PairingActivity::class.java).putExtra(PairingActivity.EXTRA_LINK, link)
        pauseMain()
        val entryController = Robolectric.buildActivity(PairingActivity::class.java, intent).create()
        val entry = entryController.get()
        assertFalse(entry.intent.hasExtra(PairingActivity.EXTRA_LINK))
        entryController.destroy()
        returnToMain()
        until("approval displayed") { repository.state.value.pairing is PairingState.AwaitingApproval }
        assertTrue(repository.state.value.pairing !== before)
        val check = (repository.state.value.pairing as PairingState.AwaitingApproval).checkCode
        withTimeout(60_000) {
            while (!runCatching {
                    call(admin, "/approve/$check", post = true)
                    true
                }.getOrDefault(false)
                ) delay(100)
        }
        until("paired and connected") {
            repository.state.value.pairing is PairingState.Paired &&
                repository.state.value.hosts.all { it.link == HostLink.Connected && it.rosterReady }
        }
        val id = repository.state.value.hosts.last().host.id
        until("success screen clears", 10_000) { repository.state.value.pairing == PairingState.Idle }
        assertTrue("no pairing link in Android logs", ShadowLog.getLogs().none { it.msg.contains(link) })
        assertFalse("no pairing link in helper logs", call(admin, "/logs").contains(link))
        return id to link
    }

    /** API30 ViewRootImpl must update AttachInfo, not merely receive the visibility callback. */
    private fun makeMainVisible(activity: MainActivity) {
        val root = org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            activity.window.decorView,
            "getViewRootImpl",
        )
        for (visible in listOf(false, true)) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any?>(
                root,
                "handleAppVisibility",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType!!, visible),
            )
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        }
        assertEquals(android.view.View.VISIBLE, activity.screen.windowVisibility)
        assertTrue("main window is visible to the success timer", activity.screen.gateOpen)
    }

    private suspend fun checkOfflineIsolation(
        hosts: Pair<String, String>,
        ids: Pair<HostId, HostId>,
        repository: SpotRepositoryImpl,
        screen: dev.codyncspot.ui.shell.SpotScreenView,
    ) {
        val (first, second) = hosts
        val (firstId, secondId) = ids
        call(second, "/stop", post = true)
        until("only second host offline") {
            repository.state.value.hosts.first { it.host.id == secondId }.link == HostLink.Offline
        }
        assertEquals(HostLink.Connected, repository.state.value.hosts.first { it.host.id == firstId }.link)
        val oldCount = repository.state.value.hosts.first { it.host.id == firstId }.bots.size
        call(first, "/fake-bot", post = true)
        until("first host still updates") {
            repository.state.value.hosts.first { it.host.id == firstId }.bots.size == oldCount + 1
        }
        val pages = repository.state.value.overviewPages()
        screen.showOverviewPage(pages.indexOfFirst { it.host.host.id == secondId })
        shadowOf(Looper.getMainLooper()).idle()
        println("APP E2E: one host offline, the other remains connected and follows events")
    }

    private suspend fun restartHosts(hosts: Pair<String, String>) {
        for (host in hosts.toList()) {
            call(host, "/restart", post = true)
            ready(host)
        }
    }

    private fun configuredHosts(): Pair<String, String> {
        assumeTrue("opt in inside dev container", System.getenv("CODYNC_SPOT_E2E") == "1")
        val one = System.getenv("CODYNC_TESTHOST_ADMIN")
        val two = System.getenv("CODYNC_TESTHOST2_ADMIN")
        assertTrue("two disposable hosts configured", !one.isNullOrBlank() && !two.isNullOrBlank())
        val first = one!!
        val second = two!!
        return first to second
    }

    @Test
    fun twoHostsPairListOfflineRepairAndActivityRestart() = runBlocking {
        val (first, second) = configuredHosts()
        restartHosts(first to second)
        val store = InMemoryCredentialStore()
        val repository = SpotRepositoryImpl(
            store,
            HostConnectionFactoryImpl(SystemClock),
            PairerImpl(),
            app.pairingInbox,
            SystemClock,
        )
        app.providedRepository = repository
        var controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        pauseMain = { controller.pause() }
        returnToMain = {
            controller.resume()
            makeMainVisible(controller.get())
        }
        try {
            val (firstId, _) = pair(first, repository)
            val (secondId, _) = pair(second, repository)
            assertTrue("independent identities", firstId != secondId)
            assertEquals(2, store.hosts().size)
            val initial = repository.state.value.hosts.associate { it.host.id to it.bots.size }
            call(first, "/fake-bot", post = true)
            call(second, "/fake-bot", post = true)
            until("both new bots displayed") {
                repository.state.value.hosts.all { it.bots.size == initial.getValue(it.host.id) + 1 }
            }
            val screen = controller.get().screen
            until("formal overview receives real roster") {
                (0 until screen.overviewPager.childCount).any {
                    (screen.overviewPager.getChildAt(it) as? OverviewPageView)?.cells?.isNotEmpty() == true
                }
            }
            println("APP E2E: two hosts paired through exported entry; real rosters reached formal pages")

            // Same-identity re-pair replaces one record, not the other computer.
            pair(second, repository)
            assertEquals(2, store.hosts().size)
            assertTrue(store.hosts().any { it.id == firstId })
            println("APP E2E: same host re-pair replaces credentials; host count remains two")

            checkOfflineIsolation(first to second, firstId to secondId, repository, screen)

            call(second, "/start", post = true)
            ready(second)
            // Testhost start intentionally wipes identity. Forget only that stale identity, then pair its replacement.
            repository.forget(secondId)
            pair(second, repository)
            assertEquals(2, store.hosts().size)
            controller.pause().stop().destroy()
            controller = Robolectric.buildActivity(MainActivity::class.java).setup()
            until("saved hosts reconnect after Activity restart") {
                repository.state.value.hosts.size == 2 &&
                    repository.state.value.hosts.all { it.link == HostLink.Connected && it.rosterReady }
            }
            assertEquals(PairingState.Idle, repository.state.value.pairing)
            println("APP E2E: replacement testhost paired; Activity restart reconnects both without a new link")
        } finally {
            controller.pause().stop().destroy()
            repository.stop()
        }
    }
}
