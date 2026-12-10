package dev.codyncspot.ui.hostselector

import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.widget.TextView
import dev.codyncspot.RoundShot
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSelectorState
import dev.codyncspot.model.PairingLoss
import org.junit.After
import org.junit.Assert.assertEquals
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
class SelectorEqualRowsTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @After fun restore() = RuntimeEnvironment.setFontScale(1f)

    private fun menu(selected: HostFilter, link: HostLink): HostSelectorView {
        val hosts = SpotFixtures.twoHosts.hosts.map {
            if (it.host.id == SpotFixtures.work.id) it.copy(link = link) else it
        }
        return HostSelectorView(context).apply {
            render(HostSelectorState(selected, hosts))
            setOpen(true)
            val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
            measure(spec, spec)
            layout(0, 0, 480, 480)
        }
    }

    @Test fun allRowsHaveEqualBoundsAndCenterTheirVisibleContent() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for (link in listOf(HostLink.Connected, HostLink.Offline, HostLink.NeedsPairing(PairingLoss.REVOKED))) {
                for (selected in listOf(
                    HostFilter.All,
                    HostFilter.Single(SpotFixtures.mine.id),
                    HostFilter.Single(SpotFixtures.work.id),
                )) assertRows(scale, link, selected)
            }
        }
    }

    private fun assertRows(scale: Float, link: HostLink, selected: HostFilter) {
        val menu = menu(selected, link)
        val visible = menu.rows.filter { it.visibility == View.VISIBLE }
        val measurements = visible.map { row ->
            val title = row.getChildAt(0) as TextView
            listOf(
                row.width,
                row.height,
                row.paddingTop,
                row.paddingBottom,
                row.paddingLeft,
                row.paddingRight,
                title.left,
                title.width,
            )
        }
        assertTrue(visible.size >= 2)
        assertTrue("font $scale $link measured rows: $measurements", measurements.all { it == measurements.first() })
        for (row in visible) {
            assertEquals(if (scale == 1f) 88 else 112, row.height)
            assertEquals(2, row.childCount)
            val detail = row.getChildAt(1) as TextView
            assertEquals(View.GONE, menu.rows.first().getChildAt(1).visibility)
            val visible = (0 until row.childCount).map { row.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
            val center = (visible.minOf { it.top } + visible.maxOf { it.bottom }) / 2f
            assertEquals(row.height / 2f, center, 0.5f)
            assertTrue(detail.bottom <= row.height - row.paddingBottom)
        }
    }

    @Test fun selectionPaintCoversTheSameCompleteRowWithoutChangingTextInsets() {
        for (selected in listOf(
            HostFilter.All,
            HostFilter.Single(SpotFixtures.mine.id),
            HostFilter.Single(SpotFixtures.work.id),
        )) {
            val menu = menu(selected, HostLink.Connected)
            val path = RoundShot.capture(menu, "selector-equal-normal-" + menu.rows.indexOfFirst { it.isSelected })
            val image = android.graphics.BitmapFactory.decodeFile(path.path)
            val row = menu.rows.single { it.isSelected }
            assertEquals(Rect(0, 0, row.width, row.height), row.background.bounds)
            val center = row.left + row.width / 2
            val fill = Color.parseColor("#2A3444")
            val painted = (row.top until row.bottom).filter { image.getPixel(center, it) == fill }
            assertEquals(row.top, painted.first())
            assertEquals(row.bottom - 1, painted.last())
            assertEquals(88, row.height)
            val title = row.getChildAt(0) as TextView
            assertEquals(240f, row.left + title.left + title.width / 2f, 0.5f)
            assertTrue(!title.text.startsWith("✓"))
        }
    }
}
