package dev.codyncspot

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The Spot is a display: keep the screen on while this window is visible (#8). The flag ends
        // with the window, so no WAKE_LOCK permission or wake lock is needed.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(
            TextView(this).apply {
                text = Greeting.TEXT
                textSize = TEXT_SIZE_SP
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.BLACK)
            },
        )
        ImmersiveMode.apply(window)
    }

    override fun onResume() {
        super.onResume()
        ImmersiveMode.apply(window)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) ImmersiveMode.apply(window)
    }

    private companion object {
        const val TEXT_SIZE_SP = 32f
    }
}
