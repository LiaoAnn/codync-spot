package dev.codyncspot.ui.shell

import dev.codyncspot.RoundShot
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UnpairedWaitingScreenshotTest {
    @Test fun waitingPhasesAndLargeFontBurnIn() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            val view = SpotScreenView(
                RuntimeEnvironment.getApplication(),
                { FakeOverviewPage(it) },
                { FakeBotPage(it) },
                Clock { 0 },
                FakeScheduler(),
            )
            view.bind(SpotFixtures.unpaired)
            val offsets = if (scale == 1f) listOf(0 to 0) else listOf(-4 to -4, -4 to 4, 4 to -4, 4 to 4)
            for ((dx, dy) in offsets) {
                view.applyBurnIn(dx, dy)
                val times = if (scale == 1f) {
                    (0L until 8000L step 50L).toList()
                } else {
                    listOf(0L, 1000L, 2000L, 3500L, 3600L, 4000L, 6000L, 7000L)
                }
                for (time in times) {
                    view.overlay.avatar.snapshotMillis = time
                    RoundShot.capture(view, "waiting-$scale-$dx-$dy-$time")
                }
            }
        }
        RuntimeEnvironment.setFontScale(1f)
    }
}
