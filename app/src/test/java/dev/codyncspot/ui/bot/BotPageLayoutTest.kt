package dev.codyncspot.ui.bot

import android.view.View
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.ui.bot.BotPageTestKit.assertFits
import dev.codyncspot.ui.bot.BotPageTestKit.bounds
import dev.codyncspot.ui.bot.BotPageTestKit.measure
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BotPageLayoutTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val mine = SpotFixtures.host(SpotFixtures.mine, SpotFixtures.mineBots)
    private val longBot = SpotFixtures.oddities.hosts.single().bots.first()
    private val longHost = SpotFixtures.oddities.hosts.single()

    @After
    fun normalFont() = RuntimeEnvironment.setFontScale(1f)

    private fun page(bot: BotSummary, host: HostSnapshot): BotPageView =
        BotPageTestKit.page(context, BotPageTestKit.official()).apply {
            bind(bot, host)
            measure(this)
        }

    @Test
    fun characterAndNameHaveBalancedSizeAndSpacing() {
        val page = page(SpotFixtures.mineBots[2], mine)
        assertFits(page, "normal")
        val character = bounds(page.avatar.view)
        assertEquals("requested 1.2x of the former 200px cap", 240, character.width())
        assertEquals(character.width(), character.height())
        // The text ends right at the indicator's line, and starts right below the character.
        val lowest = BotPageTestKit.shown(page).maxOf { it.bottom }
        assertTrue("text ends at $lowest", lowest in 360..450)
        assertTrue("gap ${page.nameView.top - character.bottom}", page.nameView.top - character.bottom in 10..16)
    }

    @Test
    fun connectionNoticesDoNotMoveOrResizeTheCachedCharacterAtEitherFont() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            val bot = SpotFixtures.workBots.first()
            val ready = SpotFixtures.host(SpotFixtures.work, SpotFixtures.workBots)
            val page = page(bot, ready)
            val original = bounds(page.avatar.view)
            val name = bounds(page.nameView)
            for (link in listOf(HostLink.Offline, HostLink.Connecting, HostLink.Connected)) {
                page.bind(bot, ready.copy(link = link))
                measure(page)
                assertEquals("font $scale $link character", original, bounds(page.avatar.view))
                assertEquals("font $scale $link name", name, bounds(page.nameView))
                assertFits(page, "font $scale $link")
            }
        }
    }

    @Test
    fun hostIsShownAboveTheCharacter() {
        val page = page(SpotFixtures.workBots[0], SpotFixtures.host(SpotFixtures.work, SpotFixtures.workBots))
        assertEquals("公司電腦", page.hostView.text.toString())
        assertTrue(page.header.bottom < page.avatar.view.top)
        assertEquals(View.VISIBLE, page.hostView.visibility)
    }

    @Test
    fun longNamesWrapToTwoLinesAndEndInAnEllipsis() {
        val page = page(longBot, longHost)
        assertFits(page, "long")
        val name = page.nameView.layout
        assertEquals(2, name.lineCount)
        assertTrue("name ellipsized", name.getEllipsisCount(1) > 0)
        assertEquals(1, page.hostView.layout.lineCount)
        assertTrue("host ellipsized", page.hostView.layout.getEllipsisCount(0) > 0)
        assertTrue("character ${page.characterSize}", page.characterSize in 180..240)
    }

    @Test
    fun largeFontShrinksTheCharacterNotTheText() {
        val normal = page(longBot, longHost).characterSize
        RuntimeEnvironment.setFontScale(1.3f)
        for ((label, bot, host) in listOf(
            Triple("short", SpotFixtures.mineBots[2], mine),
            Triple("long", longBot, longHost),
            Triple("offline", SpotFixtures.mineBots[3], mine.copy(link = HostLink.Offline)),
            Triple("pairing", longBot, longHost.copy(link = HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED))),
        )) {
            val page = page(bot, host)
            assertFits(page, "1.3 $label")
            assertTrue(
                "1.3 $label name is ${page.nameView.textSize} px",
                kotlin.math.abs(page.nameView.textSize - 25 * 1.3f) < 0.5f, // Design 2c (#68).
            )
            assertTrue("1.3 $label host is ${page.hostView.textSize} px", page.hostView.textSize >= 18 * 1.3f - 0.5f)
            if (label == "long") assertTrue("1.3 shrinks the character", page.characterSize <= normal)
        }
    }

    @Test
    fun everyHostProblemFitsTheCircle() {
        for (link in listOf(
            HostLink.Connecting,
            HostLink.Offline,
            HostLink.NeedsPairing(PairingLoss.REVOKED),
            HostLink.UpdateNeeded(dev.codyncspot.model.UpdateSide.APP),
        )) {
            val page = page(longBot, longHost.copy(link = link, lastSeenMillis = SpotFixtures.NOW - 86_400_000L))
            assertFits(page, "$link")
            assertEquals(
                if (link == HostLink.Connecting) View.INVISIBLE else View.VISIBLE,
                page.header.warning.visibility,
            )
            assertTrue(!page.connectionNote.isNullOrEmpty())
        }
    }

    @Test
    fun everyBurnInShiftKeepsEverythingInTheShiftedCircle() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            val page = page(longBot, longHost.copy(link = HostLink.Offline))
            for (dx in -4..4) {
                for (dy in -4..4) {
                    // #22 moves the page by (dx, dy); the circle and the indicator's edge move the other way in it.
                    page.setRoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
                    measure(page)
                    assertFits(page, "font $scale shift ($dx,$dy)")
                }
            }
        }
    }

    @Test
    fun shrinkingForBurnInKeepsTheNominalCharacterCentreAtBothFonts() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            val page = page(longBot, longHost.copy(link = HostLink.Offline))
            val original = bounds(page.avatar.view)
            for (dx in listOf(-4, 0, 4)) {
                for (dy in listOf(-4, 0, 4)) {
                    page.setRoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
                    measure(page)
                    val actual = bounds(page.avatar.view)
                    assertEquals("font $scale ($dx,$dy) x", original.exactCenterX(), actual.exactCenterX(), 0.01f)
                    assertEquals("font $scale ($dx,$dy) y", original.exactCenterY(), actual.exactCenterY(), 0.01f)
                    assertFits(page, "font $scale ($dx,$dy)")
                }
            }
        }
    }

    @Test
    fun aContentBottomBelowTheIndicatorLineNeverSqueezesTheLastRow() {
        for (bottom in listOf(470f, 480f, 600f)) {
            val page = page(longBot, longHost.copy(link = HostLink.Offline))
            page.setRoundViewport(240f, 240f, 240f, bottom)
            measure(page)
            assertFits(page, "bottom $bottom")
            // "最後更新 M/d HH:mm" still reads in full on one line.
            assertTrue(page.connectionNote.toString().contains("最後更新"))
            assertTrue(page.contentDescription.toString().contains("最後更新"))
            assertTrue("bottom $bottom: name stays above footer", page.nameView.bottom <= 450)
        }
    }

    @Test
    fun aPageWithoutAnExactSizeTakesTheCircle() {
        val page = page(SpotFixtures.mineBots[0], mine)
        page.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        assertEquals(480, page.measuredWidth)
        assertEquals(480, page.measuredHeight)
    }

    @Test
    fun theSameViewportAsksForNoNewLayout() {
        val page = page(SpotFixtures.mineBots[0], mine)
        page.setRoundViewport(240f, 240f, 240f, 450f)
        assertFalse("unchanged viewport", page.isLayoutRequested)
        measure(page)
        assertFalse("a settled layout asks for no other", page.isLayoutRequested)
        page.setRoundViewport(236f, 240f, 240f, 450f)
        assertTrue("a new viewport lays out again", page.isLayoutRequested)
        measure(page)
        assertEquals(240f, page.avatar.view.left + page.avatar.view.width / 2f, 1f)
        assertFalse(page.isLayoutRequested)
    }

    @Test
    fun aTallNonTextDotIsLaidOutAtItsMeasuredSize() {
        val recorders = Recorders()
        val page = BotPageTestKit.page(context, recorders.factories)
        page.bind(SpotFixtures.mineBots[2].copy(dot = BotDot.UNREAD), mine)
        measure(page)
        assertFits(page, "small dot")
        val dot = recorders.dot!!
        assertEquals(24, dot.height)
        dot.resize(30, 90)
        assertTrue("the dot's own request reaches the page", page.isLayoutRequested)
        measure(page)
        assertEquals(90, dot.height)
        assertEquals(30, dot.width)
        assertFits(page, "tall dot")
        assertTrue("the row grows for it", page.avatar.view.bottom <= dot.top)
    }

    @Test
    fun fixedDotSlotKeepsTheNameStillAndTheCombinedRowCentred() {
        val page = page(SpotFixtures.mineBots[0], mine)
        assertEquals(View.INVISIBLE, page.dot.view.visibility)
        val withDot = page(SpotFixtures.mineBots[0].copy(dot = BotDot.UNREAD), mine)
        assertEquals(page.nameView.left, withDot.nameView.left)
        assertEquals(page.nameView.right, withDot.nameView.right)
        val row = (withDot.dot.view.left + withDot.nameView.right) / 2f
        assertEquals(240f, row, 1f)
        assertTrue(withDot.dot.view.right <= withDot.nameView.left)
    }

    @Test
    fun shiftedViewportKeepsTheCharacterAtItsNominalAnchor() {
        val page = page(SpotFixtures.mineBots[4], mine)
        val before = bounds(page.avatar.view)
        val lastRow = page.nameView.bottom
        page.setRoundViewport(236f, 244f, 240f, 450f)
        measure(page)
        val after = bounds(page.avatar.view)
        // The shell contributes (+4,-4); the page must not subtract that movement again.
        assertEquals(before.exactCenterX() + 4f, after.exactCenterX() + 4f, 1f)
        assertEquals(before.exactCenterY() - 4f, after.exactCenterY() - 4f, 1f)
        assertEquals(lastRow, page.nameView.bottom)
        assertFits(page, "nominal anchor under (+4,-4)")
    }
}
