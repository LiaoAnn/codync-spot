package dev.codyncspot

import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.Gravity
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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

    /** System font scale 1.3: text must still fit inside the circle, not be cut at its edge. */
    @Test
    fun mainLargeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        RoundShot.capture(activity.window.decorView, "main-font-1.3")
    }

    /** Reference: a full-bleed light frame, so the radius-240 mask (no inset) is visible. */
    @Test
    fun fullCircleReference() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val view = TextView(activity).apply {
            text = "480 × 480\nradius 240, no inset"
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.rgb(0x9C, 0xD4, 0xFF))
        }
        val image = BitmapFactory.decodeFile(RoundShot.capture(view, "reference-full-circle").path)
        // Inside the circle, right at its edge: the view's colour. Corners: black.
        assertEquals(Color.rgb(0x9C, 0xD4, 0xFF), image.getPixel(240, 1))
        assertEquals(Color.rgb(0x9C, 0xD4, 0xFF), image.getPixel(1, 240))
        assertEquals(Color.BLACK, image.getPixel(0, 0))
        assertEquals(Color.BLACK, image.getPixel(479, 479))
    }
}
