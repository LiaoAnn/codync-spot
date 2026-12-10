package dev.codyncspot.ui.hostselector

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSelectorState
import dev.codyncspot.model.PairingLoss
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectorVisualBalanceTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @After fun restore() = RuntimeEnvironment.setFontScale(1f)

    private fun menu(link: HostLink, selected: HostFilter = HostFilter.All): HostSelectorView =
        HostSelectorView(context).apply {
            render(
                HostSelectorState(
                    selected,
                    SpotFixtures.twoHosts.hosts.map {
                        if (it.host.id == SpotFixtures.work.id) it.copy(link = link) else it
                    },
                ),
            )
            setOpen(true)
            val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
            measure(spec, spec)
            layout(0, 0, 480, 480)
        }

    @Test fun visibleContentIsVerticallyCenteredInsideEveryEqualRow() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for (link in listOf(HostLink.Connected, HostLink.Offline, HostLink.NeedsPairing(PairingLoss.REVOKED))) {
                val menu = menu(link)
                for (row in menu.rows.filter { it.visibility == View.VISIBLE }) {
                    val children = (0 until row.childCount).map { row.getChildAt(it) }
                    val visible = children.filter { it.visibility == View.VISIBLE }
                    val top = visible.minOf { it.top }
                    val bottom = visible.maxOf { it.bottom }
                    assertEquals(
                        "visible block in " + row.contentDescription,
                        row.height / 2f,
                        (top + bottom) / 2f,
                        0.5f,
                    )
                    assertEquals(if (scale == 1f) 88 else 112, row.height)
                    val ink = visible.filterIsInstance<TextView>().map { text ->
                        inkBounds(text).apply { offset(text.left, text.top) }
                    }
                    val inkCenter = (ink.minOf { it.top } + ink.maxOf { it.bottom }) / 2f
                    assertEquals("real visible text block", row.height / 2f, inkCenter, 3f)
                }
            }
        }
    }

    @Test fun checkUsesAFixedColumnWhileActualNameInkSharesTheCircleCenter() {
        val menu = menu(HostLink.Connected)
        val positions = menu.rows.map { row ->
            val title = row.getChildAt(0) as TextView
            val ink = inkBounds(title)
            val center = row.left + title.left + (ink.left + ink.right) / 2f
            assertEquals("real name ink center: " + title.text, 240f, center, 2f)
            val checkX = ReflectionHelpers.getField<Float>(row, "checkX")
            checkX
        }
        assertEquals(listOf(14f, 14f, 14f), positions)
        menu.rows.forEach { assertEquals(it.height / 2f, ReflectionHelpers.getField<Float>(it, "checkY")) }
    }

    @Test fun statusHasNoTinyLeadingDotAndHealthyRowsReserveNoBlankLine() {
        val menu = menu(HostLink.Offline)
        assertFalse((menu.rows.last().getChildAt(1) as TextView).text.toString().startsWith("•"))
        for (row in menu.rows) {
            val detail = row.getChildAt(1) as TextView
            assertFalse(detail.text.toString().startsWith("•"))
            if (detail.text.isEmpty()) assertEquals(View.GONE, detail.visibility)
        }
        assertTrue((menu.rows.last().getChildAt(1) as TextView).text.toString().startsWith("連不上"))
    }

    @Test fun footerHasBalancedSeparationWithoutGrowingThePanel() {
        val menu = menu(HostLink.Connected)
        val footer = ReflectionHelpers.getField<TextView>(menu, "hint")
        val panel = ReflectionHelpers.getField<RectF>(menu, "panelBounds")
        val rowsBottom = menu.rows.filter { it.visibility == View.VISIBLE }.maxOf { it.bottom }
        assertEquals(8, footer.top - rowsBottom)
        assertEquals(8f, panel.bottom - footer.bottom)
        val ink = inkBounds(footer)
        val topGap = footer.top + ink.top - rowsBottom
        val bottomGap = panel.bottom - footer.top - ink.bottom
        assertTrue("footer visible ink gaps " + topGap + "/" + bottomGap, abs(topGap - bottomGap) <= 2f)
        assertTrue(panel.height() <= 332f)
    }

    @Test fun healthReflowDoesNotMoveRowsPanelOrTheFixedSelectionColumn() {
        val menu = menu(HostLink.Connected)
        val rowBounds = menu.rows.map { Rect(it.left, it.top, it.right, it.bottom) }
        val panel = RectF(ReflectionHelpers.getField<RectF>(menu, "panelBounds"))
        for (link in listOf(HostLink.Offline, HostLink.NeedsPairing(PairingLoss.REVOKED), HostLink.Connected)) {
            menu.render(
                HostSelectorState(
                    HostFilter.All,
                    SpotFixtures.twoHosts.hosts.map {
                        if (it.host.id == SpotFixtures.work.id) it.copy(link = link) else it
                    },
                ),
            )
            val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
            menu.measure(spec, spec)
            menu.layout(0, 0, 480, 480)
            assertEquals(rowBounds, menu.rows.map { Rect(it.left, it.top, it.right, it.bottom) })
            assertEquals(panel, ReflectionHelpers.getField<RectF>(menu, "panelBounds"))
            menu.rows.forEach {
                assertEquals(14f, ReflectionHelpers.getField<Float>(it, "checkX"))
                assertEquals(it.height / 2f, ReflectionHelpers.getField<Float>(it, "checkY"))
            }
        }
    }

    @Test fun openMenuBackdropDoesNotLeakADotAtTheRoundedPanelCorner() {
        assertEquals(
            "the page behind cannot make a dirty bump at the panel edge",
            backdropPixel(Color.BLACK),
            backdropPixel(Color.WHITE),
        )
    }

    private fun backdropPixel(color: Int): Int {
        val root = FrameLayout(context).apply {
            setBackgroundColor(color)
            addView(menu(HostLink.Connected), FrameLayout.LayoutParams(480, 480))
        }
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        root.measure(spec, spec)
        root.layout(0, 0, 480, 480)
        val bitmap = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888)
        try {
            root.draw(Canvas(bitmap))
            return bitmap.getPixel(74, 391)
        } finally {
            bitmap.recycle()
        }
    }

    private fun inkBounds(view: TextView): Rect {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        try {
            view.draw(Canvas(bitmap))
            var left = bitmap.width
            var top = bitmap.height
            var right = 0
            var bottom = 0
            for (index in 0 until bitmap.width * bitmap.height) {
                val x = index % bitmap.width
                val y = index / bitmap.width
                if (Color.alpha(bitmap.getPixel(x, y)) > 0) {
                    left = minOf(left, x)
                    top = minOf(top, y)
                    right = maxOf(right, x + 1)
                    bottom = maxOf(bottom, y + 1)
                }
            }
            assertTrue("actual text ink: " + view.text, right > left && bottom > top)
            return Rect(left, top, right, bottom)
        } finally {
            bitmap.recycle()
        }
    }
}
