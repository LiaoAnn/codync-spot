package dev.codyncspot

import android.content.pm.PackageManager
import dev.codyncspot.fake.FakeSpotRepository
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.shell.idleNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = IntegrationTestApp::class, qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ActivityIntegrationTest {
    private val app = RuntimeEnvironment.getApplication() as IntegrationTestApp

    // HTTP/WebSocket carries the protocol-encrypted frames directly over the tailnet.
    @Test
    fun networkPermissionIsPresentForRealDeviceConnections() {
        assertEquals(
            PackageManager.PERMISSION_GRANTED,
            app.packageManager.checkPermission("android.permission.INTERNET", app.packageName),
        )
    }

    @Test
    fun startsStopsAndRestartsWithVisibility() {
        val repository = FakeSpotRepository(SpotFixtures.twoHosts)
        app.providedRepository = repository
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertEquals(listOf("start"), repository.calls)
        activity.pause().stop()
        assertEquals(listOf("start", "stop"), repository.calls)
        assertFalse(activity.get().screen.gateOpen)
        activity.start().resume()
        assertEquals(listOf("start", "stop", "start"), repository.calls)
        activity.pause().stop().destroy()
    }

    @Test
    fun hostLongPressOnlyForgetsAfterConfirmationAndBackReturnsFromBot() {
        val repository = FakeSpotRepository(SpotFixtures.twoHosts)
        app.providedRepository = repository
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        val screen = activity.get().screen
        activity.visible()
        dev.codyncspot.ui.shell.idle(60)
        screen.requestSelector()
        assertTrue("selector opened", screen.selectorOpen)
        screen.selector.onForgetRequested(SpotFixtures.mine.id)
        assertTrue("forget visible", screen.overlay.screen is dev.codyncspot.ui.shell.ShellScreen.Forget)
        assertFalse(repository.calls.any { it.startsWith("forget") })
        screen.overlay.primary.performClick()
        assertEquals("forget:${SpotFixtures.mine.id.computerId}", repository.calls.last())
        screen.openBot(SpotFixtures.mineBots.first().key)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(java.time.Duration.ofMillis(ROUTE_TRANSITION_SETTLE_MS))
        assertTrue(screen.botPager.visibility == android.view.View.VISIBLE)
        activity.get().onBackPressed()
        assertTrue(screen.overviewPager.visibility == android.view.View.VISIBLE)
        activity.pause().stop().destroy()
    }

    @Test
    fun clearsTheSameSuccessButNeverANewerPairing() {
        val success = PairingState.Paired("測試電腦")
        val repository = FakeSpotRepository(SpotState(SpotFixtures.twoHosts.hosts, success))
        app.providedRepository = repository
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        val oldCallback = activity.get().screen.onCancelPairing
        oldCallback()
        assertEquals(1, repository.calls.count { it == "cancelPairing" })
        repository.emit(repository.state.value.copy(pairing = PairingState.Contacting("另一台")))
        // Invoke the stale callback before the main collector can bind the new state.
        oldCallback()
        assertEquals(1, repository.calls.count { it == "cancelPairing" })
        idleNow()
        activity.pause().stop().destroy()
    }

    @Test
    fun equalStateReemissionKeepsStateFlowIdentityAndCanBeCleared() {
        val success = PairingState.Paired("測試電腦")
        val initial = SpotState(SpotFixtures.twoHosts.hosts, success)
        val repository = FakeSpotRepository(initial)
        app.providedRepository = repository
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        val callback = activity.get().screen.onCancelPairing
        repository.emit(initial.copy(pairing = success.copy()))
        assertSame(success, repository.state.value.pairing)
        callback()
        assertEquals(1, repository.calls.count { it == "cancelPairing" })
        activity.pause().stop().destroy()
    }

    @Test
    fun anotherEqualSuccessObjectInChangedSnapshotIsConservativelyLeftAlone() {
        val success = PairingState.Paired("測試電腦")
        val repository = FakeSpotRepository(SpotState(SpotFixtures.twoHosts.hosts, success))
        app.providedRepository = repository
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        val callback = activity.get().screen.onCancelPairing
        repository.emit(SpotState(emptyList(), success.copy()))
        callback()
        assertFalse(repository.calls.contains("cancelPairing"))
        activity.pause().stop().destroy()
    }

    @Test
    fun directProtocolFramesCanUseHttpWebSocket() {
        val flag = android.content.pm.ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC
        assertTrue("direct ws transport is allowed", app.applicationInfo.flags and flag != 0)
    }
}
