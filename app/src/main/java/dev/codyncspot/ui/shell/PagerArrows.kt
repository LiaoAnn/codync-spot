package dev.codyncspot.ui.shell

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.abs
import kotlin.math.min

/** Original decorative chevrons. Bounds including stroke at 480px: x12..24 / 456..468, y226..254. */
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
        canvas.drawPath(path, paint)
    }

    private companion object {
        const val EDGE_PX = 12f
        const val WIDTH_PX = 12f
        const val HEIGHT_PX = 28f
        const val STROKE_PX = 3f
        const val ALPHA = 97 // White at 38% opacity; no continuous animation.
    }
}
