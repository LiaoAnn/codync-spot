package dev.codyncspot

import android.graphics.BitmapFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 480x480 round screenshots of each screen, for agents to look at (./dev/round-shots).
 * Runs on the JVM (Robolectric, real Android graphics), no emulator. The configuration matches the
 * Spot: API 30, 480x480 dp, round, mdpi. Add one test per screen or state.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
class RoundScreenshotTest {
    @Test
    fun main() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertTrue("screen should be round", activity.resources.configuration.isScreenRound)
        val file = RoundShot.capture(activity.window.decorView, "main")
        val image = BitmapFactory.decodeFile(file.path)
        assertEquals(RoundShot.SIZE, image.width)
        assertEquals(RoundShot.SIZE, image.height)
    }
}
