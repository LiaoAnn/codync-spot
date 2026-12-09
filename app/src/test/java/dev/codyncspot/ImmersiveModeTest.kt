package dev.codyncspot

import android.app.Activity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Immersive sticky mode (#2): the status and navigation bars are hidden while the app runs.
 * Robolectric doesn't draw system bars, so these tests check the calls/flags; only the owner's
 * screenshot on the real Spot shows the bars are really gone.
 */
@Suppress("DEPRECATION") // API 29 path: View.systemUiVisibility, deprecated on 30+ but the only way on 29
@RunWith(RobolectricTestRunner::class)
class ImmersiveModeTest {
    // ---- API 30+ (the Spot): WindowInsetsController ----

    @Test
    @Config(sdk = [30])
    fun api30HidesSystemBarsOnLaunch() {
        val activity = launch()
        assertBarsHiddenApi30(activity)
        assertFalse("content should lay out under the bars", decorFitsSystemWindows(activity))
        assertEquals(0, activity.window.decorView.systemUiVisibility)
    }

    @Test
    @Config(sdk = [30])
    fun api30HidesBarsAgainWhenFocusReturns() {
        val activity = launch()
        activity.window.insetsController!!.show(WindowInsets.Type.systemBars())
        activity.onWindowFocusChanged(true)
        assertBarsHiddenApi30(activity)
    }

    @Test
    @Config(sdk = [30])
    fun api30HidesBarsAgainOnResume() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.insetsController!!.show(WindowInsets.Type.systemBars())
        controller.pause().resume()
        assertBarsHiddenApi30(activity)
    }

    @Test
    @Config(sdk = [30])
    fun api30UsesTheWholeFrameAroundCutouts() {
        assertEquals(
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES,
            launch().window.attributes.layoutInDisplayCutoutMode,
        )
    }

    // ---- API 29 (minSdk): systemUiVisibility flags ----

    @Test
    @Config(sdk = [29])
    fun api29SetsImmersiveStickyFlagsOnLaunch() {
        assertEquals(API_29_FLAGS, launch().window.decorView.systemUiVisibility and API_29_FLAGS)
    }

    @Test
    @Config(sdk = [29])
    fun api29SetsFlagsAgainWhenFocusReturns() {
        val activity = launch()
        activity.window.decorView.systemUiVisibility = 0
        activity.onWindowFocusChanged(true)
        assertEquals(API_29_FLAGS, activity.window.decorView.systemUiVisibility and API_29_FLAGS)
    }

    @Test
    @Config(sdk = [29])
    fun api29SetsFlagsAgainOnResume() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller.get().window.decorView.systemUiVisibility = 0
        controller.pause().resume()
        assertEquals(API_29_FLAGS, controller.get().window.decorView.systemUiVisibility and API_29_FLAGS)
    }

    @Test
    @Config(sdk = [29])
    fun api29UsesTheWholeFrameAroundCutouts() {
        assertEquals(
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES,
            launch().window.attributes.layoutInDisplayCutoutMode,
        )
    }

    private fun launch(): Activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun assertBarsHiddenApi30(activity: Activity) {
        val controller = activity.window.insetsController!!
        assertEquals(
            WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
            controller.systemBarsBehavior,
        )
        assertFalse("status bar should be requested hidden", requestedVisible(controller, ITYPE_STATUS_BAR))
        assertFalse("navigation bar should be requested hidden", requestedVisible(controller, ITYPE_NAVIGATION_BAR))
    }

    /**
     * Android 11's InsetsController keeps what the app asked for per bar in its (hidden)
     * InsetsSourceConsumer; there is no public getter on API 30. Read it by reflection; the tests
     * using it are pinned to sdk 30, so the hidden API can't change under them.
     */
    private fun requestedVisible(controller: WindowInsetsController, internalType: Int): Boolean {
        val consumer = controller.javaClass
            .getDeclaredMethod("getSourceConsumer", Int::class.javaPrimitiveType)
            .invoke(controller, internalType)
        return consumer.javaClass.getMethod("isRequestedVisible").invoke(consumer) as Boolean
    }

    /** PhoneWindow's private flag behind Window.setDecorFitsSystemWindows (no public getter on API 30). */
    private fun decorFitsSystemWindows(activity: Activity): Boolean = activity.window.javaClass
        .getDeclaredField("mDecorFitsSystemWindows")
        .apply { isAccessible = true }
        .getBoolean(activity.window)

    private companion object {
        // InsetsState.ITYPE_STATUS_BAR / ITYPE_NAVIGATION_BAR on API 30 (hidden constants).
        const val ITYPE_STATUS_BAR = 0
        const val ITYPE_NAVIGATION_BAR = 1

        const val API_29_FLAGS = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }
}
