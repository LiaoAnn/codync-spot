package dev.codyncspot

import android.view.View
import android.view.ViewGroup
import dev.codyncspot.fake.FakeSpotRepository
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.shell.ShellRoute
import dev.codyncspot.ui.shell.ShellScreen
import dev.codyncspot.ui.shell.SpotScreenView
import dev.codyncspot.ui.shell.SwipePager
import dev.codyncspot.ui.shell.idleNow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #54: the #42 pre-mask ink audit on #18's real composition. MainActivity builds the screen through
 * SpotApp.createPresentation (formal OverviewPageView / BotPageView in SpotScreenView), exactly as the app does; only
 * the repository is a fake. Every important pixel centre, before the round mask, must lie within R240 around the
 * fixed screen centre, with no inset, at font scale 1 and 1.3 and at all nine burn-in offsets in {-4, 0, 4}²: the
 * shell re-lays pages and full screens out for each moved circle (wrapping, rounding), so an edge midpoint is checked
 * as well as the corners rather than assumed to be bounded by them.
 *
 * Deliberately not audited: neighbouring pages a SwipePager keeps beside the settled one (they are outside the
 * viewport except during a swipe, a transition the user drives), and the pages and indicator an opaque full screen
 * covers. Characters are audited in the pose of the fixed test clock (still screens; their motion is a ±1 px bob).
 * Includes #51 mixed All/Single scopes and the open selector in the same production composition.
 * A production defect found here is not fixed in this test: file an issue and list the exact failure line below
 * with its link, so new, changed and resolved failures all fail the test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = IntegrationTestApp::class, qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompositeCircleBoundsTest {
    private val app = RuntimeEnvironment.getApplication() as IntegrationTestApp
    private val failures = mutableListOf<String>()
    private val audited = mutableSetOf<String>()

    @After fun restoreFont() = RuntimeEnvironment.setFontScale(1f)

    @Test fun composedPagesAndShellChromeAtEveryFontAndOffset() {
        forEachScale { scale ->
            for ((name, state) in pagedStates()) {
                composed(scale, state) { screen ->
                    for (index in screen.selection.projection.pages.indices) {
                        screen.showOverviewPage(index)
                        assertEquals("$name overview $index shown", index, settledIndex(screen, botMode = false))
                        offsets("overview/$name/$index/$scale", screen)
                    }
                    for (bot in state.botsInOrder()) {
                        screen.openBot(bot.key)
                        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                            .idleFor(java.time.Duration.ofMillis(ROUTE_TRANSITION_SETTLE_MS))
                        assertEquals("$name ${bot.key.botId} shown", ShellRoute.Bot(bot.key), screen.route)
                        assertEquals(
                            screen.selection.bots.indexOfFirst { it.key == bot.key },
                            settledIndex(screen, botMode = true),
                        )
                        offsets("bot/$name/${bot.key.botId}/$scale", screen)
                    }
                    assertTrue(screen.handleBack() || state.botsInOrder().isEmpty())
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                        .idleFor(java.time.Duration.ofMillis(ROUTE_TRANSITION_SETTLE_MS))
                    screen.requestSelector()
                    screen.selector.onForgetRequested(state.hosts.first().host.id)
                    assertTrue("$name forget confirmation shown", screen.overlay.screen is ShellScreen.Forget)
                    offsets("forget/$name/$scale", screen)
                }
            }
        }
        assertKinds("overview", "bot", "forget")
        finish()
    }

    @Test fun composedFullScreensAtEveryFontAndOffset() {
        forEachScale { scale ->
            for ((name, state) in fullScreens()) {
                composed(scale, state) { screen ->
                    assertTrue("$name full screen shown", screen.overlay.screen != null)
                    offsets("fullscreen/$name/$scale", screen)
                }
            }
        }
        assertKinds("fullscreen")
        finish()
    }

    /** The production composition, as MainActivity mounts it, showing [state]. */
    private fun composed(scale: Float, state: SpotState, block: (SpotScreenView) -> Unit) {
        app.providedRepository = FakeSpotRepository(state)
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            idleNow()
            val screen = activity.get().screen
            val location = IntArray(2).also { screen.getLocationInWindow(it) }
            assertEquals("composed screen fills the window from its origin", listOf(0, 0), location.toList())
            assertEquals("composed screen is the 480 px frame", 480 to 480, screen.width to screen.height)
            assertEquals("font scale reaches the activity", scale, screen.resources.configuration.fontScale)
            if (screen.overlay.screen == null) selectScope(screen, dev.codyncspot.model.HostFilter.All)
            block(screen)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    private fun selectScope(screen: SpotScreenView, filter: dev.codyncspot.model.HostFilter) {
        screen.requestSelector()
        assertTrue(screen.selectorOpen)
        screen.selector.onSelected(filter)
        idleNow()
    }

    @Test fun mixedAllSingleAndOpenSelectorFitTheActualComposition() {
        forEachScale { scale ->
            val extra = (1..2).map { index ->
                SpotFixtures.host(
                    SpotFixtures.mine.copy(
                        id = dev.codyncspot.model.HostId("selector-extra-" + index),
                        name = "更多測試電腦 " + index,
                    ),
                    emptyList(),
                )
            }
            val state = SpotFixtures.twoHosts.copy(hosts = SpotFixtures.twoHosts.hosts + extra)
            composed(scale, state) { screen ->
                offsets("all/$scale", screen)
                for (host in state.hosts) {
                    selectScope(screen, dev.codyncspot.model.HostFilter.Single(host.host.id))
                    offsets("single/" + host.host.id.computerId + "/" + scale, screen)
                }
                selectScope(screen, dev.codyncspot.model.HostFilter.All)
                screen.requestSelector()
                idleNow()
                offsets("selector/top/" + scale, screen)
                repeat(state.hosts.size) {
                    screen.selector.view.performAccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,
                        null,
                    )
                    idleNow()
                }
                val menu = screen.selector.view as dev.codyncspot.ui.hostselector.HostSelectorView
                assertEquals("last host visible at the bottom", View.VISIBLE, menu.rows.last().visibility)
                offsets("selector/bottom/" + scale, screen)
            }
        }
        assertKinds("all", "single", "selector")
        finish()
    }

    private fun settledIndex(screen: SpotScreenView, botMode: Boolean): Int? {
        val shown = if (botMode) screen.botPager else screen.overviewPager
        val gone = if (botMode) screen.overviewPager else screen.botPager
        return shown.currentIndex.takeIf { shown.visibility == View.VISIBLE && gone.visibility == View.GONE }
    }

    private fun offsets(name: String, screen: SpotScreenView) {
        for ((dx, dy) in OFFSETS) audit("$name/$dx/$dy", screen, dx, dy)
    }

    private fun audit(name: String, screen: SpotScreenView, dx: Int, dy: Int) {
        screen.applyBurnIn(dx, dy)
        idleNow()
        // Commit the staged offset in one explicit pass (as RoundShot does) rather than relying on a posted traversal.
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        screen.measure(spec, spec)
        screen.layout(0, 0, 480, 480)
        assertEquals("$name burn-in committed", dx to dy, screen.committedOffset)
        val covered = screen.overlay.screen != null || screen.selectorOpen
        val ink = CircleContentCheck.inspect(
            screen,
            skip = { view ->
                // A swipe transition's neighbours sit outside the viewport once the pager has settled.
                val pager = view.parent as? SwipePager
                val currentPage = pager?.pageAt(pager.currentIndex)
                val adjacent = pager != null && view !== currentPage?.view && view !== currentPage?.fixedChrome
                // An opaque full screen deliberately hides the pages and the indicator beneath it.
                val hidden = covered &&
                    (view === screen.overviewPager || view === screen.botPager || view === screen.indicator)
                adjacent || hidden
            },
            groupInk = { group ->
                // SwipePager paints its arrows itself; the real parent drawing is audited below.
                if (group is SwipePager) { _ -> Unit } else dev.codyncspot.ui.hostselector.selectorGroupInk(group)
            },
        )
        assertTrue("$name inspected no important content", ink.isNotEmpty())
        if (screen.selectorOpen) assertTrue(ink.any { "HostSelectorView" in it.label })
        if (!covered) {
            // The indicator alone must not satisfy the audit: the settled page's own content has to be inspected.
            val pager = if (screen.botPager.visibility == View.VISIBLE) screen.botPager else screen.overviewPager
            val page = pager.pageAt(pager.currentIndex)!!.view
            val path = "${(pager.parent as ViewGroup).indexOfChild(pager)}:SwipePager/${pager.indexOfChild(page)}:"
            assertTrue("$name inspected the settled page", ink.any { path in it.label })
        }
        audited += name.substringBefore('/')
        if (!covered) auditActualArrows(name, screen)
        val outside = ink.filter { it.outside > 0 }
        if (outside.isNotEmpty()) failures += "$name: ${outside.joinToString()}"
    }

    /** Arrows through the real shell.draw (scroll compensation included), with all other ink hidden. */
    private fun auditActualArrows(name: String, screen: SpotScreenView) {
        val pager = if (screen.botPager.visibility == View.VISIBLE) screen.botPager else screen.overviewPager
        val count = pager.adapter?.count ?: 0
        val hidden = (0 until pager.childCount).map { pager.getChildAt(it) } + screen.indicator
        val visibilities = hidden.map { it.visibility }
        val groups = groupsIn(screen)
        val backgrounds = groups.map { it.background }
        try {
            hidden.forEach { it.visibility = View.INVISIBLE }
            groups.forEach { it.background = null }
            CircleContentCheck.drawing(screen, "$name/actual-arrows") { screen.draw(it) }
                .filter { it.outside > 0 }
                .forEach { failures += "$name: $it" }
            for ((side, expected) in listOf(
                "left" to (count > 1 && pager.currentIndex > 0),
                "right" to (count > 1 && pager.currentIndex < count - 1),
            )) {
                val arrows = CircleContentCheck.drawing(screen, "$name/actual-$side-arrow") { canvas ->
                    if (side == "left") canvas.clipRect(-32, -32, 48, 512) else canvas.clipRect(432, -32, 512, 512)
                    screen.draw(canvas)
                }
                assertEquals("$name/$side arrow presence", expected, arrows.isNotEmpty())
            }
        } finally {
            hidden.zip(visibilities).forEach { (view, visibility) -> view.visibility = visibility }
            groups.zip(backgrounds).forEach { (view, background) -> view.background = background }
        }
    }

    private fun groupsIn(root: View): List<ViewGroup> {
        val result = mutableListOf<ViewGroup>()
        fun collect(view: View) {
            if (view is ViewGroup) {
                result += view
                for (i in 0 until view.childCount) collect(view.getChildAt(i))
            }
        }
        collect(root)
        return result
    }

    private fun forEachScale(block: (Float) -> Unit) {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            block(scale)
        }
    }

    private fun assertKinds(vararg kinds: String) = assertEquals(kinds.toSet(), audited)

    private fun finish() = assertEquals("Composed screens outside R240", KNOWN_FAILURES, failures.toSet())

    private fun pagedStates() = listOf(
        "many" to SpotFixtures.twoHosts,
        "single" to SpotFixtures.oneBot,
        "numeric" to SpotState(
            listOf(
                SpotFixtures.host(
                    SpotFixtures.mine,
                    (1..40).map { SpotFixtures.bot(SpotFixtures.mine, "b$it", "Bot $it", position = it) },
                ),
            ),
            PairingState.Idle,
        ),
        "empty" to SpotFixtures.noBots,
        "offline" to SpotFixtures.oneHostOffline,
        "connecting" to SpotFixtures.connecting,
        "pairing-needed" to SpotFixtures.needsPairingAndUpdate,
        "long" to SpotFixtures.oddities,
    )

    private fun fullScreens(): List<Pair<String, SpotState>> {
        fun pairing(state: PairingState) = SpotState(emptyList(), state)
        return listOf(
            "unpaired" to SpotFixtures.unpaired,
            "waiting" to pairing(PairingState.WaitingForLink),
            "contacting" to pairing(PairingState.Contacting("我的電腦")),
            "contacting-long" to pairing(PairingState.Contacting(LONG_HOST)),
            "approve" to pairing(PairingState.AwaitingApproval("我的電腦", "482913")),
            "approve-long" to pairing(PairingState.AwaitingApproval(LONG_HOST, "482913")),
            "paired" to pairing(PairingState.Paired("我的電腦")),
            "paired-long" to pairing(PairingState.Paired(LONG_HOST)),
            "over-hosts" to SpotFixtures.twoHosts.copy(pairing = PairingState.AwaitingApproval("我的電腦", "482913")),
        ) + PairFailure.entries.map { "failure-$it" to pairing(PairingState.Failed(it)) }
    }

    private companion object {
        /** Exact known production failures, each with its issue link. None today. */
        val KNOWN_FAILURES = emptySet<String>()
        const val LONG_HOST = "一台名字非常非常非常長的工作用電腦WWWWWWWWWW"
        val OFFSETS = listOf(-4, 0, 4).flatMap { x -> listOf(-4, 0, 4).map { y -> x to y } }
    }
}
