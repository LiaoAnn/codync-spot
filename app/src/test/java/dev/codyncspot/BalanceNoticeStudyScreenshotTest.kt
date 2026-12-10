package dev.codyncspot

import android.graphics.Canvas
import android.view.View
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.ui.overview.OverviewGeometry
import dev.codyncspot.ui.overview.OverviewPageView
import dev.codyncspot.ui.overview.RoundViewport
import dev.codyncspot.ui.shell.TransientHostFilterStore
import dev.codyncspot.ui.shell.host
import dev.codyncspot.ui.shell.idle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.ceil
import kotlin.math.floor

/**
 * UNADOPTED STUDY, never production behavior. The real app's children are re-laid out once by a test-only
 * alternative grid, then drawn natively without another measure pass. It removes the 64px notice reservation.
 * Reconnection would require returning to the production grid, moving/resizing bots: the owner's stated tradeoff.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BalanceNoticeStudyScreenshotTest {
    @Test fun unadoptedCollapsedNoticeStudy() {
        RuntimeEnvironment.setFontScale(1f)
        val app = SpotPresentation(
            RuntimeEnvironment.getApplication(),
            Clock { SpotFixtures.NOW },
            TransientHostFilterStore(),
        )
        app.bind(SpotFixtures.twoHosts)
        val screen = app.screen
        val activity = host(screen)
        try {
            screen.applyBurnIn(0, 0)
            idle(300)
            screen.setForeground(false)
            val page = screen.overviewPager.pageAt(0)!!.view as OverviewPageView
            val labelHeight = page.cells.maxOf { it.measureLabel() }
            // 118px is the largest 2px-step character that also leaves the complete Code Review label at 23sp.
            val plan = OverviewGeometry.plan(
                RoundViewport(240f, 240f, 240f, 407f),
                240f,
                240f,
                4,
                page.headerName.bottom + 16f,
                labelHeight.toFloat(),
            )
            assertEquals(118, plan.avatarPx)
            page.cells.forEachIndexed { index, cell ->
                val slot = plan.slots[index]
                cell.avatar.setSizePx(plan.avatarPx)
                cell.avatarPx = plan.avatarPx
                cell.labelHeight = labelHeight
                val width = (slot.cellHalf * 2).toInt()
                val left = (slot.centerX - width / 2f).toInt()
                cell.labelLo = ceil(slot.labelLo).toInt() - left
                cell.labelHi = floor(slot.labelHi).toInt() - left
                cell.forceLayout()
                cell.measure(exact(width), exact(plan.cellHeight.toInt()))
                cell.layout(left, slot.top.toInt(), left + width, slot.top.toInt() + cell.measuredHeight)
            }
            val review = page.cells.single { it.name.text.toString() == "Code Review" }
            assertEquals(0, review.name.layout.getEllipsisCount(0))
            assertTrue(page.cells.first().top - page.headerName.bottom >= 16)
            val drawing = object : View(screen.context) {
                override fun onDraw(canvas: Canvas) = screen.draw(canvas)
            }
            RoundShot.capture(drawing, "balance-normal-study-collapsed-notice")
        } finally {
            activity.finish()
        }
    }

    private fun exact(px: Int) = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)
}
