package dev.codyncspot.ui.avatar

import android.content.Context
import android.widget.TextView
import dev.codyncspot.R
import dev.codyncspot.model.BotStatus
import dev.codyncspot.ui.common.StatusLabel

/** Text glyphs authored here, not SF Symbols. Spoken descriptions omit the glyph. */
class StatusLabelView(context: Context) : TextView(context), StatusLabel {
    override val view: android.view.View get() = this

    init {
        setTextColor(context.getColor(R.color.spot_text))
        textSize = BODY_SP
        includeFontPadding = false
        maxLines = 2
    }

    override fun bind(status: BotStatus) {
        val words = context.statusText(status)
        val glyph = when (status) {
            BotStatus.IDLE -> "○"
            BotStatus.WORKING -> "↻"
            BotStatus.NEEDS_YOU -> "!"
            BotStatus.FAILED -> "×"
            BotStatus.OTHER -> "?"
        }
        text = "$glyph  $words"
        contentDescription = words
    }
    private companion object {
        const val BODY_SP = 20f
    }
}
