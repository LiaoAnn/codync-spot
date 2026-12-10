package dev.codyncspot.ui.bot

import android.app.Activity
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.UpdateSide
import dev.codyncspot.ui.bot.BotPageTestKit.bounds
import dev.codyncspot.ui.bot.BotPageTestKit.measure
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BotHeaderRequirementsTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val longHost = SpotFixtures.oddities.hosts.single()
    private val mine = SpotFixtures.host(SpotFixtures.mine, SpotFixtures.mineBots)

    @After
    fun normalFont() = RuntimeEnvironment.setFontScale(1f)

    @Test
    fun headerAndConnectionNoticeAvoidArrowsAtEveryScaleAndShift() {
        val links = listOf(
            HostLink.Connected,
            HostLink.Offline,
            HostLink.Connecting,
            HostLink.NeedsPairing(PairingLoss.REVOKED),
            HostLink.NeedsPairing(PairingLoss.EXPIRED),
            HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED),
            HostLink.UpdateNeeded(UpdateSide.APP),
            HostLink.UpdateNeeded(UpdateSide.HOST),
        )
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            val page = BotPageTestKit.page(context, BotPageTestKit.official())
            for (host in listOf(mine, longHost)) {
                for (link in links) {
                    page.bind(host.bots.first(), host.copy(link = link))
                    assertShifts(page, "$scale $link")
                }
            }
        }
    }

    private fun assertShifts(page: BotPageView, state: String) {
        val shifts = listOf(-4, 0, 4).flatMap { dx -> listOf(-4, 0, 4).map { dy -> dx to dy } }
        for ((dx, dy) in shifts) {
            page.setRoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
            measure(page)
            val label = "$state ($dx,$dy)"
            BotPageTestKit.assertFits(page, label)
            assertArrowClearance(page, label, dx, dy)
            assertTrue(page.header.bottom < page.avatar.view.top)
            val rowTop = minOf(
                page.nameView.top,
                if (page.dot.view.visibility == View.VISIBLE) page.dot.view.top else page.nameView.top,
            )
            // Design 2c (#68): 12 px to the name's ink, 10 px to Android's taller (37 px) name box.
            assertTrue("$label name and dot retain their gap", rowTop >= page.avatar.view.bottom + 10)
            assertEquals(2, page.header.childCount)
            for (child in listOf(page.header.icon, page.header.name)) {
                val rect = bounds(child).apply { offset(page.header.left, page.header.top) }
                assertTrue(page.header.width > 0 && page.header.height > 0)
                assertTrue(bounds(page.header).contains(rect))
                BotPageTestKit.assertInCircle(label, rect, page.viewport)
            }
            if (page.noteView.visibility == View.VISIBLE) {
                assertTrue(page.noteView.top >= page.header.bottom)
                assertTrue(page.noteView.bottom < page.avatar.view.top)
                assertTrue(page.noteView.lineCount > 0)
                for (line in 0 until page.noteView.lineCount) {
                    assertEquals("$label notice line $line", 0, page.noteView.layout.getEllipsisCount(line))
                }
            }
        }
    }

    private fun assertArrowClearance(page: BotPageView, label: String, dx: Int, dy: Int) {
        val parts = BotPageTestKit.shown(page)
        assertTrue(parts.size >= 3)
        for (part in parts) {
            val rect = bounds(part).apply { offset(dx, dy) }
            for (arrow in listOf(Rect(8, 215, 34, 265), Rect(446, 215, 472, 265))) {
                assertFalse("$label $rect overlaps $arrow", Rect.intersects(rect, arrow))
            }
        }
    }

    @Test
    fun changingComputersClearsTheNoticeAndKeepsFullNamesForAccessibility() {
        val page = BotPageTestKit.page(context, BotPageTestKit.official())
        page.bind(longHost.bots.first(), longHost.copy(link = HostLink.Offline))
        measure(page)
        assertEquals(longHost.host.name, page.header.name.text.toString())
        assertEquals(1, page.header.name.lineCount)
        assertTrue(page.header.name.layout.getEllipsisCount(0) > 0)
        assertTrue(page.contentDescription.toString().contains(longHost.host.name))
        page.bind(mine.bots.first(), mine)
        measure(page)
        assertEquals(mine.host.name, page.header.name.text.toString())
        assertEquals(View.INVISIBLE, page.noteView.visibility)
        assertFalse(page.contentDescription.toString().contains("連不上"))
        assertFalse(page.header.isClickable)
        assertFalse(page.header.isLongClickable)
        assertEquals(2, page.header.childCount)
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 20f, 10f, 0)
        val up = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, 20f, 10f, 0)
        try {
            assertFalse(page.header.dispatchTouchEvent(down))
            assertFalse(page.header.dispatchTouchEvent(up))
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    @Test
    fun headerReallyMovesWithItsParentInsteadOfRecenteringToTheShiftedCircle() {
        val page = BotPageTestKit.page(context, BotPageTestKit.official())
        page.bind(mine.bots.first(), mine)
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val root = FrameLayout(controller.get()).apply {
                addView(page, FrameLayout.LayoutParams(480, 480))
            }
            controller.get().setContentView(root)
            measure(root)
            val before = IntArray(2).also { page.header.getLocationOnScreen(it) }
            page.setRoundViewport(236f, 244f, 240f, 454f)
            page.translationX = 4f
            page.translationY = -4f
            measure(root)
            val after = IntArray(2).also { page.header.getLocationOnScreen(it) }
            assertEquals(before[0] + 4, after[0])
            assertEquals(before[1] - 4, after[1])
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
