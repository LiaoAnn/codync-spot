package dev.codyncspot.ui.shell

import android.view.View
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
class RoundColumnLayoutTest {
    private val context = RuntimeEnvironment.getApplication()

    private fun block(height: Int) = View(context).apply { minimumHeight = height }

    /** A column right at the height limit, with the circle moved up by burn-in: no row may end up with no width. */
    @Test fun aColumnAtTheLimitDropsTheOptionalRowRatherThanSqueezingARowToNothing() {
        val column = RoundColumnLayout(context)
        val optional = block(100)
        column.addOptional(optional)
        val rows = List(3) { block(120) }
        rows.forEach { column.addView(it) }
        column.setCircle(240f, 236f, 240f)
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        column.measure(spec, spec)
        column.layout(0, 0, 480, 480)
        assertTrue("every row keeps a width: ${rows.map { it.width }}", rows.all { it.width > 0 })
        assertTrue(column.isDropped(optional))
        for ((above, below) in rows.zipWithNext()) {
            assertTrue("mandatory rows overlap", below.top >= above.bottom)
        }
        for (row in rows) {
            assertInsideCircle("mandatory row", row.left, row.top + 4, row.right, row.bottom + 4)
        }
    }
}
