package dev.codyncspot.startup

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import dev.codyncspot.IntegrationTestApp
import dev.codyncspot.MainActivity
import dev.codyncspot.data.CachedRoster
import dev.codyncspot.data.HostConnection
import dev.codyncspot.data.HostConnectionFactory
import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.data.RosterCache
import dev.codyncspot.fake.FakeHostConnection
import dev.codyncspot.fake.FakePairer
import dev.codyncspot.fake.FakePairingInbox
import dev.codyncspot.fake.InMemoryCredentialStore
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostId
import dev.codyncspot.model.PairFailure
import dev.codyncspot.spot.SpotRepositoryImpl
import kotlinx.coroutines.Dispatchers
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #82: the main thread's work up to the first frame with saved bots, on the JVM (wall clock). NOT the Spot: only for
 * relative sizes (which part of the first frame costs what). Opt in with `CODYNC_SPOT_BENCH=1`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = IntegrationTestApp::class, qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StartupMainThreadBenchTest {
    private val app = RuntimeEnvironment.getApplication() as IntegrationTestApp

    private class Saved : RosterCache {
        override fun load(): Map<HostId, CachedRoster> =
            mapOf(
                SpotFixtures.mine.id to CachedRoster(SpotFixtures.mineBots, SpotFixtures.NOW),
                SpotFixtures.work.id to CachedRoster(SpotFixtures.workBots, SpotFixtures.NOW),
            )

        override fun save(rosters: Map<HostId, CachedRoster>) = Unit
    }

    /** Connections that never connect: only the saved bots are shown. */
    private object Idle : HostConnectionFactory {
        override fun create(
            host: PairedHost,
            deviceSeed: ByteArray,
        ): HostConnection = FakeHostConnection(host)
    }

    private fun ms(nanos: Long) = "%.1f".format(nanos / 1_000_000.0)

    private fun count(view: View): Int = 1 + (
        (view as? ViewGroup)?.let { g ->
            (0 until g.childCount).sumOf {
                count(g.getChildAt(it))
            }
        } ?: 0
        )

    @Test
    fun firstFrameWithSavedBots() {
        assumeTrue("set CODYNC_SPOT_BENCH=1 to run", System.getenv("CODYNC_SPOT_BENCH") == "1")
        repeat(RUNS) { run ->
            val store = InMemoryCredentialStore()
            listOf(SpotFixtures.mine, SpotFixtures.work).forEach {
                store.saveHost(PairedHost(it.id, it.name, it.device, "fixture", emptyList(), 0))
            }
            app.providedRepository = SpotRepositoryImpl(
                store,
                Idle,
                FakePairer(emptyList(), PairResult.Failed(PairFailure.BAD_LINK)),
                FakePairingInbox(),
                app.clock,
                Dispatchers.Unconfined,
                rosterCache = Saved(),
            )
            val sampler = if (run == RUNS - 1) Sampler(Thread.currentThread()).also { it.start() } else null
            val t0 = System.nanoTime()
            val controller = Robolectric.buildActivity(MainActivity::class.java).create()
            val t1 = System.nanoTime()
            controller.start()
            val ts = System.nanoTime()
            controller.resume()
            val tr = System.nanoTime()
            controller.visible()
            val t2 = System.nanoTime()
            val root = controller.get().window.decorView
            val bitmap = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val t3 = System.nanoTime()
            sampler?.let {
                it.done = true
                it.join()
                it.report()
            }
            println(
                "STARTUP MAIN (JVM, not the Spot) run=$run onCreate=${ms(t1 - t0)}ms " +
                    "onStart=${ms(ts - t1)}ms onResume=${ms(tr - ts)}ms visibleLayout=${ms(t2 - tr)}ms " +
                    "firstDraw=${ms(t3 - t2)}ms views=${count(root)}",
            )
            controller.pause().stop().destroy()
        }
    }

    /** Samples [target]'s stack every millisecond; reports where the app's time goes (own frames, then leaves). */
    private class Sampler(
        private val target: Thread,
    ) : Thread() {
        @Volatile var done = false
        private val app = HashMap<String, Int>()
        private val inclusive = HashMap<String, Int>()
        private var samples = 0

        override fun run() {
            while (!done) {
                val stack = target.stackTrace
                samples++
                stack.firstOrNull { it.className.startsWith("dev.codyncspot") }?.let {
                    app.merge("${it.className.substringAfterLast('.')}.${it.methodName}", 1, Int::plus)
                }
                stack.filter { it.className.startsWith("dev.codyncspot") && !it.className.contains("Test") }
                    .map { "${it.className.substringAfterLast('.')}.${it.methodName}" }
                    .distinct()
                    .forEach { inclusive.merge(it, 1, Int::plus) }
                sleep(1)
            }
        }

        fun report() {
            println("STARTUP PROFILE samples=$samples")
            inclusive.entries.sortedByDescending { it.value }.take(
                25,
            ).forEach { println("STARTUP PROFILE incl ${it.value} ${it.key}") }
            app.entries.sortedByDescending { it.value }.take(
                15,
            ).forEach { println("STARTUP PROFILE self ${it.value} ${it.key}") }
        }
    }

    private companion object {
        const val RUNS = 4
    }
}
