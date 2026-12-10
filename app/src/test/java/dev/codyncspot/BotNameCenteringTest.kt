package dev.codyncspot

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.widget.TextView
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.HostLink
import dev.codyncspot.ui.bot.BotPageTestKit
import dev.codyncspot.ui.overview.OverviewPageView
import dev.codyncspot.ui.selection.projectOverview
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
class BotNameCenteringTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @After fun restoreFont() = RuntimeEnvironment.setFontScale(1f)

    private fun overview(): OverviewPageView {
        val factories = BotPageTestKit.official()
        return OverviewPageView(
            context,
            factories.first,
            dev.codyncspot.ui.common.BotDotFactory { dev.codyncspot.ui.avatar.BotDotView(it) },
            factories.third,
            BotPageTestKit.clock,
        )
    }

    @Test fun overviewNamesStayOnTheAvatarCenterWithOrWithoutAHangingDot() {
        for (scale in listOf(1f, 1.3f)) verifyOverview(scale, "助理")
    }

    @Test fun overviewLongNamesAndHangingDotsStayInsideTheirFixedLabelSpans() {
        for (scale in listOf(1f, 1.3f)) verifyOverview(scale, "非常長的機器人名稱 Code Review")
    }

    private fun verifyOverview(scale: Float, name: String) {
        RuntimeEnvironment.setFontScale(scale)
        val page = overview()
        var expected: List<Rect>? = null
        for (dot in listOf(null, BotDot.UNREAD, BotDot.NEEDS_YOU, null)) {
            val source = SpotFixtures.twoHosts.copy(
                hosts = SpotFixtures.twoHosts.hosts.map { host ->
                    host.copy(link = HostLink.Connected, bots = host.bots.map { it.copy(name = name, dot = dot) })
                },
            )
            page.bind(projectOverview(source).pages.first(), dev.codyncspot.model.HostHealthSummary(source.hosts))
            BotPageTestKit.measure(page)
            val bounds = page.cells.map { Rect(it.name.left, it.name.top, it.name.right, it.name.bottom) }
            if (expected == null) expected = bounds else assertEquals("dot does not move names", expected, bounds)
            for (cell in page.cells) {
                assertEquals(
                    "name shares avatar center",
                    (cell.avatarView.left + cell.avatarView.right) / 2f,
                    (cell.name.left + cell.name.right) / 2f,
                    0.5f,
                )
                assertEquals(6, cell.name.left - cell.dotView.right)
                assertTrue("hanging dot stays in label span", cell.dotView.left >= cell.labelLo)
                assertTrue("name stays in label span", cell.name.right <= cell.labelHi)
            }
        }
    }

    @Test fun actualOverviewNameInkIsCenteredForShortAndEllipsizedNames() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for (name in listOf("助理", "非常長的機器人名稱 Code Review")) verifyInk(name)
        }
    }

    private fun verifyInk(name: String) {
        val page = overview()
        val source = SpotFixtures.twoHosts.copy(
            hosts = SpotFixtures.twoHosts.hosts.map { host ->
                host.copy(bots = host.bots.map { it.copy(name = name, dot = BotDot.UNREAD) })
            },
        )
        page.bind(projectOverview(source).pages.first(), dev.codyncspot.model.HostHealthSummary(source.hosts))
        BotPageTestKit.measure(page)
        for (cell in page.cells) {
            val ink = inkBounds(cell.name)
            assertEquals(
                "real name ink " + cell.name.text,
                cell.width / 2f,
                cell.name.left + ink.exactCenterX(),
                2f,
            )
        }
    }

    @Test fun hangingNamesAndDotsFitAllNineBurnInOffsetsAtBothFonts() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for (dx in listOf(-4, 0, 4)) for (dy in listOf(-4, 0, 4)) verifyOffset(dx, dy)
        }
    }

    private fun verifyOffset(dx: Int, dy: Int) {
        val circle = dev.codyncspot.ui.bot.RoundViewport(240f + dx, 240f + dy, 240f, 450f)
        val page = overview()
        page.setRoundViewport(circle.centerX, circle.centerY, circle.radius, circle.contentBottom)
        page.bind(
            projectOverview(SpotFixtures.twoHosts).pages.first(),
            dev.codyncspot.model.HostHealthSummary(SpotFixtures.twoHosts.hosts),
        )
        BotPageTestKit.measure(page)
        for (cell in page.cells) {
            assertEquals(cell.width / 2f, (cell.name.left + cell.name.right) / 2f, 0.5f)
            for (child in listOf(cell.name, cell.dotView)) {
                val bounds = Rect(child.left, child.top, child.right, child.bottom)
                bounds.offset(cell.left, cell.top)
                BotPageTestKit.assertInCircle("overview/$dx/$dy", bounds, circle)
            }
        }
        val bot = BotPageTestKit.page(context, BotPageTestKit.official())
        bot.setRoundViewport(circle.centerX, circle.centerY, circle.radius, circle.contentBottom)
        val host = SpotFixtures.twoHosts.hosts.first()
        bot.bind(host.bots.first().copy(name = "很長很長的 Code Review 機器人名稱", dot = BotDot.UNREAD), host)
        BotPageTestKit.measure(bot)
        assertEquals(240f, (bot.nameView.left + bot.nameView.right) / 2f, 0.5f)
        BotPageTestKit.assertFits(bot, "bot/$dx/$dy")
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
            assertTrue("actual visible text ink", right > left && bottom > top)
            return Rect(left, top, right, bottom)
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun botNameStaysOnThePageCenterWithOrWithoutAHangingDot() {
        for (scale in listOf(1f, 1.3f)) verifyBot(scale, "助理")
    }

    @Test fun botLongNameAndDotStayInTheCircleWithoutChangingTheNameAnchor() {
        for (scale in listOf(1f, 1.3f)) verifyBot(scale, "非常長的機器人名稱 Code Review 審查")
    }

    private fun verifyBot(scale: Float, name: String) {
        RuntimeEnvironment.setFontScale(scale)
        val page = BotPageTestKit.page(context, BotPageTestKit.official())
        val host = SpotFixtures.twoHosts.hosts.first()
        var expected: Rect? = null
        for (dot in listOf(null, BotDot.UNREAD, BotDot.NEEDS_YOU, null)) {
            page.bind(host.bots.first().copy(name = name, dot = dot), host)
            BotPageTestKit.measure(page)
            val bounds = BotPageTestKit.bounds(page.nameView)
            if (expected == null) expected = bounds else assertEquals("dot does not move bot name", expected, bounds)
            assertEquals(240f, bounds.exactCenterX(), 0.5f)
            assertEquals(8, page.nameView.left - page.dot.view.right)
            BotPageTestKit.assertFits(page, "$scale/$dot")
            if (page.dot.view.visibility == View.VISIBLE) {
                BotPageTestKit.assertInCircle("hanging dot", BotPageTestKit.bounds(page.dot.view), page.viewport)
            }
        }
    }
}
