package dev.codyncspot.ui.overview

import android.widget.FrameLayout
import android.widget.TextView
import dev.codyncspot.CircleContentCheck
import dev.codyncspot.R
import dev.codyncspot.RoundShot
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.OverviewPage
import dev.codyncspot.model.OverviewProjection
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.avatar.AvatarComponents
import dev.codyncspot.ui.avatar.BotAvatarView
import dev.codyncspot.ui.avatar.MemberResolver
import dev.codyncspot.ui.common.BotAvatarFactory
import dev.codyncspot.ui.selection.projectOverview
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

/**
 * Round screenshots of the overview page with #16's real characters and dots (not placeholders), frozen at 0.4 s.
 * screenshots/round/overview-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OverviewScreenshotTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val originalZone = TimeZone.getDefault()

    @Before fun zone() = TimeZone.setDefault(TimeZone.getTimeZone("Asia/Taipei"))

    @After fun restore() {
        RuntimeEnvironment.setFontScale(1f)
        TimeZone.setDefault(originalZone)
    }

    private fun view(state: SpotState): OverviewPageView {
        val bots = state.hosts.flatMap { it.bots }
        val components = AvatarComponents(
            Clock { SpotFixtures.NOW },
            MemberResolver { key -> bots.find { it.key == key } },
        )
        val avatars =
            BotAvatarFactory { ctx ->
                val avatar = components.avatars.create(ctx) as BotAvatarView
                avatar.snapshotMillis = FRAME_MILLIS
                avatar
            }
        return OverviewPageView(context, avatars, components.dots, components.statusLabels, Clock { SpotFixtures.NOW })
    }

    private fun shot(
        name: String,
        state: SpotState,
        page: OverviewPage,
    ) {
        val projection = projectionForCase(state, page)
        for ((index, grid) in projection.pages.withIndex()) {
            val rendered = view(state).apply { bind(grid, projection.health) }
            val fileName = if (index == page.pageInHost) name else "$name-extra-page-${index + 1}"
            assertTrue(RoundShot.capture(rendered, fileName).length() > 0)
            assertReadable(rendered)
            CircleContentCheck.assertInside(rendered)
        }
    }

    private fun shot(
        name: String,
        state: SpotState,
        index: Int = 0,
    ) = shot(name, state, state.overviewPages()[index])

    /** Keep all original samples: production priority can move one to a companion page, never drop it. */
    private fun projectionForCase(state: SpotState, legacyCase: OverviewPage): OverviewProjection {
        val projection = projectOverview(state, HostFilter.Single(legacyCase.host.host.id))
        assertEquals("same host bot count", legacyCase.host.bots.size, projection.bots.size)
        assertEquals(
            "same keys and full strings across every production page",
            legacyCase.host.bots.associate { it.key to it.name },
            projection.bots.associate { it.key to it.bot.name },
        )
        assertEquals("same page count", legacyCase.pagesInHost, projection.pages.size)
        assertTrue(legacyCase.pageInHost in projection.pages.indices)
        return projection
    }

    private fun assertReadable(page: OverviewPageView) {
        for (cell in page.cells) assertReadable(cell.name)
    }

    private fun assertReadable(name: TextView) {
        assertEquals(23f * context.resources.configuration.fontScale, name.textSize, 0.01f)
        val original = name.text.toString()
        val layout = name.layout
        val end = if (layout.getEllipsisCount(0) > 0) layout.getEllipsisStart(0) else original.length
        val shown = original.substring(0, end).filterNot { it.isWhitespace() }
        val full = original.filterNot { it.isWhitespace() }
        val minimum = minOf(2, full.codePointCount(0, full.length))
        assertTrue(
            "recognizable name '$original' shows '$shown' before ellipsis",
            shown.codePointCount(0, shown.length) >= minimum,
        )
    }

    @Test fun myComputerPageOne() = shot("overview-p1", SpotFixtures.twoHosts, 0)

    @Test fun myComputerPageTwo() = shot("overview-p2", SpotFixtures.twoHosts, 1)

    @Test fun workComputer() = shot("overview-host2", SpotFixtures.twoHosts, 2)

    @Test fun threeBots() {
        val bots = SpotFixtures.mineBots.take(3)
        val state = SpotState(listOf(SpotFixtures.host(SpotFixtures.mine, bots)), SpotFixtures.twoHosts.pairing)
        shot("overview-3-bots", state)
    }

    @Test fun twoBots() = countShot("overview-2-bots", 2)

    @Test fun fewerBotsLargeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        for (count in 1..3) countShot("overview-$count-bots-font-1.3", count)
    }

    private fun countShot(
        name: String,
        count: Int,
    ) {
        val bots = SpotFixtures.mineBots.take(count)
        val state = SpotState(listOf(SpotFixtures.host(SpotFixtures.mine, bots)), SpotFixtures.twoHosts.pairing)
        shot(name, state)
    }

    @Test fun noBots() = shot("overview-0-bots", SpotFixtures.noBots)

    @Test fun connecting() = shot("overview-connecting", SpotFixtures.connecting)

    @Test fun offline() = shot("overview-offline", SpotFixtures.oneHostOffline, 2)

    @Test fun needsPairing() = shot("overview-needs-pairing", SpotFixtures.needsPairingAndUpdate, 0)

    @Test fun updateNeeded() = shot("overview-update-needed", SpotFixtures.needsPairingAndUpdate, 2)

    @Test fun longNames() = shot("overview-long-names", SpotFixtures.oddities, 0)

    @Test fun longNamesLargeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        shot("overview-long-names-font-1.3", SpotFixtures.oddities)
    }

    @Test fun longNamesBurnInLargeFont() {
        shifted("overview-long-names-shift-up-left-font-1.3", -4, -4, source = SpotFixtures.oddities)
        shifted("overview-long-names-shift-down-right-font-1.3", 4, 4, source = SpotFixtures.oddities)
    }

    @Test fun largeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        shot("overview-font-1.3", SpotFixtures.twoHosts, 0)
    }

    @Test fun offlineLargeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        shot("overview-offline-font-1.3", SpotFixtures.oneHostOffline, 2)
    }

    /** The pager's burn-in shift (#22): the container moves by (dx, dy), the page gets the circle where it lands. */
    private fun shifted(
        name: String,
        dx: Int,
        dy: Int,
        count: Int = 4,
        source: SpotState? = null,
    ) {
        RuntimeEnvironment.setFontScale(1.3f)
        val bots = SpotFixtures.mineBots.take(count)
        val state =
            source ?: SpotState(listOf(SpotFixtures.host(SpotFixtures.mine, bots)), SpotFixtures.twoHosts.pairing)
        val projection = projectionForCase(state, state.overviewPages()[0])
        for ((index, grid) in projection.pages.withIndex()) {
            val page =
                view(state).apply {
                    bind(grid, projection.health)
                    setRoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
                    translationX = dx.toFloat()
                    translationY = dy.toFloat()
                }
            val shell =
                FrameLayout(context).apply {
                    setBackgroundColor(context.getColor(R.color.spot_background))
                    addView(page, FrameLayout.LayoutParams(RoundShot.SIZE, RoundShot.SIZE))
                }
            val fileName = if (index == 0) name else "$name-extra-page-${index + 1}"
            assertTrue(RoundShot.capture(shell, fileName).length() > 0)
            assertReadable(page)
            CircleContentCheck.assertInside(shell)
        }
    }

    @Test fun burnInShiftUpLeftLargeFont() = shifted("overview-shift-up-left-font-1.3", -4, -4)

    @Test fun burnInShiftDownRightLargeFont() = shifted("overview-shift-down-right-font-1.3", 4, 4)

    @Test fun fewerBotsBurnInShiftsLargeFont() {
        for (count in 1..3) {
            shifted("overview-$count-bots-shift-up-left-font-1.3", -4, -4, count)
            shifted("overview-$count-bots-shift-down-right-font-1.3", 4, 4, count)
        }
    }

    private companion object {
        const val FRAME_MILLIS = 400L
    }
}
