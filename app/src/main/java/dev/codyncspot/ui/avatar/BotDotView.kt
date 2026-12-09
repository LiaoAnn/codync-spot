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
import dev.codyncspot.ui.common.ShortFade
import kotlin.math.min

/** One dot, no number. Pages may request 24 px for a large bot page. */
class BotDotView(context: Context, private val diameterPx: Int = 16) : View(context), BotDotIndicator {
    override val view: View get() = this
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var dot: BotDot? = null
    private var seeded = false
    internal val feedback = ShortFade(this) { value ->
        paint.alpha = (value * OPAQUE).toInt()
        if (value == 0f && dot == null) visibility = INVISIBLE
        invalidate()
    }

    init {
        require(diameterPx > 0)
        visibility = INVISIBLE
    }

    override fun bind(dot: BotDot?) {
        val previous = this.dot
        val changed = seeded && previous != dot
        this.dot = dot
        val needsFeedback = changed && (
            previous == null && dot == BotDot.NEEDS_YOU ||
                previous == BotDot.NEEDS_YOU && dot == null
            )
        seeded = true
        if (dot != null || needsFeedback) visibility = VISIBLE
        contentDescription = dot?.let { context.dotText(it) }
        if (dot != null) updateColor(dot)
        if (changed || !needsFeedback && !feedback.running) {
            feedback.to(if (dot == null) 0f else 1f, FADE_MILLIS, needsFeedback)
        }
        invalidate()
    }

    private fun updateColor(dot: BotDot) {
        val opacity = paint.alpha
        paint.color = context.getColor(
            when (dot) {
                BotDot.NEEDS_YOU -> R.color.spot_dot_needs_you
                BotDot.FAILED -> R.color.spot_dot_failed
                BotDot.UNREAD -> R.color.spot_dot_unread
            },
        )
        paint.alpha = opacity
    }
    override fun setAnimating(on: Boolean) = feedback.setActive(on)

    override fun resetAnimation() {
        seeded = false
        feedback.snap(if (dot == null) 0f else 1f)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        feedback.attach()
    }

    override fun onDetachedFromWindow() {
        feedback.detach()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE && seeded) feedback.finish()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE && seeded) feedback.finish()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(resolveSize(diameterPx, widthMeasureSpec), resolveSize(diameterPx, heightMeasureSpec))

    private companion object {
        const val FADE_MILLIS = 140L
        const val OPAQUE = 255
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawCircle(width / 2f, height / 2f, min(width, height) / 2f, paint)
    }
}
