// Idea from leepokai/Codync v2.58.3 (Apache-2.0): apps/ios/Kit/Sources/CodyncUI/ComputerBadge.swift and
// apps/desktop/src/renderer/views/ComputerBadge.tsx pick a computer icon from the host's device.
// Ported and modified: the icons are drawn here with Canvas lines (Apple's SF Symbols are not used).
package dev.codyncspot.ui.overview

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import dev.codyncspot.R

/** A small line drawing of the host's computer, chosen by [dev.codyncspot.model.HostRef.device]. */
internal class ComputerIconView(
    context: Context,
) : View(context) {
    /** A rounded rectangle, in fractions of the icon's size. */
    internal data class Box(val l: Float, val t: Float, val r: Float, val b: Float, val corner: Float)

    /** A line, in fractions of the icon's size. */
    internal data class Line(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

    /** A filled dot, in fractions of the icon's size. */
    internal data class Dot(val x: Float, val y: Float, val radius: Float)

    /** One arc of a closed outline: its oval in fractions of the icon's size, start and sweep in degrees. */
    internal data class Arc(val l: Float, val t: Float, val r: Float, val b: Float, val start: Float, val sweep: Float)

    /** One icon: outlined boxes, lines, filled dots and arcs joined into one closed outline. */
    internal class Glyph(
        val boxes: List<Box> = emptyList(),
        val lines: List<Line> = emptyList(),
        val dots: List<Dot> = emptyList(),
        val outline: List<Arc> = emptyList(),
    )

    var glyph = MONITOR
        private set
    private var sizePx = 0
    private val box = RectF()
    private val path = Path()
    private val stroke =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = context.getColor(R.color.spot_text_secondary)
        }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.spot_text_secondary) }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setDevice(device: String?) {
        val next =
            when (device) {
                "laptop" -> LAPTOP
                "macmini", "macstudio" -> BOX
                "macpro" -> TOWER
                "cloud" -> CLOUD
                else -> MONITOR // imac, desktop, linux, unknown
            }
        if (next === glyph) return
        glyph = next
        invalidate()
    }

    fun setSizePx(px: Int) {
        if (px == sizePx) return
        sizePx = px
        requestLayout()
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) = setMeasuredDimension(sizePx, sizePx)

    override fun onDraw(canvas: Canvas) {
        val s = width.toFloat()
        stroke.strokeWidth = s * STROKE
        for (it in glyph.boxes) {
            box.set(it.l * s, it.t * s, it.r * s, it.b * s)
            canvas.drawRoundRect(box, it.corner * s, it.corner * s, stroke)
        }
        for (it in glyph.lines) canvas.drawLine(it.x1 * s, it.y1 * s, it.x2 * s, it.y2 * s, stroke)
        for (it in glyph.dots) canvas.drawCircle(it.x * s, it.y * s, it.radius * s, fill)
        if (glyph.outline.isNotEmpty()) {
            path.reset()
            for (it in glyph.outline) path.arcTo(it.l * s, it.t * s, it.r * s, it.b * s, it.start, it.sweep, false)
            path.close()
            canvas.drawPath(path, stroke)
        }
    }

    internal companion object {
        private const val STROKE = 1 / 12f
        val LAPTOP =
            Glyph(
                boxes = listOf(Box(0.18f, 0.22f, 0.82f, 0.66f, 0.06f)),
                lines = listOf(Line(0.06f, 0.8f, 0.94f, 0.8f)),
            )
        val MONITOR =
            Glyph(
                boxes = listOf(Box(0.1f, 0.16f, 0.9f, 0.66f, 0.06f)),
                lines = listOf(Line(0.5f, 0.66f, 0.5f, 0.82f), Line(0.32f, 0.84f, 0.68f, 0.84f)),
            )
        val BOX =
            Glyph(
                boxes = listOf(Box(0.1f, 0.4f, 0.9f, 0.74f, 0.1f)),
                dots = listOf(Dot(0.5f, 0.57f, 0.04f)),
            )
        val TOWER =
            Glyph(
                boxes = listOf(Box(0.28f, 0.1f, 0.72f, 0.9f, 0.08f)),
                dots = listOf(Dot(0.5f, 0.3f, 0.04f), Dot(0.5f, 0.44f, 0.04f), Dot(0.5f, 0.58f, 0.04f)),
            )
        val CLOUD =
            Glyph(
                outline =
                listOf(
                    Arc(0.08f, 0.44f, 0.38f, 0.74f, 90f, 180f),
                    Arc(0.26f, 0.24f, 0.66f, 0.64f, 200f, 150f),
                    Arc(0.58f, 0.42f, 0.92f, 0.74f, 270f, 180f),
                ),
            )
    }
}
