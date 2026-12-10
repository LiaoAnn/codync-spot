package dev.codyncspot.ui.hostselector

import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.TextView
import dev.codyncspot.RoundShot
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSelectorState
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.UpdateSide
import dev.codyncspot.ui.common.SpotType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectorPresentationTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @After fun restoreFont() = RuntimeEnvironment.setFontScale(1f)

    private fun state(link: HostLink) = HostSelectorState(
        HostFilter.All,
        SpotFixtures.twoHosts.hosts.map {
            if (it.host.id == SpotFixtures.work.id) it.copy(link = link) else it
        },
    )

    private fun menu(link: HostLink): HostSelectorView = HostSelectorView(context).apply {
        render(state(link))
        setOpen(true)
        measureMenu()
    }

    private fun View.measureMenu() {
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        measure(spec, spec)
        layout(0, 0, 480, 480)
    }

    @Test fun healthyRowsShowOnlyCenteredNamesInTheRegularFace() {
        val menu = menu(HostLink.Connected)
        assertEquals("全部", (menu.rows.first().getChildAt(0) as TextView).text.toString())
        for (row in menu.rows.drop(1)) {
            val name = row.getChildAt(0) as TextView
            val detail = row.getChildAt(1) as TextView
            assertEquals(Gravity.CENTER, name.gravity)
            assertSame(SpotType.typeface(), name.typeface)
            assertFalse(name.paint.isFakeBoldText)
            assertTrue(detail.text.isEmpty())
            assertEquals(View.INVISIBLE, detail.visibility)
        }
    }

    @Test fun problemsUseOneCenteredSecondaryLineAndKeepFullAccessibleDetails() {
        for (link in listOf(
            HostLink.Offline,
            HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED),
            HostLink.UpdateNeeded(UpdateSide.HOST),
            HostLink.UpdateNeeded(UpdateSide.APP),
        )) {
            val menu = menu(link)
            val row = menu.rows.last()
            val detail = row.getChildAt(1) as TextView
            assertEquals(Gravity.CENTER, detail.gravity)
            assertEquals(1, detail.maxLines)
            assertEquals(1, detail.lineCount)
            assertFalse(detail.text.toString().contains('\n'))
            assertEquals(0, detail.layout.getEllipsisCount(0))
            assertSame(SpotType.typeface(), detail.typeface)
            val description = row.contentDescription.toString()
            when (link) {
                HostLink.Offline -> assertTrue(description.contains("最後更新"))
                is HostLink.NeedsPairing -> assertTrue(description.contains("配對連結"))
                is HostLink.UpdateNeeded -> assertTrue(description.contains("更新"))
                else -> error("unreachable")
            }
        }
    }

    @Test fun todayHasOnlyTheTimeAndOlderUpdatesHaveADate() {
        val now = System.currentTimeMillis()
        val menu = HostSelectorView(context)
        val host = SpotFixtures.twoHosts.hosts.last()
        fun line(seen: Long): String {
            menu.render(
                HostSelectorState(HostFilter.All, listOf(host.copy(link = HostLink.Offline, lastSeenMillis = seen))),
            )
            menu.setOpen(true)
            menu.measureMenu()
            return (menu.rows.last().getChildAt(1) as TextView).text.toString()
        }
        val time = SimpleDateFormat("HH:mm", Locale.TAIWAN).format(Date(now))
        assertEquals("• 連不上 · $time", line(now))
        val yesterday = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_YEAR, -1)
        }.time
        val date = SimpleDateFormat("M/d HH:mm", Locale.TAIWAN).format(yesterday)
        assertEquals("• 連不上 · $date", line(yesterday.time))
    }

    @Test fun panelContainsItsFooterAndHasRoundedCornersAndAStrongScrim() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for (link in listOf(HostLink.Offline, HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED))) {
                val menu = menu(link)
                assertTrue(Color.alpha((menu.background as ColorDrawable).color) >= 240)
                val panel = ReflectionHelpers.getField<RectF>(menu, "panelBounds")
                val footer = ReflectionHelpers.getField<TextView>(menu, "hint")
                assertTrue(
                    panel.contains(
                        footer.left.toFloat(),
                        footer.top.toFloat(),
                        footer.right.toFloat(),
                        footer.bottom.toFloat(),
                    ),
                )
                if (link is HostLink.NeedsPairing) assertTrue(footer.text.toString().contains("配對連結"))
                val image = android.graphics.BitmapFactory.decodeFile(
                    RoundShot.capture(menu, "selector-design-internal-" + scale + "-" + link.javaClass.simpleName).path,
                )
                val corner = image.getPixel(panel.left.toInt() + 1, panel.top.toInt() + 1)
                val center = image.getPixel(panel.centerX().toInt(), panel.top.toInt() + 2)
                assertTrue("panel corner is rounded, not a square", Color.red(corner) < Color.red(center))
                for (row in menu.rows.filter { it.visibility == View.VISIBLE }) {
                    assertTrue(row.height >= 64)
                    assertTrue(
                        panel.contains(
                            row.left.toFloat(),
                            row.top.toFloat(),
                            row.right.toFloat(),
                            row.bottom.toFloat(),
                        ),
                    )
                }
            }
        }
    }

    @Test fun selectedCheckIsVisibleWithoutMovingOrPrefixingTheName() {
        val menu = menu(HostLink.Connected)
        val row = menu.rows.first()
        val name = row.getChildAt(0) as TextView
        val path = RoundShot.capture(menu, "selector-design-normal-selected-check")
        val bitmap = android.graphics.BitmapFactory.decodeFile(path.path)
        val x = (row.left + row.width / 2f - name.paint.measureText(name.text.toString()) / 2f - 20f).toInt()
        val y = row.top + name.top + name.height / 2
        val ink = (x until x + 14).sumOf { px ->
            (y - 8 until y + 8).count { py ->
                val color = bitmap.getPixel(px, py)
                Color.red(color) > 180 && Color.green(color) > 180 && Color.blue(color) > 180
            }
        }
        assertTrue("selected check has actual visible native ink", ink > 4)
        assertEquals("全部", name.text.toString())
    }

    @Test fun summaryUsesTheLocalCalendarAndClampsFutureOrUnknownUpdates() {
        val now = java.time.Instant.parse("2026-12-09T16:02:00Z").toEpochMilli()
        val seen = java.time.Instant.parse("2026-12-09T15:59:00Z").toEpochMilli()
        val host = SpotFixtures.twoHosts.hosts.last().copy(link = HostLink.Offline, lastSeenMillis = seen)
        val taipei = java.util.TimeZone.getTimeZone("Asia/Taipei")
        assertEquals("連不上 · 12/9 23:59", selectorHealthSummary(context, host, now, taipei))
        assertEquals("連不上 · 15:59", selectorHealthSummary(context, host, now, java.util.TimeZone.getTimeZone("UTC")))
        assertEquals(
            "連不上 · 00:02",
            selectorHealthSummary(context, host.copy(lastSeenMillis = now + 86_400_000), now, taipei),
        )
        assertEquals("連不上", selectorHealthSummary(context, host.copy(lastSeenMillis = null), now, taipei))
        assertTrue(selectorHealthDetails(context, host.copy(lastSeenMillis = null), now).contains("尚無更新紀錄"))
    }

    @Test fun textAndFooterStayInsideTheCircleAtEveryBurnInPose() {
        val offsets = listOf(-4, 0, 4).flatMap { dx -> listOf(-4, 0, 4).map { dy -> dx to dy } }
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for (link in listOf(HostLink.Offline, HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED))) {
                for ((dx, dy) in offsets) assertPose(scale, link, dx, dy)
            }
        }
    }

    private fun assertPose(scale: Float, link: HostLink, dx: Int, dy: Int) {
        val menu = menu(link)
        menu.setRoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
        menu.translationX = dx.toFloat()
        menu.translationY = dy.toFloat()
        val root = android.widget.FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            addView(menu)
            measureMenu()
        }
        val pose = listOf(scale, link.javaClass.simpleName, dx, dy).joinToString("-")
        val name = "selector-design-internal-shift-" + pose
        val bitmap = android.graphics.BitmapFactory.decodeFile(RoundShot.capture(root, name).path)
        for (row in menu.rows.filter { it.visibility == View.VISIBLE }) {
            val title = row.getChildAt(0) as TextView
            assertTextInCircle(row.left + title.left + dx, row.top + title.top + dy, title)
            assertTitleInk(bitmap, row.left + dx, row.top + dy, title)
            if (row.childCount > 1) {
                val detail = row.getChildAt(1) as TextView
                assertTextInCircle(row.left + detail.left + dx, row.top + detail.top + dy, detail)
            }
        }
        val footer = ReflectionHelpers.getField<TextView>(menu, "hint")
        assertTextInCircle(footer.left + dx, footer.top + dy, footer)
        for (line in 0 until footer.lineCount) assertEquals(0, footer.layout.getEllipsisCount(line))
    }

    private fun assertTextInCircle(left: Int, top: Int, text: TextView) {
        dev.codyncspot.ui.shell.assertInsideCircle(
            "selector " + text.text,
            left,
            top,
            left + text.width,
            top + text.height,
        )
    }

    private fun assertTitleInk(bitmap: android.graphics.Bitmap, left: Int, top: Int, title: TextView) {
        val ink = (left + title.left until left + title.right).sumOf { x ->
            (top + title.top until top + title.bottom).count { y ->
                val color = bitmap.getPixel(x, y)
                Color.red(color) > 160 && Color.green(color) > 160 && Color.blue(color) > 160
            }
        }
        assertTrue("native title really draws: " + title.text + " ink=" + ink, ink > 100)
    }

    @Test fun changingHealthKeepsTheSameNameAndDetailBoxes() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            val menu = menu(HostLink.Connected)
            val row = menu.rows.last()
            val title = row.getChildAt(0)
            val detail = row.getChildAt(1)
            val bounds = listOf(
                row.top,
                row.height,
                title.left,
                title.top,
                title.width,
                detail.left,
                detail.top,
                detail.height,
            )
            for (link in listOf(
                HostLink.Offline,
                HostLink.NeedsPairing(PairingLoss.REVOKED),
                HostLink.UpdateNeeded(UpdateSide.APP),
                HostLink.Connected,
            )) {
                menu.render(state(link))
                menu.measureMenu()
                assertSame(row, menu.rows.last())
                assertEquals(
                    bounds,
                    listOf(
                        row.top,
                        row.height,
                        title.left,
                        title.top,
                        title.width,
                        detail.left,
                        detail.top,
                        detail.height,
                    ),
                )
            }
        }
    }
}
