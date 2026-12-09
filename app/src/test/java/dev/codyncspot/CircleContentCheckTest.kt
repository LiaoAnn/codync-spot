package dev.codyncspot

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CircleContentCheckTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test fun rejectsTextBeforeMaskCanHideIt() {
        val root = root()
        root.addView(
            TextView(context).apply {
                text = "OUTSIDE"
                textSize = 24f
                setTextColor(Color.WHITE)
            },
            at(5, 5, 150, 50),
        )
        layout(root)
        val error = assertThrows(AssertionError::class.java) { CircleContentCheck.assertInside(root) }
        assertTrue(error.message.orEmpty().contains("OUTSIDE"))
        // Moving the same content inward fixes the failure; full-frame backgrounds are excluded.
        root.getChildAt(0).translationX = 160f
        root.getChildAt(0).translationY = 180f
        CircleContentCheck.assertInside(root)
    }

    @Test fun dotOutsideAncestorClipIsStillRejected() {
        val root = root()
        val parent = FrameLayout(context)
        parent.addView(pixel(), at(-10, 0, 1, 1))
        root.addView(parent, at(0, 0, 1, 1))
        layout(root)
        assertThrows(AssertionError::class.java) { CircleContentCheck.assertInside(root) }
        parent.translationX = 249f
        parent.translationY = 239f
        CircleContentCheck.assertInside(root)
    }

    @Test fun pixelCentresUseCallerCircleWithoutSafeInset() {
        val root = root()
        root.addView(pixel(), at(240, 0, 1, 1))
        layout(root)
        CircleContentCheck.assertInside(root) // (240.5, 0.5) is inside R240.
        val ink = CircleContentCheck.inspect(root, CircleContentCheck.Circle(240.5f, 1f, 0.5f)).single()
        assertEquals(0, ink.outside) // Exactly on the circle is permitted.
        assertEquals(0.0, ink.clearance, 0.00001)
        assertEquals(1, CircleContentCheck.inspect(root, CircleContentCheck.Circle(240f, 240f, 239f)).single().outside)
    }

    @Test fun includesParentTranslationAndScroll() {
        val root = root()
        val parent = FrameLayout(context).apply {
            translationX = 239f
            translationY = 239f
        }
        parent.addView(pixel(), at(10, 0, 1, 1))
        root.addView(parent, at(0, 0, 20, 20))
        layout(root)
        parent.scrollTo(10, 0)
        val ink = CircleContentCheck.inspect(root, CircleContentCheck.Circle(239.5f, 239.5f, 1f)).single()
        assertEquals(0, ink.outside)
        assertEquals(1, ink.pixels)
    }

    @Test fun refusesEmptyContentAndSkipsInvisibleLeaves() {
        val root = root()
        root.addView(pixel().apply { visibility = View.INVISIBLE }, at(0, 0, 1, 1))
        layout(root)
        assertThrows(IllegalStateException::class.java) { CircleContentCheck.assertInside(root) }
    }

    @Test fun rejectsUnregisteredCustomGroupDrawing() {
        val root = object : FrameLayout(context) {
            override fun onDraw(canvas: Canvas) {
                canvas.drawColor(Color.WHITE)
            }
        }
        layout(root)
        assertThrows(IllegalStateException::class.java) { CircleContentCheck.inspect(root) }
        assertTrue(CircleContentCheck.inspect(root, groupInk = { { _ -> Unit } }).isEmpty())
    }

    private fun root() = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }

    private fun pixel() = object : View(context) {
        override fun onDraw(canvas: Canvas) {
            canvas.drawRect(0f, 0f, 1f, 1f, Paint().apply { color = Color.WHITE })
        }
    }

    private fun at(x: Int, y: Int, width: Int, height: Int) = FrameLayout.LayoutParams(width, height).apply {
        leftMargin = x
        topMargin = y
    }

    private fun layout(view: View) {
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        view.measure(spec, spec)
        view.layout(0, 0, 480, 480)
    }
}
