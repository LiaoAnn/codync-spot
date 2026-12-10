package dev.codyncspot.pairing

import android.content.Intent
import dev.codyncspot.IntegrationTestApp
import dev.codyncspot.MainActivity
import dev.codyncspot.connection.PairerImpl
import dev.codyncspot.data.PairResult
import dev.codyncspot.fake.FakeHostConnectionFactory
import dev.codyncspot.fake.FakePairer
import dev.codyncspot.fake.InMemoryCredentialStore
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import dev.codyncspot.protocol.Base64Url
import dev.codyncspot.protocol.Crypto
import dev.codyncspot.protocol.Ids
import dev.codyncspot.protocol.PairingLink
import dev.codyncspot.spot.SpotRepositoryImpl
import dev.codyncspot.ui.shell.WordKeeper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.net.URLEncoder

/** Only generated test links with a reserved address; no host or device is contacted. */
internal fun generatedLink(): String {
    val key = Crypto.signingPublic(ByteArray(32) { 41 })
    val fields = linkedMapOf(
        "v" to "4",
        "id" to Ids.computerId(key),
        "sk" to Base64Url.encode(key),
        "code" to Base64Url.encode(ByteArray(16) { 23 }),
        "name" to "測試 & 電腦",
        "urls" to "http://192.0.2.10:7700",
    )
    return "codync://pair?" + fields.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = IntegrationTestApp::class)
class PairingEntryTest {
    private val app = RuntimeEnvironment.getApplication() as IntegrationTestApp

    private fun enter(link: String?) {
        val intent = Intent(app, PairingActivity::class.java)
        if (link != null) intent.putExtra(PairingActivity.EXTRA_LINK, link)
        val entry = Robolectric.buildActivity(PairingActivity::class.java, intent).create().get()
        assertTrue(entry.isFinishing)
        assertFalse(entry.intent.hasExtra(PairingActivity.EXTRA_LINK))
        val launched = org.robolectric.Shadows.shadowOf(entry).nextStartedActivity
        assertEquals(MainActivity::class.java.name, launched.component!!.className)
        assertFalse(launched.hasExtra(PairingActivity.EXTRA_LINK))
    }

    @Test
    fun validLinkBeforeLauncherStartsReachesRepositoryExactlyOnceWithoutLogging() {
        val link = generatedLink()
        PairingLink.parse(link)
        val pairer = FakePairer(emptyList(), PairResult.Failed(PairFailure.DENIED))
        val repository = SpotRepositoryImpl(
            InMemoryCredentialStore(),
            FakeHostConnectionFactory(),
            pairer,
            app.pairingInbox,
            app.clock,
            Dispatchers.Main.immediate,
        )
        app.providedRepository = repository
        enter(link)
        val main = Robolectric.buildActivity(MainActivity::class.java).setup()
        enter(link)
        assertEquals(1, pairer.links.size)
        assertTrue("the exact encoded link reached the pairer", pairer.links.single() == link)
        assertTrue("the link is absent from logs", ShadowLog.getLogs().none { it.msg.contains(link) })
        main.pause().stop().destroy()
    }

    @Test
    fun missingEmptyAndMalformedLinksShowBadLinkWithoutCrashing() {
        val repository = SpotRepositoryImpl(
            InMemoryCredentialStore(),
            FakeHostConnectionFactory(),
            PairerImpl(context = Dispatchers.Unconfined),
            app.pairingInbox,
            app.clock,
            Dispatchers.Main.immediate,
        )
        app.providedRepository = repository
        val main = Robolectric.buildActivity(MainActivity::class.java).setup()
        for (link in listOf(null, " ", "https://example.test/not-a-pairing-link")) {
            enter(link)
            app.pairingInbox.flush()
            assertEquals(PairingState.Failed(PairFailure.BAD_LINK), repository.state.value.pairing)
            assertTrue(WordKeeper.plain(main.get().screen.overlay.title.text).contains("無效"))
        }
        main.pause().stop().destroy()
    }

    @Test
    fun memoryHandoffIsLatestOnlyAndDeduplicatesAcrossCollectorRestarts() = runTest {
        val inbox = AdbPairingInbox()
        inbox.deliver("first")
        inbox.deliver("second")
        inbox.open()
        inbox.flush()
        assertEquals("second", inbox.links.first())
        inbox.close()
        inbox.deliver("second")
        inbox.open()
        inbox.flush()
        assertNull(withTimeoutOrNull(10) { inbox.links.first() })
        inbox.deliver("third")
        inbox.flush()
        assertEquals("third", inbox.links.first())
    }

    @Test
    fun warmOfferSurvivesStopBeforeTheMainActivityResumes() {
        val pairer = FakePairer(emptyList(), PairResult.Failed(PairFailure.DENIED))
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
        main.pause()
        enter(generatedLink())
        assertTrue("an offer must wait for MainActivity to resume", pairer.links.isEmpty())
        main.stop().restart().start()
        assertTrue("started but not resumed must still retain the offer", pairer.links.isEmpty())
        main.resume()
        assertEquals(1, pairer.links.size)
        main.pause().stop().destroy()
    }
}
