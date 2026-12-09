package dev.codyncspot.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.TypedValue
import android.view.View
import android.widget.TextView
import dev.codyncspot.R
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary

/**
 * Stand-ins for #16's components, so pages (#20, #21, #22) can be built and screenshotted before it lands. Plain
 * circles and words; #18 swaps in the real factories.
 */
object Placeholders {
    val avatars = BotAvatarFactory { PlaceholderAvatar(it) }
    val dots = BotDotFactory { PlaceholderDot(it) }
    val statusLabels = StatusLabelFactory { PlaceholderStatusLabel(it) }
}

private const val DEFAULT_AVATAR_PX = 100
private const val GRAY_STEPS = 11
private const val GRAY_DARKEST = 0x40
private const val GRAY_RANGE = 0x80

/** A gray disc, lighter by the bot's color index, with the bot's initial. */
private class PlaceholderAvatar(
    context: Context,
) : View(context),
    BotAvatar {
    override val view: View get() = this
    private var sizePx = DEFAULT_AVATAR_PX
    private var initial = ""
    private var shade = 0
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.getColor(R.color.spot_text)
            textAlign = Paint.Align.CENTER
        }

    override fun bind(bot: BotSummary) {
        initial = bot.name.take(1)
        shade = bot.color.ordinal
        contentDescription = bot.name
        invalidate()
    }

    override fun setAnimating(on: Boolean) = Unit

    override fun setSizePx(px: Int) {
        sizePx = px
        requestLayout()
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) = setMeasuredDimension(sizePx, sizePx)

    override fun onDraw(canvas: Canvas) {
        val r = width / 2f
        val level = GRAY_DARKEST + shade * (GRAY_RANGE / GRAY_STEPS)
        fill.color = Color.rgb(level, level, level)
        canvas.drawCircle(r, r, r, fill)
        text.textSize = r
        canvas.drawText(initial, r, r - (text.descent() + text.ascent()) / 2, text)
    }
}

/** A filled circle in the dot's color; gone for none. */
private class PlaceholderDot(
    context: Context,
) : View(context),
    BotDotIndicator {
    override val view: View get() = this
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sizePx = context.resources.getDimensionPixelSize(R.dimen.spot_dot_size)

    override fun bind(dot: BotDot?) {
        visibility = if (dot == null) GONE else VISIBLE
        if (dot == null) return
        paint.color =
            context.getColor(
                when (dot) {
                    BotDot.UNREAD -> R.color.spot_dot_unread
                    BotDot.FAILED -> R.color.spot_dot_failed
                    BotDot.NEEDS_YOU -> R.color.spot_dot_needs_you
                },
            )
        contentDescription = when (dot) {
            BotDot.UNREAD -> "未讀"
            BotDot.FAILED -> "失敗"
            BotDot.NEEDS_YOU -> "需要你"
        }
        invalidate()
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) = setMeasuredDimension(sizePx, sizePx)

    override fun onDraw(canvas: Canvas) = canvas.drawCircle(width / 2f, height / 2f, width / 2f, paint)
}

/** The status's name in body text. */
private class PlaceholderStatusLabel(
    context: Context,
) : TextView(context),
    StatusLabel {
    override val view: View get() = this

    init {
        setTextColor(context.getColor(R.color.spot_text))
        setTextSize(TypedValue.COMPLEX_UNIT_PX, context.resources.getDimension(R.dimen.spot_text_body))
    }

    override fun bind(status: BotStatus) {
        text = when (status) {
            BotStatus.IDLE -> "閒置"
            BotStatus.WORKING -> "工作中"
            BotStatus.NEEDS_YOU -> "需要你"
            BotStatus.FAILED -> "失敗"
            BotStatus.OTHER -> "未知狀態"
        }
        contentDescription = text
    }
}
