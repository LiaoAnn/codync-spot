package dev.codyncspot.ui.shell

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.abs
import kotlin.math.min

/** Original decorative chevrons. Bounds including stroke at 480px: x12..30 / 450..468, y219..261. */
internal class PagerArrows {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = STROKE_PX
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    fun draw(canvas: Canvas, pager: SwipePager, count: Int) {
        val width = pager.width
        val height = pager.height
        val index = pager.currentIndex
        val scroll = pager.scrollX
        if (count <= 1 || width <= 0) return
        val offset = abs(scroll.toLong() - index.toLong() * width) % width
        val distance = min(offset, width - offset)
        paint.alpha = (ALPHA * (1f - distance / (width / 2f))).toInt()
        if (paint.alpha == 0) return
        val save = canvas.save()
        // Android child drawing and display lists translate by -scrollX before dispatchDraw.
        // Counter only the page scroll; the shell's burn-in translation still applies to the whole pager.
        canvas.translate(scroll.toFloat(), 0f)
        if (index > 0) chevron(canvas, EDGE_PX + STROKE_PX / 2, height / 2f, 1f)
        if (index < count - 1) chevron(canvas, width - EDGE_PX - STROKE_PX / 2, height / 2f, -1f)
        canvas.restoreToCount(save)
    }

    private fun chevron(canvas: Canvas, tipX: Float, cy: Float, direction: Float) {
        val backX = tipX + direction * (WIDTH_PX - STROKE_PX)
        val half = (HEIGHT_PX - STROKE_PX) / 2
        path.rewind()
        path.moveTo(backX, cy - half)
        path.lineTo(tipX, cy)
        path.lineTo(backX, cy + half)
        val save = canvas.save()
        val left = min(tipX, backX) - STROKE_PX / 2
        // Some native rasterizers leave a one-pixel cap fringe; keep the declared hint reservation exact.
        canvas.clipRect(left, cy - HEIGHT_PX / 2, left + WIDTH_PX, cy + HEIGHT_PX / 2)
        canvas.drawPath(path, paint)
        canvas.restoreToCount(save)
    }

    private companion object {
        const val EDGE_PX = 12f
        const val WIDTH_PX = 18f
        const val HEIGHT_PX = 42f
        const val STROKE_PX = 5f
        const val ALPHA = 97 // White at 38% opacity; no continuous animation.
    }
}
