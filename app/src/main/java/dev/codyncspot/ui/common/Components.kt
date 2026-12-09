package dev.codyncspot.ui.common

import android.content.Context
import android.view.View
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary

/**
 * A bot's character (shape, color, status animation and needs-you badge). The real one is #16's; pages take a
 * [BotAvatarFactory] in their constructor and develop against [Placeholders] until then.
 */
interface BotAvatar {
    val view: View

    /** Show [bot]: its shape, color and status. Sets the view's content description. */
    fun bind(bot: BotSummary)

    /** Animate only while on screen and visible to the user (the page calls it); off by default. */
    fun setAnimating(on: Boolean)

    /** The character's width and height in px. */
    fun setSizePx(px: Int)
}

/** A bot's notification dot ([BotDot]); hidden for none. */
interface BotDotIndicator {
    val view: View

    fun bind(dot: BotDot?)

    /** Only the active page may animate a semantic dot change. Default keeps old factories compatible. */
    fun setAnimating(on: Boolean) {}

    /** Next bind belongs to a new identity and must present its initial state without a transition. */
    fun resetAnimation() {}
}

/** A status in an icon and words, never color alone. */
interface StatusLabel {
    val view: View

    fun bind(status: BotStatus)
}

fun interface BotAvatarFactory {
    fun create(context: Context): BotAvatar
}

fun interface BotDotFactory {
    fun create(context: Context): BotDotIndicator
}

fun interface StatusLabelFactory {
    fun create(context: Context): StatusLabel
}
