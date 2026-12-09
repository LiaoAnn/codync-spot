package dev.codyncspot.ui.shell

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/**
 * A compact full-screen group centred as a whole. Widths follow each row's entire height.
 * Anchors belong to this view, so the shell's burn-in translation still moves the content on screen.
 * The four-pixel movement envelope constrains boxes, without shrinking the circle to an inset.
 */
internal open class RoundColumnLayout(
    context: Context,
) : ViewGroup(context) {
    private var circle = RoundViewport.DEFAULT
    private val optional = mutableSetOf<View>()
    private val rigid = mutableSetOf<View>()
    private val tops = HashMap<View, Int>()
    private val dropped = mutableSetOf<View>()
    private val density get() = resources.displayMetrics.density
    private val anchorX get() = measuredWidth / 2f
    private val anchorY get() = measuredHeight / 2f
    private val sideways get() = max(abs(anchorX - circle.centerX), SHIFT_DP * density) + 1f
    private val verticalShift get() = max(abs(anchorY - circle.centerY), SHIFT_DP * density)

    /** The moved viewport bounds rows; it never replaces their nominal anchor. */
    fun setCircle(centerX: Float, centerY: Float, radius: Float) {
        val next = RoundViewport(centerX, centerY, radius, centerY + radius)
        if (next == circle) return
        circle = next
        requestLayout()
    }

    fun addOptional(view: View) {
        optional += view
        addView(view)
    }

    /** A row of buttons keeps its natural width and touch targets. */
    fun addRigid(view: View) {
        rigid += view
        addView(view)
    }

    internal fun isDropped(view: View) = view in dropped

    private val shown get() = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != GONE }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        dropped.clear()
        var column = shown
        while (!spread(column) && column.any { it in optional }) {
            val drop = column.first { it in optional }
            dropped += drop
            column = column - drop
        }
        dropped.forEach {
            it.measure(
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY),
            )
        }
    }

    /** Keep related content together; circle constraints change row widths, never the nominal centre. */
    private fun spread(column: List<View>): Boolean {
        if (column.isEmpty()) return true
        val widths = column.associateWith { chord(anchorY, anchorY) }.toMutableMap()
        repeat(ROUNDS) {
            column.forEach { measureAt(it, widths.getValue(it)) }
            val height = column.sumOf { it.measuredHeight } + GAP_DP * density * (column.size - 1)
            var y = anchorY - height / 2f
            for (child in column) {
                val top = ceil(y).toInt()
                tops[child] = top
                widths[child] = chord(top.toFloat(), top + child.measuredHeight.toFloat())
                y += child.measuredHeight + GAP_DP * density
            }
        }
        return column.withIndex().all { (index, child) ->
            val top = tops.getValue(child)
            val width = chord(top.toFloat(), top + child.measuredHeight.toFloat())
            val previousBottom = if (index == 0) {
                top
            } else {
                tops.getValue(column[index - 1]) + column[index - 1].measuredHeight
            }
            child.measuredWidth > 0 && child.measuredHeight > 0 && child.measuredWidth <= width &&
                (index == 0 || top - previousBottom >= GAP_DP * density) &&
                textFits(child)
        }
    }

    private fun textFits(child: View): Boolean {
        val layout = (child as? TextView)?.layout ?: return true
        val room = child.measuredWidth - child.totalPaddingLeft - child.totalPaddingRight
        return (0 until layout.lineCount).all {
            layout.getLineWidth(it) <= room + TEXT_ROUNDING_PX &&
                (layout.getEllipsisCount(it) == 0 || child.contentDescription != null)
        }
    }

    private fun chord(top: Float, bottom: Float): Float {
        val far = max(abs(top - anchorY), abs(bottom - anchorY)) + verticalShift
        val square = circle.radius * circle.radius - far * far
        return if (square <= 0f) 0f else max(0f, 2 * (sqrt(square) - sideways))
    }

    private fun measureAt(child: View, width: Float) {
        child.forceLayout()
        val spec = if (child in rigid) {
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        } else {
            MeasureSpec.makeMeasureSpec(floor(width).toInt().coerceAtLeast(0), MeasureSpec.AT_MOST)
        }
        child.measure(spec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (child in shown) {
            if (child in dropped) {
                child.layout(0, 0, 0, 0)
            } else {
                val left = (anchorX - child.measuredWidth / 2f).toInt()
                val top = tops[child] ?: 0
                child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
            }
        }
    }

    private companion object {
        const val TEXT_ROUNDING_PX = 0.5f
        const val SHIFT_DP = 4f
        const val GAP_DP = 12f
        const val ROUNDS = 8
    }
}
