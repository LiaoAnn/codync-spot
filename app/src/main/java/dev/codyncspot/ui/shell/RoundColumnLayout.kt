package dev.codyncspot.ui.shell

import android.content.Context
import android.view.View
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * A centred column shaped to the round screen: each child gets the circle's width at the height it ends up at (wide
 * through the middle, narrow near the top and bottom), so text wraps inside the circle instead of being cut by it. The
 * whole column is centred on the circle; no inner square, no inset beyond [edgePx]. Children marked optional (the
 * character) give way when the column wouldn't fit otherwise, e.g. at font scale 1.3.
 */
internal open class RoundColumnLayout(
    context: Context,
) : ViewGroup(context) {
    private var circle = RoundViewport.DEFAULT
    private val edgePx = EDGE_DP * resources.displayMetrics.density
    private val gapPx = GAP_DP * resources.displayMetrics.density
    private val optional = mutableSetOf<View>()
    private val rigid = mutableSetOf<View>()
    private val natural = HashMap<View, Int>()
    private val assigned = HashMap<View, Float>()
    private val tops = HashMap<View, Int>()
    private val dropped = mutableSetOf<View>()

    /** The visible circle in this view's own pixels (burn-in moves it); it bounds rows, never centres them. */
    fun setCircle(
        centerX: Float,
        centerY: Float,
        radius: Float,
    ) {
        val next = RoundViewport(centerX, centerY, radius, centerY + radius)
        if (next == circle) return
        circle = next
        requestLayout()
    }

    fun addOptional(view: View) {
        optional += view
        addView(view)
    }

    /** A child that must keep its natural width (a row of buttons): it never gets squeezed by the circle. */
    fun addRigid(view: View) {
        rigid += view
        addView(view)
    }

    internal fun isDropped(view: View) = view in dropped

    private val anchorX: Float get() = measuredWidth / 2f
    private val anchorY: Float get() = measuredHeight / 2f

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        dropped.clear()
        var column = shown
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        column.filter { it in rigid }.forEach {
            it.measure(unspecified, unspecified)
            natural[it] = it.measuredWidth
        }
        layoutColumn(column)
        while (!fits(column) && column.any { it in optional }) {
            val drop = column.first { it in optional }
            dropped += drop
            column = column - drop
            layoutColumn(column)
        }
        dropped.forEach {
            it.measure(
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY),
            )
        }
    }

    private val shown: List<View> get() = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != GONE }

    private fun fits(column: List<View>) =
        totalHeight(column) <= 2 * (circle.radius - edgePx) &&
            column.all { (assigned[it] ?: 0f) > 0f } &&
            column.filter { it in rigid }.all { (natural[it] ?: 0) <= (assigned[it] ?: 0f) }

    private fun totalHeight(column: List<View>) = column.sumOf { it.measuredHeight } + gapPx * max(column.size - 1, 0)

    /**
     * Measures [column] at the chord widths of where each child lands, a few rounds until the heights settle. The
     * column stays centred on this view's own centre (its nominal anchor, which the burn-in shift moves on screen); the
     * moved circle only limits how wide each row may be there.
     */
    private fun layoutColumn(column: List<View>) {
        val r = circle.radius - edgePx
        val sideways = abs(anchorX - circle.centerX)
        val widths = column.associateWith { 2 * (r - sideways) }.toMutableMap()
        repeat(ROUNDS) {
            column.forEach { measureAt(it, widths.getValue(it)) }
            var y = anchorY - totalHeight(column) / 2
            for (child in column) {
                val h = child.measuredHeight
                val far = max(abs(y - circle.centerY), abs(y + h - circle.centerY))
                widths[child] = if (far >= r) 0f else (2 * (sqrt(r * r - far * far) - sideways)).coerceAtLeast(0f)
                tops[child] = ceil(y).toInt()
                y += h + gapPx
            }
        }
        column.forEach { if (it.measuredWidth > widths.getValue(it)) measureAt(it, widths.getValue(it)) }
        assigned.clear()
        assigned.putAll(widths)
    }

    private fun measureAt(
        child: View,
        width: Float,
    ) {
        child.measure(
            MeasureSpec.makeMeasureSpec(width.toInt().coerceAtLeast(0), MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
    }

    override fun onLayout(
        changed: Boolean,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
    ) {
        for (child in shown) {
            if (child in dropped) {
                child.layout(0, 0, 0, 0)
                continue
            }
            val left = (anchorX - child.measuredWidth / 2f).toInt()
            val top = tops[child] ?: 0
            child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
        }
    }

    private companion object {
        const val EDGE_DP = 10f
        const val GAP_DP = 12f
        const val ROUNDS = 4
    }
}
