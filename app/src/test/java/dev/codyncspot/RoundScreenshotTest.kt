package dev.codyncspot

import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.Gravity
import android.widget.TextView
import dev.codyncspot.fake.FakeSpotRepository
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.overview.OverviewPageView
import dev.codyncspot.ui.shell.SpotScreenView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Whole-Activity screenshots: production shell, pages, factories and member lookup; only the repository is fake. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi", application = IntegrationTestApp::class)
class RoundScreenshotTest {
    private fun shoot(
        name: String,
        state: SpotState,
        navigate: (SpotScreenView) -> Unit = {},
    ) {
        val app = RuntimeEnvironment.getApplication() as IntegrationTestApp
        app.providedRepository = FakeSpotRepository(state)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            assertTrue(activity.resources.configuration.isScreenRound)
            activity.screen.applyBurnIn(0, 0)
            navigate(activity.screen)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(java.time.Duration.ofMillis(ROUTE_TRANSITION_SETTLE_MS))
            val image = BitmapFactory.decodeFile(RoundShot.capture(activity.window.decorView, name).path)
            assertEquals(RoundShot.SIZE, image.width)
            assertEquals(RoundShot.SIZE, image.height)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun unpaired() = shoot("main-unpaired", SpotFixtures.unpaired)

    @Test fun awaitingApproval() = shoot(
        "main-pairing-approve",
        SpotFixtures.unpaired.copy(pairing = PairingState.AwaitingApproval("我的電腦", "482913")),
    )

    @Test fun contacting() = shoot(
        "main-pairing-contacting",
        SpotFixtures.unpaired.copy(pairing = PairingState.Contacting("我的電腦")),
    )

    @Test fun paired() = shoot(
        "main-pairing-paired",
        SpotFixtures.twoHosts.copy(pairing = PairingState.Paired("我的電腦")),
    )

    @Test fun invalidLink() = shoot(
        "main-pairing-bad-link",
        SpotFixtures.unpaired.copy(pairing = PairingState.Failed(PairFailure.BAD_LINK)),
    )

    @Test fun hostOne() = shoot("main-overview-host1", SpotFixtures.twoHosts)

    @Test fun hostTwo() = shoot("main-overview-host2", SpotFixtures.twoHosts) {
        it.showOverviewPage(
            SpotFixtures.twoHosts.overviewPages().indexOfFirst { page ->
                page.host.host.id == SpotFixtures.work.id
            },
        )
    }

    @Test fun singleBot() = shoot("main-bot", SpotFixtures.twoHosts) {
        it.openBot(SpotFixtures.mineBots.first().key)
    }

    @Test fun oneHostOffline() = shoot("main-one-host-offline", SpotFixtures.oneHostOffline) {
        it.showOverviewPage(
            SpotFixtures.oneHostOffline.overviewPages().indexOfFirst { page ->
                page.host.host.id == SpotFixtures.work.id
            },
        )
    }

    @Test fun forgetConfirmation() = shoot("main-forget-confirm", SpotFixtures.twoHosts) {
        val page = it.overviewPager.pageAt(0)!!.view as OverviewPageView
        page.onHostLongPressed(SpotFixtures.mine.id)
    }

    @Test fun mainLargeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        shoot("main-font-1.3", SpotFixtures.twoHosts)
    }

    @Test fun unpairedLargeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        shoot("main-unpaired-font-1.3", SpotFixtures.unpaired)
    }

    @Test fun noBots() = shoot("main-no-bots", SpotFixtures.noBots)

    @Test fun oneBot() = shoot("main-one-bot", SpotFixtures.oneBot)

    @Test fun manyBots() = shoot("main-many-bots", SpotFixtures.twoHosts) { it.showOverviewPage(1) }

    @Test fun longNames() = shoot("main-long-names", SpotFixtures.oddities)

    @Test fun longBotLargeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        shoot("main-long-bot-font-1.3", SpotFixtures.oddities) {
            it.openBot(SpotFixtures.oddities.hosts.single().bots.first().key)
        }
    }

    @Test
    fun fullCircleReference() {
        val app = RuntimeEnvironment.getApplication() as IntegrationTestApp
        val view = TextView(app).apply {
            text = "480 × 480\nradius 240, no inset"
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.rgb(0x9C, 0xD4, 0xFF))
        }
        val image = BitmapFactory.decodeFile(RoundShot.capture(view, "reference-full-circle").path)
        assertEquals(Color.rgb(0x9C, 0xD4, 0xFF), image.getPixel(240, 1))
        assertEquals(Color.rgb(0x9C, 0xD4, 0xFF), image.getPixel(1, 240))
        assertEquals(Color.BLACK, image.getPixel(0, 0))
    }
}
