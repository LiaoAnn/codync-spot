package dev.codyncspot.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import dev.codyncspot.R

/** Fixed-size, fixed-slot warning. The parent owns the complete accessible description. No animation or timer. */
@Suppress("MagicNumber") // Coordinates of the original 18px vector, not layout magic or third-party symbols.
internal class HostWarningView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.spot_text_secondary)
        strokeWidth = 1.6f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val triangle = Path().apply {
        moveTo(9f, 2f)
        lineTo(17f, 16f)
        lineTo(1f, 16f)
        close()
    }

    init {
        tag = "host-warning"
        visibility = INVISIBLE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
    }

    fun setWarning(on: Boolean) {
        visibility = if (on) VISIBLE else INVISIBLE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(SIZE_PX, SIZE_PX)

    override fun onDraw(canvas: Canvas) {
        paint.style = Paint.Style.STROKE
        canvas.drawPath(triangle, paint)
        canvas.drawLine(9f, 7f, 9f, 11f, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(9f, 13.5f, 0.9f, paint)
    }

    companion object {
        const val SIZE_PX = 18
        const val GAP_PX = 6
        const val SLOT_PX = SIZE_PX + GAP_PX
    }
}
