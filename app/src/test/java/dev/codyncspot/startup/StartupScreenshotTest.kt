package dev.codyncspot.startup

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import dev.codyncspot.IntegrationTestApp
import dev.codyncspot.MainActivity
import dev.codyncspot.RoundShot
import dev.codyncspot.data.CachedRoster
import dev.codyncspot.data.NoRosterCache
import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.data.RosterCache
import dev.codyncspot.fake.FakeHostConnectionFactory
import dev.codyncspot.fake.FakePairer
import dev.codyncspot.fake.FakePairingInbox
import dev.codyncspot.fake.InMemoryCredentialStore
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostRef
import dev.codyncspot.model.PairFailure
import dev.codyncspot.spot.SpotRepositoryImpl
import dev.codyncspot.storage.AndroidRosterCache
import dev.codyncspot.storage.RosterCacheJson
import dev.codyncspot.ui.avatar.BotAvatarView
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * #82: the first frame of a launch, through the real repository and screen, at the normal font scale. Before: no saved
 * roster, so each computer says "正在連線…" until its live roster arrives. After: the saved bots at once, with the
 * existing old-data look ("正在重新連線…", dimmed and still), then the live roster.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = IntegrationTestApp::class, qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StartupScreenshotTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val app = RuntimeEnvironment.getApplication() as IntegrationTestApp
    private val hosts = listOf(SpotFixtures.mine, SpotFixtures.work)
    private val saved = mapOf(
        SpotFixtures.mine.id to CachedRoster(SpotFixtures.mineBots, SpotFixtures.NOW - 3_600_000),
        SpotFixtures.work.id to CachedRoster(SpotFixtures.workBots, SpotFixtures.NOW - 3_600_000),
    )

    private class Cache(
        private val rosters: Map<HostId, CachedRoster>,
    ) : RosterCache {
        override fun load() = rosters

        override fun save(rosters: Map<HostId, CachedRoster>) = Unit
    }

    private fun paired(ref: HostRef) = PairedHost(ref.id, ref.name, ref.device, "fixture", emptyList(), 0)

    /** Launches at both font scales (1.3 only checks fit); returns the normal one's screen. */
    private fun launch(
        cache: RosterCache,
        name: String,
        then: (FakeHostConnectionFactory) -> Unit = {},
    ): View {
        val large = launchAt(1.3f, cache, "$name-1.3", then)
        assertTrue("1.3 renders", large.width == RoundShot.SIZE)
        return launchAt(1f, cache, name, then)
    }

    private fun launchAt(
        font: Float,
        cache: RosterCache,
        name: String,
        then: (FakeHostConnectionFactory) -> Unit,
    ): View {
        RuntimeEnvironment.setFontScale(font)
        val factory = FakeHostConnectionFactory()
        val store = InMemoryCredentialStore().apply { hosts.forEach { saveHost(paired(it)) } }
        app.providedRepository = SpotRepositoryImpl(
            store,
            factory,
            FakePairer(emptyList(), PairResult.Failed(PairFailure.BAD_LINK)),
            FakePairingInbox(),
            app.clock,
            Dispatchers.Unconfined,
            rosterCache = cache,
        )
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        then(factory)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SETTLE_MS))
        val screen = controller.get().screen
        screen.applyBurnIn(0, 0)
        RoundShot.capture(screen, name)
        controller.pause().stop().destroy()
        return screen
    }

    private fun leaves(view: View): List<View> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is ViewGroup -> (0 until view.childCount).flatMap { leaves(view.getChildAt(it)) }
        else -> listOf(view)
    }

    @Test
    fun beforeTheFirstFrameWaitsForTheConnection() {
        val screen = launch(NoRosterCache, "startup-1-before-first-frame")
        assertTrue(leaves(screen).none { it is BotAvatarView })
    }

    @Test
    fun afterTheFirstFrameShowsTheSavedBotsAsReconnecting() {
        val screen = launch(Cache(saved), "startup-2-after-first-frame-saved")
        val avatars = leaves(screen).filterIsInstance<BotAvatarView>()
        assertTrue("saved bots on the first frame", avatars.isNotEmpty())
        assertTrue("dimmed as old data", avatars.all { it.alpha < 1f })
        assertTrue(app.repository.state.value.hosts.all { it.link == HostLink.Connecting && !it.rosterReady })
    }

    @Test
    fun afterTheLiveRosterArrivesItLooksExactlyAsBefore() {
        val screen = launch(Cache(saved), "startup-3-after-live") { factory ->
            factory.created.forEachIndexed { index, connection ->
                val bots = if (index == 0) SpotFixtures.mineBots else SpotFixtures.workBots
                connection.emit(
                    connection.status.value.copy(
                        link = HostLink.Connected,
                        bots = bots,
                        rosterReady = true,
                        lastSeenMillis = SpotFixtures.NOW,
                    ),
                )
            }
        }
        val avatars = leaves(screen).filterIsInstance<BotAvatarView>()
        assertTrue(avatars.isNotEmpty())
        assertTrue("live, not dimmed", avatars.all { it.alpha == 1f })
        assertEquals(2, app.repository.state.value.hosts.count { it.link == HostLink.Connected })
    }

    @Test
    fun aComputerUnreachableAtLaunchShowsItsSavedBotsWithTheLastUpdate() {
        val screen = launch(Cache(saved), "startup-4-after-unreachable-saved") { factory ->
            factory.created.forEach { it.emit(it.status.value.copy(link = HostLink.Offline)) }
        }
        val avatars = leaves(screen).filterIsInstance<BotAvatarView>()
        assertTrue(avatars.isNotEmpty() && avatars.all { it.alpha < 1f })
        assertTrue(app.repository.state.value.hosts.all { it.link == HostLink.Offline && it.lastSeenMillis != null })
    }

    /** #98: an older app saved a conversation between two bots like a group; it must not flash at the next launch. */
    @Test
    fun aConversationSavedByAnOlderAppIsNotOnTheFirstFrame() {
        val ref = SpotFixtures.mine
        val conversation =
            SpotFixtures.bot(ref, "talk", "助理 ⇄ 研究員", BotStatus.WORKING, members = listOf("m-lead", "m-research"))
        val old = mapOf(ref.id to CachedRoster(SpotFixtures.mineBots.take(3) + conversation, SpotFixtures.NOW))
        val json = JSONObject(RosterCacheJson.encode(old).toString(Charsets.UTF_8)).put("version", 1)
        File(temporary.root, "rosters.json").writeText(json.toString())
        launch(AndroidRosterCache(temporary.root), "startup-5-saved-by-older-app")
        val shown = app.repository.state.value.hosts.flatMap { it.bots }.map { it.key.botId }
        assertEquals(SpotFixtures.mineBots.take(3).map { it.key.botId }, shown)
    }

    private companion object {
        const val SETTLE_MS = 1_000L
    }
}
