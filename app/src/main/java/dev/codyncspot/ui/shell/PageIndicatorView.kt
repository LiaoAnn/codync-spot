package dev.codyncspot.ui.shell

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.TypedValue
import android.view.View
import dev.codyncspot.R
import dev.codyncspot.ui.common.SpotType
import kotlin.math.ceil

/**
 * The page indicator under the pages. Overview: a row of dots up to [MAX_DOTS] pages (the current one bigger and
 * filled, the others rings: never colour alone), then "3/12". Single-bot pages use the same
 * bounded dots and numeric fallback. Nothing for one page.
 * It measures exactly its dots or its whole text box (font metrics, so it grows with the font scale); the shell places
 * it inside the circle and tells the pages where their content must end.
 */
class PageIndicatorView(
    context: Context,
) : View(context) {
    var pageCount: Int = 0
        private set
    var currentPage: Int = 0
        private set
    private var numbersOnly = false

    val showsDots: Boolean get() = !numbersOnly && pageCount <= MAX_DOTS
    val label: String get() = "${currentPage + 1}/$pageCount"

    private val res = context.resources
    private val density = res.displayMetrics.density
    private val small = DOT_DP / 2 * density
    private val big = CURRENT_DOT_DP / 2 * density
    private val gap = DOT_GAP_DP * density
    private val ring = RING_DP * density
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    internal val textPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.getColor(R.color.spot_text)
            textAlign = Paint.Align.CENTER
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SP, res.displayMetrics)
            typeface = SpotType.typeface()
        }

    init {
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun setPages(
        count: Int,
        current: Int,
        numbersOnly: Boolean,
    ) {
        val changed = count != pageCount || current != currentPage || numbersOnly != this.numbersOnly
        pageCount = count
        currentPage = current.coerceIn(0, maxOf(count - 1, 0))
        this.numbersOnly = numbersOnly
        visibility = if (count > 1) VISIBLE else GONE
        contentDescription = if (count > 1) context.getString(R.string.shell_page_of, currentPage + 1, count) else null
        if (changed) {
            requestLayout()
            invalidate()
        }
    }

    internal fun dotRadius(index: Int): Float = if (index == currentPage) big else small

    internal fun dotFilled(index: Int): Boolean = index == currentPage

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        if (showsDots) {
            val w = (pageCount - 1) * (2 * small + gap) + 2 * big
            setMeasuredDimension(ceil(w).toInt(), ceil(2 * big).toInt())
        } else {
            // The face's line box (ascent to descent): Noto Sans CJK's bounding box (top to bottom) is twice as tall.
            val metrics = textPaint.fontMetrics
            val w = textPaint.measureText(label)
            setMeasuredDimension(ceil(w).toInt(), ceil(metrics.descent - metrics.ascent).toInt())
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (pageCount <= 1) return
        if (!showsDots) {
            canvas.drawText(label, width / 2f, -textPaint.fontMetrics.ascent, textPaint)
            return
        }
        val cy = height / 2f
        var x = 0f
        for (i in 0 until pageCount) {
            val r = dotRadius(i)
            val cx = x + r
            if (dotFilled(i)) {
                dotPaint.style = Paint.Style.FILL
                dotPaint.color = context.getColor(R.color.spot_text)
                canvas.drawCircle(cx, cy, r, dotPaint)
            } else {
                dotPaint.style = Paint.Style.STROKE
                dotPaint.strokeWidth = ring
                dotPaint.color = context.getColor(R.color.spot_text_secondary)
                canvas.drawCircle(cx, cy, r - ring / 2, dotPaint)
            }
            x += 2 * r + gap
        }
    }

    companion object {
        const val MAX_DOTS = 7
        private const val TEXT_SP = 20f
        private const val DOT_DP = 10f
        private const val CURRENT_DOT_DP = 16f
        private const val DOT_GAP_DP = 10f
        private const val RING_DP = 2f
    }
}
