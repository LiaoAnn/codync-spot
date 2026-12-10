package dev.codyncspot.ui.bot

import android.graphics.BitmapFactory
import android.graphics.Rect
import android.view.View
import dev.codyncspot.RoundShot
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.model.UpdateSide
import dev.codyncspot.ui.avatar.BotDotView
import dev.codyncspot.ui.common.BotDotFactory
import dev.codyncspot.ui.shell.FakeOverviewPage
import dev.codyncspot.ui.shell.FakeScheduler
import dev.codyncspot.ui.shell.ShellBotPage
import dev.codyncspot.ui.shell.SpotScreenView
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

/** Real bot content, real shell arrows and indicator. No product selector or shared API is added. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BotHeaderDesignScreenshotTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val mine = SpotFixtures.host(SpotFixtures.mine, SpotFixtures.mineBots)
    private val longHost = SpotFixtures.oddities.hosts.single()
    private val variant = "b"

    @After
    fun normalFont() = RuntimeEnvironment.setFontScale(1f)

    @Test
    fun normalAndLargeFontWithShortAndLongNames() {
        for (font in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(font)
            shoot("normal-$font", mine, mine.bots.first())
            shoot("long-$font", longHost, longHost.bots.first())
        }
    }

    @Test
    fun hostProblemsKeepTheirOwnSpaceAtBothFontScales() {
        for (font in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(font)
            shoot("offline-$font", longHost.copy(link = HostLink.Offline), longHost.bots.first())
            val pairing = longHost.copy(link = HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED))
            shoot("pairing-$font", pairing, longHost.bots.first())
        }
        RuntimeEnvironment.setFontScale(1.3f)
        shoot("update-1.3", longHost.copy(link = HostLink.UpdateNeeded(UpdateSide.HOST)), longHost.bots.first())
    }

    @Test
    fun largeFontAtAllFourBurnInCorners() {
        RuntimeEnvironment.setFontScale(1.3f)
        val pairing = longHost.copy(link = HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED))
        for ((dx, dy) in listOf(-4 to -4, -4 to 4, 4 to -4, 4 to 4)) {
            shoot("shift-$dx-$dy", pairing, longHost.bots.first(), dx to dy)
        }
    }

    private fun shoot(label: String, host: HostSnapshot, target: BotSummary, offset: Pair<Int, Int> = 0 to 0) {
        val bots = botsAround(host, target)
        val state = SpotState(listOf(host.copy(bots = bots)), PairingState.Idle)
        val screen = SpotScreenView(
            context,
            { FakeOverviewPage(it) },
            { ctx ->
                val official = BotPageTestKit.official()
                val factories = Triple(official.first, BotDotFactory { BotDotView(it) }, official.third)
                DesignBotPage(BotPageTestKit.page(ctx, factories))
            },
            BotPageTestKit.clock,
            FakeScheduler(),
        ).apply {
            bind(state)
            openBot(target.key)
            applyBurnIn(offset.first, offset.second)
        }
        val file = RoundShot.capture(screen, "bot-v2-$variant-$label")
        val page = (screen.botPager.pageAt(screen.botPager.currentIndex) as DesignBotPage).view
        BotPageTestKit.assertFits(page, label)
        assertEquals(screen.selection.bots.indexOfFirst { it.key == target.key }, screen.botPager.currentIndex)
        assertTrue(page.characterSize in 140..240)
        for (part in BotPageTestKit.shown(page)) {
            val box = screenBounds(part)
            for (arrow in listOf(Rect(8, 215, 34, 265), Rect(446, 215, 472, 265))) {
                assertFalse("$label $box intersects $arrow", Rect.intersects(box, arrow))
            }
            assertFalse("$label overlaps footer", Rect.intersects(box, screenBounds(screen.indicator)))
        }
        val image = BitmapFactory.decodeFile(file.path)
        for (range in listOf(8 until 34, 446 until 472)) {
            val pixels = range.sumOf { x ->
                (215 until 265).count { y ->
                    image.getPixel(x, y) != context.getColor(dev.codyncspot.R.color.spot_background)
                }
            }
            assertTrue("$label actual arrow", pixels > 20)
        }
        val scale = context.resources.configuration.fontScale
        assertEquals(25f * scale, page.nameView.textSize, 0.5f) // Design 2c (#68).
        java.io.File(file.parentFile, "bot-v2-$variant-$label.txt").writeText(
            "fontScale=$scale namePx=${page.nameView.textSize} hostPx=${page.hostView.textSize} " +
                "characterPx=${page.characterSize} nameTop=${page.nameView.top} " +
                "characterBottom=${page.avatar.view.bottom} warning=${page.header.warning.visibility}\n",
        )
    }

    private fun botsAround(host: HostSnapshot, target: BotSummary) = listOf(
        SpotFixtures.bot(
            host.host,
            "design-before",
            "前一個",
            position = 0,
        ).copy(status = target.status, dot = target.dot),
        target.copy(pinned = false, position = 1),
        SpotFixtures.bot(
            host.host,
            "design-after",
            "後一個",
            position = 2,
        ).copy(status = target.status, dot = target.dot),
    )

    private fun screenBounds(view: View): Rect {
        var x = 0f
        var y = 0f
        var node: View? = view
        while (node != null) {
            x += node.left + node.translationX
            y += node.top + node.translationY
            node = node.parent as? View
            x -= node?.scrollX ?: 0
            y -= node?.scrollY ?: 0
        }
        return Rect(x.toInt(), y.toInt(), x.toInt() + view.width, y.toInt() + view.height)
    }
}

private class DesignBotPage(override val view: BotPageView) : ShellBotPage {
    override fun bind(bot: BotSummary, host: HostSnapshot) = view.bind(bot, host)
    override fun setActive(active: Boolean) = view.setActive(active)
    override fun setRoundViewport(
        circleCenterXInPagePx: Float,
        circleCenterYInPagePx: Float,
        radiusPx: Float,
        contentBottomInPagePx: Float,
    ) = view.setRoundViewport(circleCenterXInPagePx, circleCenterYInPagePx, radiusPx, contentBottomInPagePx)
}
