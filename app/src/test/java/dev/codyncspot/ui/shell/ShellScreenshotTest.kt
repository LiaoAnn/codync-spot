package dev.codyncspot.ui.shell

import android.graphics.BitmapFactory
import android.view.View
import dev.codyncspot.RoundShot
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.fake.SpotFixtures.host
import dev.codyncspot.fake.SpotFixtures.mine
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #22's round screenshots (./dev/round-shots). The full screens, the indicator and the paging are the shell's own; the
 * page content is a stand-in (FakeOverviewPage / FakeBotPage: grey discs, names, "替身"), not #20's or #21's pages.
 * #18 reshoots the whole screen with the real pages.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShellScreenshotTest {
    private val context = RuntimeEnvironment.getApplication()
    private val many =
        SpotState(
            listOf(host(mine, (1..40).map { SpotFixtures.bot(mine, "b$it", "Bot $it", position = it) })),
            PairingState.Idle,
        )

    private fun screen(
        state: SpotState,
        offset: Pair<Int, Int> = 0 to 0,
    ) = SpotScreenView(
        context,
        { FakeOverviewPage(it) },
        { FakeBotPage(it) },
        Clock { SpotFixtures.NOW },
        FakeScheduler(),
    ).apply {
        bind(state)
        applyBurnIn(offset.first, offset.second)
    }

    private fun shoot(
        view: View,
        name: String,
    ) {
        val image = BitmapFactory.decodeFile(RoundShot.capture(view, name).path)
        assertEquals(RoundShot.SIZE, image.width)
    }

    private fun pairing(state: PairingState) = SpotState(emptyList(), state)

    private fun large() = RuntimeEnvironment.setFontScale(1.3f)

    @Test fun unpaired() = shoot(screen(SpotFixtures.unpaired), "unpaired")

    @Test fun unpairedLargeFont() {
        large()
        shoot(screen(SpotFixtures.unpaired), "unpaired-font-1.3")
    }

    @Test fun waiting() = shoot(screen(pairing(PairingState.WaitingForLink)), "pairing-waiting")

    @Test fun contacting() = shoot(screen(pairing(PairingState.Contacting("我的電腦"))), "pairing-contacting")

    @Test fun approve() = shoot(screen(pairing(PairingState.AwaitingApproval("我的電腦", "482913"))), "pairing-approve")

    @Test fun approveLargeFont() {
        large()
        shoot(screen(pairing(PairingState.AwaitingApproval("我的電腦", "482913"))), "pairing-approve-font-1.3")
    }

    @Test fun paired() = shoot(screen(pairing(PairingState.Paired("我的電腦"))), "pairing-paired")

    @Test fun failedExpired() = shoot(
        screen(pairing(PairingState.Failed(PairFailure.EXPIRED))),
        "pairing-failed-expired",
    )

    @Test fun failedInAccount() =
        shoot(screen(pairing(PairingState.Failed(PairFailure.IN_ACCOUNT))), "pairing-failed-in-account")

    @Test fun failedUnreachable() =
        shoot(screen(pairing(PairingState.Failed(PairFailure.UNREACHABLE))), "pairing-failed-unreachable")

    @Test fun forget() {
        val view = screen(SpotFixtures.twoHosts)
        view.requestForget(mine.id)
        assertEquals(mine.id, (view.overlay.screen as? ShellScreen.Forget)?.host?.id)
        shoot(view, "forget-confirm")
    }

    @Test fun forgetLargeFont() {
        large()
        val view = screen(SpotFixtures.twoHosts)
        view.requestForget(mine.id)
        assertEquals(mine.id, (view.overlay.screen as? ShellScreen.Forget)?.host?.id)
        shoot(view, "forget-confirm-font-1.3")
    }

    /** The worst case together: long host name, font 1.3 and the burn-in offset at its corner. */
    @Test fun forgetLongNameLargeFontMoved() {
        large()
        val view = screen(SpotFixtures.oddities, offset = 4 to 4)
        view.requestForget(SpotFixtures.longHost.id)
        assertEquals(SpotFixtures.longHost.id, (view.overlay.screen as? ShellScreen.Forget)?.host?.id)
        shoot(view, "forget-confirm-long-name-font-1.3-offset")
    }

    @Test fun overviewIndicator() {
        val view = screen(SpotFixtures.twoHosts)
        view.showOverviewPage(1)
        shoot(view, "pager-overview-indicator")
    }

    @Test fun overviewManyPages() {
        val view = screen(many)
        view.showOverviewPage(3)
        shoot(view, "pager-overview-many-pages")
    }

    @Test fun midSwipe() {
        val view = screen(SpotFixtures.twoHosts)
        val spec = View.MeasureSpec.makeMeasureSpec(RoundShot.SIZE, View.MeasureSpec.EXACTLY)
        view.measure(spec, spec)
        view.layout(0, 0, RoundShot.SIZE, RoundShot.SIZE)
        Touch(view).swipe(420f, 240f, 220f, 240f, durationMs = 400, release = false)
        shoot(view, "pager-mid-swipe")
    }

    @Test fun botIndicator() {
        val view = screen(SpotFixtures.twoHosts)
        view.openBot(BotKey(mine.id, "m-review"))
        shoot(view, "pager-bot-indicator")
    }

    @Test fun botIndicatorLargeFontMoved() {
        large()
        val view = screen(SpotFixtures.twoHosts, offset = -4 to 4)
        view.openBot(BotKey(mine.id, "m-review"))
        shoot(view, "pager-bot-indicator-font-1.3-offset")
    }

    private fun SpotScreenView.requestForget(id: dev.codyncspot.model.HostId) {
        val offset = targetOffset
        val activity = host(this)
        applyBurnIn(offset.first, offset.second)
        idle(FRAME_SETTLE_MS)
        requestSelector()
        selector.onForgetRequested(id)
        setForeground(false)
        activity.finish()
    }
}
