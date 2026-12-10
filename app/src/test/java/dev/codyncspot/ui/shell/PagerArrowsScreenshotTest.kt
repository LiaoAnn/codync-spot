package dev.codyncspot.ui.shell

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.Rect
import android.view.View
import dev.codyncspot.R
import dev.codyncspot.RoundShot
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.OverviewPage
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.avatar.AvatarComponents
import dev.codyncspot.ui.avatar.BotAvatarView
import dev.codyncspot.ui.avatar.MemberResolver
import dev.codyncspot.ui.bot.BotPageView
import dev.codyncspot.ui.common.BotAvatarFactory
import dev.codyncspot.ui.overview.OverviewPageView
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
import java.io.File

/** Real content through the shell seam, without changing #18 or either page's source. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PagerArrowsScreenshotTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val clock = Clock { SpotFixtures.NOW }
    private val state = SpotFixtures.twoHosts.copy(
        hosts = SpotFixtures.twoHosts.hosts.map { host ->
            if (host.host.id == SpotFixtures.mine.id) {
                host.copy(
                    bots = host.bots + (1..2).map {
                        SpotFixtures.bot(host.host, "arrow-extra-" + it, "Extra " + it, position = 20 + it)
                    },
                )
            } else {
                host
            }
        },
    )
    private val single = SpotState(
        listOf(SpotFixtures.host(SpotFixtures.mine, listOf(SpotFixtures.mineBots.first()))),
        PairingState.Idle,
    )

    @After fun restoreFont() = RuntimeEnvironment.setFontScale(1f)

    private fun screen(state: SpotState = this.state): SpotScreenView {
        val all = state.botsInOrder()
        val components = AvatarComponents(clock, MemberResolver { key -> all.firstOrNull { it.key == key } })
        val avatars = BotAvatarFactory { ctx ->
            (components.avatars.create(ctx) as BotAvatarView).apply { snapshotMillis = 400 }
        }
        return SpotScreenView(
            context,
            { ctx ->
                ArrowOverview(OverviewPageView(ctx, avatars, components.dots, components.statusLabels, clock))
            },
            { ctx -> ArrowBot(BotPageView(ctx, avatars, components.dots, components.statusLabels, clock)) },
            clock,
            FakeScheduler(),
        ).apply {
            bind(state)
            applyBurnIn(0, 0)
        }
    }

    private fun shoot(view: SpotScreenView, name: String): Bitmap =
        BitmapFactory.decodeFile(RoundShot.capture(view, "arrows-$name").path)

    private fun bot(view: SpotScreenView, index: Int, state: SpotState = this.state) {
        view.openBot(dev.codyncspot.ui.selection.projectOverview(state).bots[index].key)
    }

    @Test fun overviewFirst() {
        shoot(screen(), "overview-first")
    }

    @Test fun overviewMiddle() {
        shoot(screen().apply { showOverviewPage(1) }, "overview-middle")
    }

    @Test fun overviewLast() {
        shoot(
            screen().apply { showOverviewPage(dev.codyncspot.ui.selection.projectOverview(state).pages.lastIndex) },
            "overview-last",
        )
    }

    @Test fun overviewSingle() {
        shoot(screen(single), "overview-single")
    }

    @Test fun botFirst() {
        val view = screen()
        bot(view, 0)
        shoot(view, "bot-first")
    }

    @Test fun botMiddle() {
        val view = screen()
        bot(view, 2)
        shoot(view, "bot-middle")
    }

    @Test fun botLast() {
        val view = screen()
        bot(view, state.botsInOrder().lastIndex)
        shoot(view, "bot-last")
    }

    @Test fun botSingle() {
        val view = screen(single)
        bot(view, 0, single)
        shoot(view, "bot-single")
    }

    @Test fun halfSwipe() {
        val view = screen()
        shoot(view, "overview-before-swipe")
        Touch(view).swipe(420f, 240f, 180f, 240f, durationMs = 600, release = false)
        shoot(view, "overview-half-swipe")
    }

    @Test fun longNamesLargeFontAndBurnInCorners() {
        RuntimeEnvironment.setFontScale(1.3f)
        val long = state.copy(
            hosts = state.hosts.map { host ->
                host.copy(bots = host.bots.map { it.copy(name = "名字非常非常長的機器人助理與研究夥伴") })
            },
        )
        for ((dx, dy) in listOf(-4 to -4, -4 to 4, 4 to -4, 4 to 4)) {
            val view = screen(long)
            view.showOverviewPage(1)
            view.applyBurnIn(dx, dy)
            shoot(view, "overview-font-1.3-offset-$dx-$dy")
            bot(view, 2, long)
            shoot(view, "bot-font-1.3-offset-$dx-$dy")
            assertBotDoesNotOverlapArrows(view)
        }
    }

    private fun assertBotDoesNotOverlapArrows(view: SpotScreenView) {
        val page = (view.botPager.pageAt(view.botPager.currentIndex) as ArrowBot).view
        val arrowBoxes = listOf(Rect(12, 219, 30, 261), Rect(450, 219, 468, 261))
        assertTrue(page.childCount > 0)
        for (i in 0 until page.childCount) {
            val child = page.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            val box = Rect(child.left, child.top, child.right, child.bottom)
            for (arrow in arrowBoxes) assertFalse("arrow overlaps bot content $box", Rect.intersects(box, arrow))
        }
    }

    @Test fun arrowsActuallyMoveWithShellAndStayInsideCircle() {
        val view = screen()
        view.showOverviewPage(1)
        val baseline = shoot(view, "overview-burn-in-baseline")
        val background = context.getColor(R.color.spot_background)
        val points = (12..29).flatMap { x -> (219..260).map { y -> x to y } } +
            (450..467).flatMap { x -> (219..260).map { y -> x to y } }
        val ink = points.filter { (x, y) -> baseline.getPixel(x, y) != background }
        assertTrue("left arrow pixels", ink.count { it.first < 32 } > 20)
        assertTrue("right arrow pixels", ink.count { it.first > 448 } > 20)
        for ((dx, dy) in listOf(-4 to -4, -4 to 4, 4 to -4, 4 to 4)) {
            view.applyBurnIn(dx, dy)
            val moved = shoot(view, "overview-burn-in-$dx-$dy")
            for ((x, y) in ink) {
                assertEquals("arrow moves by ($dx,$dy)", baseline.getPixel(x, y), moved.getPixel(x + dx, y + dy))
                assertTrue(RoundShot.visible(x + dx, y + dy))
            }
        }
    }

    @Test fun enlargedInspection() {
        val view = screen()
        bot(view, 2)
        val original = RoundShot.capture(view, "arrows-bot-size-reference")
        // A second render at 2x, not a new layout. A 60mm diameter makes the 18x42px hint about 2.25x5.25mm.
        val bitmap = Bitmap.createBitmap(960, 960, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val circle = Path().apply { addCircle(480f, 480f, 480f, Path.Direction.CW) }
        canvas.clipPath(circle)
        canvas.scale(2f, 2f)
        view.draw(canvas)
        File(original.parentFile, "arrows-bot-size-reference-2x.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}

private class ArrowOverview(override val view: OverviewPageView) : ShellOverviewPage {
    override fun bind(page: OverviewPage) = view.bind(page)

    override fun bind(page: dev.codyncspot.model.OverviewGridPage, health: dev.codyncspot.model.HostHealthSummary) =
        view.bind(page, health)

    override var onHostSelectorRequested: (HostId?) -> Unit
        get() = view.onHostSelectorRequested
        set(value) { view.onHostSelectorRequested = value }

    override val fixedChrome: View get() = view.fixedChrome

    override var onBotTapped: (BotKey) -> Unit
        get() = view.onBotTapped
        set(value) { view.onBotTapped = value }

    override var onHostLongPressed: (HostId) -> Unit
        get() = view.onHostLongPressed
        set(value) { view.onHostLongPressed = value }

    override fun setActive(active: Boolean) = view.setActive(active)

    override fun setRoundViewport(
        circleCenterXInPagePx: Float,
        circleCenterYInPagePx: Float,
        radiusPx: Float,
        contentBottomInPagePx: Float,
    ) = view.setRoundViewport(circleCenterXInPagePx, circleCenterYInPagePx, radiusPx, contentBottomInPagePx)

    override fun setHostAccessibilityAction(label: CharSequence, action: (() -> Unit)?) =
        view.setHostAccessibilityAction(label, action)
}

private class ArrowBot(override val view: BotPageView) : ShellBotPage {
    override val fixedChrome: View get() = view.fixedChrome
    override fun bind(bot: BotSummary, host: HostSnapshot) = view.bind(bot, host)

    override fun setActive(active: Boolean) = view.setActive(active)

    override fun setRoundViewport(
        circleCenterXInPagePx: Float,
        circleCenterYInPagePx: Float,
        radiusPx: Float,
        contentBottomInPagePx: Float,
    ) = view.setRoundViewport(circleCenterXInPagePx, circleCenterYInPagePx, radiusPx, contentBottomInPagePx)
}
