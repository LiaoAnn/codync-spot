package dev.codyncspot

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * Pre-mask ink audit. Structural ViewGroup backgrounds deliberately do not count as important content.
 * Leaves are drawn separately, so ancestor clipping, opaque siblings and the final round mask cannot hide ink.
 * Custom groups which paint content (e.g. pager arrows) supply that drawing through [groupInk].
 * Coordinates are in root space; callers explicitly exclude hidden/adjacent settled pages through [skip].
 */
internal object CircleContentCheck {
    data class Circle(val x: Float = 240f, val y: Float = 240f, val radius: Float = 240f)

    data class Ink(val label: String, val pixels: Int, val outside: Int, val clearance: Double)

    fun assertInside(root: View, circle: Circle = Circle()) {
        val ink = inspect(root, circle)
        check(ink.isNotEmpty()) { "No important ink inspected" }
        val failures = ink.filter { it.outside > 0 }
        if (failures.isNotEmpty()) throw AssertionError(failures.joinToString("\n"))
    }

    fun inspect(
        root: View,
        circle: Circle = Circle(),
        skip: (View) -> Boolean = { false },
        groupInk: (ViewGroup) -> ((Canvas) -> Unit)? = { null },
    ): List<Ink> {
        require(circle.radius > 0)
        val result = mutableListOf<Ink>()
        fun visit(view: View, x: Float, y: Float, path: String) {
            if (view.visibility != View.VISIBLE || view.alpha == 0f || skip(view)) return
            require(view.scaleX == 1f && view.scaleY == 1f && view.rotation == 0f) {
                "Unsupported transform at $path; extend the checker rather than silently ignoring it"
            }
            if (view is ViewGroup) {
                val painter = groupInk(view)
                check(painter != null || !hasCustomDrawing(view)) {
                    "$path has custom group drawing; register groupInk explicitly"
                }
                painter?.let { raster(view, circle, x, y, "$path/own", result, it) }
                for (i in 0 until view.childCount) {
                    val child = view.getChildAt(i)
                    visit(
                        child,
                        x + child.x - view.scrollX,
                        y + child.y - view.scrollY,
                        "$path/$i:${child.javaClass.simpleName}",
                    )
                }
            } else {
                val label = if (view is TextView) "$path '${view.text}'" else path
                raster(view, circle, x, y, label, result) { view.draw(it) }
            }
        }
        visit(root, 0f, 0f, root.javaClass.simpleName)
        return result
    }

    /** Draw a real parent composition on an unmasked, padded canvas (e.g. actual pager arrows). */
    fun drawing(root: View, label: String, draw: (Canvas) -> Unit): List<Ink> =
        mutableListOf<Ink>().also { raster(root, Circle(), 0f, 0f, label, it, draw) }

    private fun hasCustomDrawing(view: ViewGroup): Boolean {
        var type: Class<*>? = view.javaClass
        while (type != null && !type.name.startsWith("android.")) {
            val names = setOf("onDraw", "dispatchDraw", "draw")
            if (type.declaredMethods.any { it.name in names }) return true
            type = type.superclass
        }
        return false
    }

    @Suppress("LongParameterList") // Raster source, root-space position, identity, output and painter.
    private fun raster(
        view: View,
        circle: Circle,
        x: Float,
        y: Float,
        label: String,
        result: MutableList<Ink>,
        draw: (Canvas) -> Unit,
    ) {
        if (view.width <= 0 || view.height <= 0) return
        val bitmap = Bitmap.createBitmap(view.width + PAD * 2, view.height + PAD * 2, Bitmap.Config.ARGB_8888)
        try {
            draw(Canvas(bitmap).apply { translate(PAD.toFloat(), PAD.toFloat()) })
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            var count = 0
            var outside = 0
            var clearance = Double.POSITIVE_INFINITY
            pixels.forEachIndexed { index, color ->
                if (Color.alpha(color) > 0) {
                    val px = index % bitmap.width
                    val py = index / bitmap.width
                    check(px > 0 && py > 0 && px < bitmap.width - 1 && py < bitmap.height - 1) {
                        "$label ink reaches audit canvas edge; increase PAD"
                    }
                    val dx = x + px - PAD + 0.5 - circle.x
                    val dy = y + py - PAD + 0.5 - circle.y
                    val remaining = circle.radius - kotlin.math.sqrt(dx * dx + dy * dy)
                    clearance = minOf(clearance, remaining)
                    count++
                    if (remaining < 0) outside++
                }
            }
            if (count > 0) result += Ink(label, count, outside, clearance)
        } finally {
            bitmap.recycle()
        }
    }

    private const val PAD = 32
}
