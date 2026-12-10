package dev.codyncspot.ui.overview

import android.graphics.BitmapFactory
import android.graphics.RectF
import android.view.View
import dev.codyncspot.R
import dev.codyncspot.RoundShot
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.HostId
import dev.codyncspot.model.OverviewPage
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.avatar.AvatarComponents
import dev.codyncspot.ui.avatar.BotAvatarView
import dev.codyncspot.ui.avatar.MemberResolver
import dev.codyncspot.ui.common.BotAvatarFactory
import dev.codyncspot.ui.shell.FakeBotPage
import dev.codyncspot.ui.shell.FakeScheduler
import dev.codyncspot.ui.shell.ShellOverviewPage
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
import kotlin.math.hypot

/** Real overview content and the production shell's arrows/indicator after merging #46; no shell edits. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OverviewShellScreenshotTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val clock = Clock { SpotFixtures.NOW }
    private val state = SpotFixtures.twoHosts

    @After fun restoreFont() = RuntimeEnvironment.setFontScale(1f)

    private fun screen(source: SpotState): SpotScreenView {
        val components = AvatarComponents(clock, MemberResolver { key -> source.botsInOrder().find { it.key == key } })
        val avatars = BotAvatarFactory { ctx ->
            (components.avatars.create(ctx) as BotAvatarView).apply { snapshotMillis = 400L }
        }
        return SpotScreenView(
            context,
            { ctx ->
                ScreenshotOverview(OverviewPageView(ctx, avatars, components.dots, components.statusLabels, clock))
            },
            { FakeBotPage(it) }, // Never shown: these cases stay in the overview route.
            clock,
            FakeScheduler(),
        ).apply { bind(source) }
    }

    private fun shot(
        name: String,
        index: Int = 0,
        dx: Int = 0,
        dy: Int = 0,
        source: SpotState = state,
    ) {
        val screen = screen(source).apply {
            showOverviewPage(index)
            applyBurnIn(dx, dy)
        }
        val bitmap = BitmapFactory.decodeFile(RoundShot.capture(screen, name).path)
        val page = (screen.overviewPager.pageAt(index) as ScreenshotOverview).view
        assertEquals(
            dev.codyncspot.ui.selection.projectOverview(source).pages[index].slots.filterNotNull().size,
            page.cells.size,
        )
        val reserved = listOf(RectF(6f, 213f, 36f, 267f), RectF(444f, 213f, 474f, 267f))
        page.cells.forEach { cell ->
            val contents = listOf(cell.avatarView, cell.name) +
                if (cell.dotView.visibility == View.VISIBLE) listOf(cell.dotView) else emptyList()
            contents.forEach { child ->
                val box = child.screenRect(screen)
                reserved.forEach { assertFalse("$name content $box", RectF.intersects(box, it)) }
                listOf(box.left to box.top, box.right to box.top, box.left to box.bottom, box.right to box.bottom)
                    .forEach { (x, y) -> assertTrue("$name circle $box", hypot(x - 240f, y - 240f) <= 240.5f) }
                assertTrue("$name indicator $box", box.bottom <= screen.indicator.screenRect(screen).top)
            }
        }
        val background = context.getColor(R.color.spot_background)
        if (index > 0) {
            val ink = (8..33).sumOf { x -> (215..264).count { y -> bitmap.getPixel(x, y) != background } }
            assertTrue("$name left arrow ink", ink > 20)
        }
        if (index < dev.codyncspot.ui.selection.projectOverview(source).pages.lastIndex) {
            val ink = (446..471).sumOf { x -> (215..264).count { y -> bitmap.getPixel(x, y) != background } }
            assertTrue("$name right arrow ink", ink > 20)
        }
    }

    private fun View.screenRect(root: View): RectF {
        var x = left + translationX
        var y = top + translationY
        var ancestor = parent
        while (ancestor !== root) {
            val view = ancestor as View
            x += view.left + view.translationX - view.scrollX
            y += view.top + view.translationY - view.scrollY
            ancestor = view.parent
        }
        return RectF(x, y, x + width, y + height)
    }

    @Test fun fourBots() = shot("overview-shell-p1")

    @Test fun bothArrows() = shot(
        "overview-shell-middle",
        index = 1,
        source = state.copy(
            hosts = state.hosts.map { host ->
                if (host.host.id == SpotFixtures.mine.id) {
                    host.copy(
                        bots = host.bots + (1..2).map {
                            SpotFixtures.bot(host.host, "extra-" + it, "Extra " + it, position = 20 + it)
                        },
                    )
                } else {
                    host
                }
            },
        ),
    )

    @Test fun leftArrow() = shot(
        "overview-shell-last",
        index = dev.codyncspot.ui.selection.projectOverview(state).pages.lastIndex,
    )

    @Test fun longHeaderAtBothFonts() {
        shot("overview-shell-long-names", source = SpotFixtures.oddities)
        RuntimeEnvironment.setFontScale(1.3f)
        shot("overview-shell-long-names-font-1.3", source = SpotFixtures.oddities)
    }

    @Test fun largeFontAndBurnInCorners() {
        RuntimeEnvironment.setFontScale(1.3f)
        shot("overview-shell-font-1.3")
        shot("overview-shell-shift-up-left-font-1.3", dx = -4, dy = -4)
        shot("overview-shell-shift-down-right-font-1.3", dx = 4, dy = 4)
    }
}

private class ScreenshotOverview(override val view: OverviewPageView) : ShellOverviewPage {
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
