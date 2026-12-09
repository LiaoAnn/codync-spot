// Source: leepokai/Codync v2.58.3, Apache-2.0,
// apps/ios/Kit/Sources/CodyncKit/Design/NotificationDotView.swift.
// Ported and modified: Canvas View, Spot sizes/shared colors; BotDot has no seen state.
package dev.codyncspot.ui.avatar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import dev.codyncspot.R
import dev.codyncspot.model.BotDot
import dev.codyncspot.ui.common.BotDotIndicator
import kotlin.math.min

/** One dot, no number. Pages may request 24 px for a large bot page. */
class BotDotView(context: Context, private val diameterPx: Int = 16) : View(context), BotDotIndicator {
    override val view: View get() = this
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        require(diameterPx > 0)
        visibility = GONE
    }

    override fun bind(dot: BotDot?) {
        visibility = if (dot == null) GONE else VISIBLE
        contentDescription = dot?.let { context.dotText(it) }
        if (dot != null) {
            paint.color = context.getColor(
                when (dot) {
                    BotDot.NEEDS_YOU -> R.color.spot_dot_needs_you
                    BotDot.FAILED -> R.color.spot_dot_failed
                    BotDot.UNREAD -> R.color.spot_dot_unread
                },
            )
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(resolveSize(diameterPx, widthMeasureSpec), resolveSize(diameterPx, heightMeasureSpec))

    override fun onDraw(canvas: Canvas) {
        canvas.drawCircle(width / 2f, height / 2f, min(width, height) / 2f, paint)
    }
}
