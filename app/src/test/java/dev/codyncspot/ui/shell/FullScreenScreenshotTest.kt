package dev.codyncspot.ui.shell

import dev.codyncspot.RoundShot
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Dedicated full-screen coverage; the original ShellScreenshotTest stays intact for parallel pager work. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FullScreenScreenshotTest {
    @Test fun everyFullScreenAtBothFontScalesAndShiftedCorners() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for ((name, state) in states()) {
                val offsets = if (scale == 1f) listOf(0 to 0) else OFFSETS
                for ((dx, dy) in offsets) {
                    shoot(name, state, scale, dx, dy)
                }
            }
        }
    }

    private fun shoot(name: String, state: SpotState, scale: Float, dx: Int, dy: Int) {
        val view = SpotScreenView(
            RuntimeEnvironment.getApplication(),
            { FakeOverviewPage(it) },
            { FakeBotPage(it) },
            Clock { SpotFixtures.NOW },
            FakeScheduler(),
        )
        view.bind(state)
        val activity = if (name.startsWith("forget")) host(view) else null
        if (name.startsWith("forget")) {
            view.requestSelector()
            view.selector.onForgetRequested(state.hosts.first().host.id)
        }
        view.applyBurnIn(dx, dy)
        RoundShot.capture(view, "after-$name-font-$scale-offset-$dx-$dy")
        activity?.finish()
    }

    private fun states(): List<Pair<String, SpotState>> {
        fun pairing(state: PairingState) = SpotState(emptyList(), state)
        return listOf(
            "unpaired" to SpotFixtures.unpaired,
            "pairing-waiting" to pairing(PairingState.WaitingForLink),
            "pairing-contacting" to pairing(PairingState.Contacting("我的電腦")),
            "pairing-approve" to pairing(PairingState.AwaitingApproval("我的電腦", "482913")),
            "pairing-paired" to pairing(PairingState.Paired("我的電腦")),
            "forget-confirm" to SpotFixtures.twoHosts,
            "forget-long-name" to SpotFixtures.oddities,
        ) + PairFailure.entries.map {
            "pairing-failed-${it.name.lowercase()}" to pairing(PairingState.Failed(it))
        }
    }

    private companion object {
        val OFFSETS = listOf(0 to 0, -4 to -4, -4 to 4, 4 to -4, 4 to 4)
    }
}
