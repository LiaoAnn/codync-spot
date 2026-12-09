package dev.codyncspot

import android.annotation.TargetApi
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager

/**
 * Immersive sticky mode (#2, AGENTS.md section 4b): the status and navigation bars are hidden while
 * the app runs; a swipe from the top or bottom edge shows them for a moment, then they hide again.
 * Content lays out over the whole 480x480 frame and never pads for the bars.
 *
 * Call [apply] in onCreate, onResume and onWindowFocusChanged(true): dialogs, the transient bars and
 * leaving the app can bring the bars back.
 */
object ImmersiveMode {
    fun apply(window: Window) {
        val shortEdges = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        // Setting attributes relayouts the window: only when it changes, not on every resume/focus.
        if (window.attributes.layoutInDisplayCutoutMode != shortEdges) {
            window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = shortEdges }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            applyInsetsController(window)
        } else {
            applyLegacy(window.decorView)
        }
    }

    // API 30+ (the Spot). setDecorFitsSystemWindows is deprecated from API 35, where apps are always
    // edge-to-edge; on 30 it is still how content lays out under the hidden bars.
    @TargetApi(Build.VERSION_CODES.R) // only called on R+ (see apply); no androidx for @RequiresApi
    @Suppress("DEPRECATION")
    private fun applyInsetsController(window: Window) {
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
    }

    // API 29 (minSdk) has no WindowInsetsController; these flags are its immersive sticky mode.
    @Suppress("DEPRECATION")
    private fun applyLegacy(decorView: View) {
        decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }
}
