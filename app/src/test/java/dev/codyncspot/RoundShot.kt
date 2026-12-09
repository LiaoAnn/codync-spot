package dev.codyncspot

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import java.io.File

/**
 * Renders a view the way the Echo Spot shows it: 480x480 px (mdpi, 1 dp = 1 px), then everything
 * outside the visible circle (centre 240,240, radius 240, no inset) painted black.
 * Output: screenshots/round/<name>.png in the worktree (system property roundshots.dir).
 */
object RoundShot {
    const val SIZE = 480
    const val RADIUS = 240

    fun capture(view: View, name: String): File {
        val spec = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY)
        view.measure(spec, spec)
        view.layout(0, 0, SIZE, SIZE)
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        maskCircle(bitmap)
        val dir = File(System.getProperty("roundshots.dir") ?: "build/roundshots")
        dir.mkdirs()
        val file = File(dir, "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    /** True if pixel (x, y) is visible on the round screen: its centre lies inside the circle. */
    fun visible(x: Int, y: Int): Boolean {
        val dx = x + 0.5 - RADIUS
        val dy = y + 0.5 - RADIUS
        return dx * dx + dy * dy <= RADIUS.toDouble() * RADIUS
    }

    private fun maskCircle(bitmap: Bitmap) {
        val pixels = IntArray(SIZE * SIZE)
        bitmap.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        for (y in 0 until SIZE) {
            for (x in 0 until SIZE) {
                if (!visible(x, y)) pixels[y * SIZE + x] = Color.BLACK
            }
        }
        bitmap.setPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
    }
}
