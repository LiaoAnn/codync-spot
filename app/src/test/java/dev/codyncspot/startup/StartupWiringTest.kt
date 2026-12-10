package dev.codyncspot.startup

import android.os.Looper
import dev.codyncspot.IntegrationTestApp
import dev.codyncspot.MainActivity
import dev.codyncspot.connection.OkHttpSocketDialer
import dev.codyncspot.fake.FakeSpotRepository
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostLink
import dev.codyncspot.ui.common.SpotType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import java.time.Duration

/** #82: the launch's slow first-use work is off the main thread, done once, and timed in one logcat line. */
// NATIVE graphics: the window really draws, so the first-frame listener runs as on the device.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = IntegrationTestApp::class, qualifiers = "w480dp-h480dp-round-mdpi")
class StartupWiringTest {
    private val app get() = RuntimeEnvironment.getApplication() as IntegrationTestApp

    private fun waitFor(
        what: String,
        predicate: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos()
        while (!predicate()) {
            if (System.nanoTime() > deadline) throw AssertionError("timed out: $what")
            Thread.sleep(10)
        }
    }

    @Test
    fun theAppStartsTheFontSearchAndLinkWarmUpOnBackgroundThreadsAtLaunch() {
        waitFor("font warm-up") { app.startup.summary().contains(" fonts=") }
        assertTrue(app.startup.summary(), Regex(" fonts=\\d+ms@bg").containsMatchIn(app.startup.summary()))
        waitFor("link warm-up") { app.startup.summary().contains(" cryptoWarm=") }
        assertTrue(app.startup.summary(), Regex(" okhttp=\\d+ms@bg").containsMatchIn(app.startup.summary()))
        assertTrue(app.startup.summary(), Regex(" cryptoWarm=\\d+ms@bg").containsMatchIn(app.startup.summary()))
    }

    @Test
    fun theSystemFontsAreSearchedOnlyOncePerProcess() {
        repeat(3) { SpotType.typeface() }
        Robolectric.buildActivity(MainActivity::class.java).setup()
        assertEquals(1, SpotType.lookups)
    }

    @Test
    fun theHttpClientIsNotBuiltWhenTheDialerIsMade() {
        var built = 0
        val dialer = OkHttpSocketDialer {
            built++
            OkHttpClient()
        }
        assertEquals(0, built)
        dialer.warm()
        dialer.warm()
        assertEquals(1, built)
    }

    @Test
    fun oneLaunchLogsOneSummaryLineWithNumbersOnly() {
        ShadowLog.clear()
        val repository = FakeSpotRepository(SpotFixtures.twoHosts)
        app.providedRepository = repository
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        val lines = ShadowLog.getLogsForTag(StartupReporter.TAG).map { it.msg }
        assertEquals(lines.toString(), 1, lines.size)
        val line = lines.single()
        for (label in listOf("firstFrame", "botsShown", "firstRoster", "allRosters")) {
            assertTrue(line, Regex("$label=\\d+ms").containsMatchIn(line))
        }
        assertTrue(line, Regex("activityCreate=\\d+ms@main").containsMatchIn(line))
        assertTrue(line, Regex("fontWait=\\d+ms@main").containsMatchIn(line))
        val names = SpotFixtures.twoHosts.hosts.flatMap { host -> listOf(host.host.name) + host.bots.map { it.name } }
        assertFalse(line, names.any { line.contains(it) })
        controller.pause().stop().destroy()
        assertEquals("not again at stop", 1, ShadowLog.getLogsForTag(StartupReporter.TAG).size)
    }

    @Test
    fun aLaunchStillConnectingLogsWhatItReachedWhenItStops() {
        ShadowLog.clear()
        app.providedRepository = FakeSpotRepository(
            SpotFixtures.twoHosts.copy(
                hosts = SpotFixtures.twoHosts.hosts.map { it.copy(link = HostLink.Connecting, rosterReady = false) },
            ),
        )
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        assertTrue(ShadowLog.getLogsForTag(StartupReporter.TAG).isEmpty())
        controller.pause().stop()
        val line = ShadowLog.getLogsForTag(StartupReporter.TAG).single().msg
        assertTrue(line, Regex("botsShown=\\d+ms").containsMatchIn(line))
        assertTrue(line, line.contains("allRosters=-"))
        controller.destroy()
    }
}
