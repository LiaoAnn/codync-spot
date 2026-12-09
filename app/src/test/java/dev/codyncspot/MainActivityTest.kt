package dev.codyncspot

import android.view.WindowManager
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class MainActivityTest {
    /** The Spot is a display: while the app is visible the screen must not dim or turn off (#8). */
    @Test
    fun keepsScreenOnWhileVisible() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val flags = activity.window.attributes.flags
        assertTrue(
            "FLAG_KEEP_SCREEN_ON should be set on the window",
            (flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0,
        )
    }
}
