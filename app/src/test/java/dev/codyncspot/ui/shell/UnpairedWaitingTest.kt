package dev.codyncspot.ui.shell

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import dev.codyncspot.data.Clock
import dev.codyncspot.model.PairingState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UnpairedWaitingTest {
    @Test fun onlyUnpairedHasWaitingMotionAndSwitchingResetsIt() {
        val view = FullScreenStateView(RuntimeEnvironment.getApplication(), Clock { 0 })
        view.show(ShellScreen.Unpaired)
        assertFalse("unpaired should look around", samePoses(view))
        assertFalse("unpaired blinks without changing gaze", samePoses(view, 3500, 3700))
        view.show(ShellScreen.Pairing(PairingState.WaitingForLink))
        assertTrue("waiting for link retains existing still idle", samePoses(view))
        view.show(ShellScreen.Unpaired)
        assertFalse("returning to unpaired restores waiting", samePoses(view))
    }

    private fun samePoses(view: FullScreenStateView, first: Long = 1000, second: Long = 3500): Boolean {
        val avatar = view.avatar
        val spec = View.MeasureSpec.makeMeasureSpec(112, View.MeasureSpec.EXACTLY)
        avatar.measure(spec, spec)
        avatar.layout(0, 0, 112, 112)
        fun capture(time: Long): Bitmap {
            avatar.snapshotMillis = time
            return Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888).also { avatar.draw(Canvas(it)) }
        }
        return capture(first).sameAs(capture(second))
    }
}
