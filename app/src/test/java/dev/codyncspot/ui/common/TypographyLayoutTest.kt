package dev.codyncspot.ui.common

import android.view.View
import android.widget.TextView
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.OverviewPage
import dev.codyncspot.ui.avatar.BotDotView
import dev.codyncspot.ui.bot.BotPageTestKit
import dev.codyncspot.ui.hostselector.HostSelectorView
import dev.codyncspot.ui.overview.OverviewPageView
import dev.codyncspot.ui.shell.PageIndicatorView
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

/**
 * #68 design 2c on the pages: the one Regular face at the 2c sizes, tighter cells and a header that keeps its air.
 * Gaps are the study's CSS gaps converted to the same ink positions: Android's single-line box is the face's own
 * height (34 px at 23 sp, 37 px at 25 sp), taller than the CSS line box (28, 32), so each gap next to such a box
 * gives back half the difference.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TypographyLayoutTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @After
    fun normalFont() = RuntimeEnvironment.setFontScale(1f)

    private fun assertSpot(
        label: String,
        view: TextView,
        sp: Float,
    ) {
        assertSame("$label face", SpotType.typeface(), view.typeface)
        assertFalse("$label bold", view.paint.isFakeBoldText || view.typeface.isBold)
        assertEquals("$label size", sp, view.textSize, 0.01f)
    }

    private fun overview(): OverviewPageView {
        val bots = SpotFixtures.workBots + SpotFixtures.mineBots.take(2)
        val (avatars, _, labels) = BotPageTestKit.official()
        // The overview's own 16 px dot (SpotApp passes AvatarComponents.dots), not the bot page's large one.
        val dots = BotDotFactory { BotDotView(it) }
        return OverviewPageView(context, avatars, dots, labels, BotPageTestKit.clock).apply {
            bind(OverviewPage(SpotFixtures.host(SpotFixtures.work, bots), bots, 0, 1))
            BotPageTestKit.measure(this)
        }
    }

    @Test
    fun overviewNamesAreRegular23AndComputerHeaderIs18() {
        val page = overview()
        assertEquals(4, page.cells.size)
        page.cells.forEach { assertSpot("name ${it.name.text}", it.name, 23f) }
        assertEquals(listOf("Code Review", "CI 看門狗"), page.cells.take(2).map { it.name.text.toString() })
        assertSpot("host", page.headerName, 18f)
        assertSpot("page number", page.headerPage, 20f)
    }

    @Test
    fun codeReviewKeepsItsNameAxisAndHangingDotInsideTheFixedSlot() {
        val page = overview()
        val review = page.cells.first()
        assertEquals("Code Review", review.name.text.toString())
        assertEquals(View.VISIBLE, review.dotView.visibility)
        assertSpot("name", review.name, 23f)
        assertEquals(review.width / 2f, (review.name.left + review.name.right) / 2f, 0.5f)
        assertEquals(6, review.name.left - review.dotView.right)
        assertTrue(review.dotView.left >= review.labelLo && review.name.right <= review.labelHi)
        assertTrue("long name ellipsizes within the centred span", review.name.layout.getEllipsisCount(0) > 0)
    }

    @Test
    fun overviewCellsAreTighterButTheHeaderKeeps16px() {
        val page = overview()
        val top = page.cells.take(2)
        val bottom = page.cells.drop(2)
        top.forEach { assertEquals("character", 120, it.avatarView.width) }
        val headerBottom = maxOf(page.headerName.bottom, page.headerPage.bottom, page.headerIcon.bottom)
        val firstAvatarTop = top.minOf { it.top + it.avatarView.top }
        assertTrue("header $headerBottom→character $firstAvatarTop", firstAvatarTop - headerBottom >= 16)
        for (cell in page.cells) {
            assertEquals("${cell.name.text}: character→name", 3, cell.name.top - cell.avatarView.bottom)
        }
        val rowGap = bottom.minOf { it.top + it.avatarView.top } - top.maxOf { it.top + it.name.bottom }
        assertEquals("row gap", 21, rowGap)
    }

    @Test
    fun selectorArrowKeepsTheSystemSymbolGlyph() {
        // Noto Sans CJK's ▾ is much smaller than the system symbol font's; the arrow is a control, not text.
        val page = overview()
        assertSame(android.graphics.Typeface.DEFAULT, page.header.arrow.typeface)
    }

    @Test
    fun singleBotNameIsRegular25WithA32pxPitch() {
        val page = BotPageTestKit.page(context, BotPageTestKit.official())
        page.bind(SpotFixtures.workBots[0], SpotFixtures.host(SpotFixtures.work, SpotFixtures.workBots))
        BotPageTestKit.measure(page)
        assertSpot("bot name", page.nameView, 25f)
        assertEquals(32, page.nameView.lineHeight)
        assertSpot("host", page.hostView, 18f)
        val gap = page.nameView.top - page.avatar.view.bottom
        assertEquals("character→name", 10, gap)
    }

    @Test
    fun pageNumbersAndSelectorUseTheFace() {
        assertSame(SpotType.typeface(), PageIndicatorView(context).textPaint.typeface)
        val selector = HostSelectorView(context)
        val texts = (0 until selector.childCount).map { selector.getChildAt(it) }.filterIsInstance<TextView>()
        assertTrue(texts.isNotEmpty())
        texts.forEach { assertSame("selector ${it.text}", SpotType.typeface(), it.typeface) }
        assertEquals(View.GONE, selector.visibility)
    }
}
