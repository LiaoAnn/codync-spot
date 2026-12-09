package dev.codyncspot.pairing

import android.content.Intent
import android.content.pm.PackageManager
import dev.codyncspot.IntegrationTestApp
import dev.codyncspot.MainActivity
import dev.codyncspot.data.PairResult
import dev.codyncspot.data.Pairer
import dev.codyncspot.fake.FakeHostConnectionFactory
import dev.codyncspot.fake.InMemoryCredentialStore
import dev.codyncspot.model.HostId
import dev.codyncspot.model.PairingState
import dev.codyncspot.spot.SpotRepositoryImpl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = IntegrationTestApp::class)
class PairingHandoffTest {
    private val app = RuntimeEnvironment.getApplication() as IntegrationTestApp

    @Test
    fun newOfferBeforeFirstProgressCannotBeCancelledByOldSuccessTimer() {
        var calls = 0
        val secondStarted = CompletableDeferred<Unit>()
        var secondCancelled = false
        val pairer = object : Pairer {
            override suspend fun pair(
                link: String,
                deviceSeed: ByteArray,
                onState: (PairingState) -> Unit,
            ): PairResult {
                calls++
                if (calls == 1) {
                    return PairResult.Paired(
                        dev.codyncspot.data.PairedHost(
                            HostId("test-host"),
                            "測試電腦",
                            "laptop",
                            "test-key",
                            listOf("http://192.0.2.1"),
                            0,
                        ),
                    )
                }
                secondStarted.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    secondCancelled = true
                }
            }
        }
        val repository = SpotRepositoryImpl(
            InMemoryCredentialStore(),
            FakeHostConnectionFactory(),
            pairer,
            app.pairingInbox,
            app.clock,
            Dispatchers.Main.immediate,
        )
        app.providedRepository = repository
        val main = Robolectric.buildActivity(MainActivity::class.java).setup()
        fun enter(link: String) {
            val intent = Intent(app, PairingActivity::class.java).putExtra(PairingActivity.EXTRA_LINK, link)
            Robolectric.buildActivity(PairingActivity::class.java, intent).create()
            app.pairingInbox.flush()
        }
        enter("test-offer-one")
        assertTrue(repository.state.value.pairing is PairingState.Paired)
        val oldSuccess = main.get().screen.onCancelPairing
        enter("test-offer-two")
        assertTrue(secondStarted.isCompleted)
        oldSuccess()
        assertFalse("new pairing remains active before its first progress", secondCancelled)
        // A third submission is ignored only while the second job is still active.
        repository.submitPairingLink("test-offer-three")
        assertEquals("old success did not cancel the second job", 2, calls)
        main.pause().stop().destroy()
    }

    @Test
    fun exportedEntryRequiresTheShellsSystemPermission() {
        val info = app.packageManager.getActivityInfo(
            android.content.ComponentName(app, PairingActivity::class.java),
            PackageManager.GET_META_DATA,
        )
        assertEquals("android.permission.DUMP", info.permission)
    }

    @Test
    fun debugComponentResolvesTheProductionClassName() {
        val component = android.content.ComponentName.unflattenFromString(
            "dev.codyncspot.dev/dev.codyncspot.pairing.PairingActivity",
        )!!
        assertEquals("dev.codyncspot.dev", component.packageName)
        assertEquals(PairingActivity::class.java.name, component.className)
    }
}
