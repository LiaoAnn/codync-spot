package dev.codyncspot

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(
            TextView(this).apply {
                text = Greeting.TEXT
                textSize = TEXT_SIZE_SP
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.BLACK)
            },
        )
    }

    private companion object {
        const val TEXT_SIZE_SP = 32f
    }
}
