package dev.codyncspot.ui.shell

import android.view.View
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import dev.codyncspot.R
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.fake.SpotFixtures.host
import dev.codyncspot.fake.SpotFixtures.mine
import dev.codyncspot.fake.SpotFixtures.mineBots
import dev.codyncspot.fake.SpotFixtures.work
import dev.codyncspot.fake.SpotFixtures.workBots
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.HostId
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpotScreenViewTest {
    private val context = RuntimeEnvironment.getApplication()
    private val scheduler = FakeScheduler()
    private var wall = SpotFixtures.NOW
    private val overviews = mutableListOf<FakeOverviewPage>()
    private val botPages = mutableListOf<FakeBotPage>()
    private val cancels = mutableListOf<Unit>()
    private val forgotten = mutableListOf<HostId>()
    private val two = SpotFixtures.twoHosts

    private fun screen(): SpotScreenView =
        SpotScreenView(
            context,
            { FakeOverviewPage(it).also { p -> overviews += p } },
            { FakeBotPage(it).also { p -> botPages += p } },
            Clock { wall },
            scheduler,
        ).apply {
            onCancelPairing = { cancels += Unit }
            onForgetHost = { forgotten += it }
        }

    private fun shown(state: SpotState = two): SpotScreenView {
        val view = screen()
        view.bind(state)
        host(view)
        return view
    }

    private fun SpotScreenView.overviewPage(index: Int) = overviewPager.pageAt(index) as FakeOverviewPage

    private fun SpotScreenView.botPage(index: Int) = botPager.pageAt(index) as FakeBotPage

    private fun key(id: String) = (mineBots + workBots).first { it.key.botId == id }.key

    private fun SpotScreenView.tapBot(
        page: Int,
        cell: Int,
    ) {
        idle(FRAME_SETTLE_MS)
        val (x, y) = overviewPage(page).cellCenter(cell)
        val t = Touch(this)
        t.down(x + committedOffset.first, y + committedOffset.second)
        t.up(x + committedOffset.first, y + committedOffset.second, 50)
    }

    private fun SpotScreenView.longPressHost(host: HostId = mine.id) {
        idle(FRAME_SETTLE_MS)
        requestSelector()
        assertTrue("selector opened", selectorOpen)
        selector.onForgetRequested(host)
        assertTrue("forget visible", overlay.screen is ShellScreen.Forget)
        idle(FRAME_SETTLE_MS)
    }

    private fun livePages(view: SpotScreenView) = view.overviewPager.livePages + view.botPager.livePages

    // Navigation

    @Test fun tappingABotOpensItsPageAndSwipingDownReturnsToItsOverviewPage() {
        val view = shown()
        view.showOverviewPage(1)
        idle(FRAME_SETTLE_MS)
        view.tapBot(page = 1, cell = 0)
        assertEquals(ShellRoute.Bot(key("m-review")), view.route)
        assertEquals(View.VISIBLE, view.botPager.visibility)
        assertEquals("5/7", view.indicator.label)
        idle(FRAME_SETTLE_MS)
        Touch(view).swipe(240f, 100f, 240f, 320f, durationMs = 200)
        assertEquals(1, (view.route as ShellRoute.Overview).pageIndex)
        assertEquals(1, view.overviewPager.currentIndex)
    }

    @Test fun botPagesRunAcrossHostsAndBackFindsTheRightHost() {
        val view = shown()
        view.tapBot(page = 0, cell = 0)
        idle(FRAME_SETTLE_MS)
        repeat(3) {
            Touch(view).swipe(400f, 240f, 100f, 240f, durationMs = 300)
            idle(300)
        }
        assertEquals(ShellRoute.Bot(key("w-review")), view.route)
        assertEquals("work bot page shows its own host", work.id, view.botPage(3).host?.host?.id)
        assertTrue(view.handleBack())
        assertEquals(0, (view.route as ShellRoute.Overview).pageIndex)
        idle(250)
        assertFalse(view.handleBack())
    }

    @Test fun listChangesKeepTheSameBotAndRemovedBotGoesToANeighbour() {
        val view = shown()
        view.openBot(key("m-review"))
        assertEquals(ShellRoute.Bot(key("m-review")), view.route)
        val pinned = SpotFixtures.bot(mine, "m-new", "新來的", pinned = true)
        view.bind(SpotState(listOf(host(mine, listOf(pinned) + mineBots), host(work, workBots)), PairingState.Idle))
        assertEquals(ShellRoute.Bot(key("m-review")), view.route)
        assertEquals(4, view.botPager.currentIndex)
        assertEquals("5/7", view.indicator.label)
        view.bind(
            SpotState(
                listOf(host(mine, mineBots.filterNot { it.key == key("m-review") }), host(work, workBots)),
                PairingState.Idle,
            ),
        )
        assertEquals(ShellRoute.Bot(key("m-notes")), view.route)
        view.bind(SpotState(listOf(host(mine, emptyList()), host(work, workBots)), PairingState.Idle))
        assertEquals(ShellRoute.Bot(key("w-ci")), view.route)
        assertEquals(View.VISIBLE, view.botPager.visibility)
    }

    @Test fun aRosterUpdateMidDragNeitherSnapsBackNorCutsTheSettle() {
        val view = shown()
        idle(FRAME_SETTLE_MS)
        val t = Touch(view)
        t.swipe(400f, 240f, 250f, 240f, durationMs = 300, release = false)
        val scroll = view.overviewPager.pageScroll
        assertTrue(scroll > 100)
        view.bind(two)
        assertEquals(scroll, view.overviewPager.pageScroll)
        t.move(200f, 240f)
        t.up(200f, 240f)
        view.bind(two)
        assertFalse("settle keeps running", view.overviewPager.isIdle)
        idle(300)
        assertEquals(1, view.overviewPager.currentIndex)
        assertEquals(1, (view.route as ShellRoute.Overview).pageIndex)
    }

    @Test fun aRosterShiftMidDragKeepsTheSameBotUnderTheFinger() {
        val view = shown()
        view.openBot(key("m-review"))
        idle(FRAME_SETTLE_MS)
        val t = Touch(view)
        t.swipe(400f, 240f, 200f, 240f, durationMs = 300, release = false)
        val pinned = SpotFixtures.bot(mine, "m-new", "新來的", pinned = true)
        view.bind(SpotState(listOf(host(mine, listOf(pinned) + mineBots), host(work, workBots)), PairingState.Idle))
        assertEquals(4 * 480 + 200, view.botPager.pageScroll)
        t.move(190f, 240f)
        t.up(190f, 240f)
        idle(300)
        assertEquals(ShellRoute.Bot(key("m-notes")), view.route)
    }

    @Test fun routeSwitchMidDragDropsTheGesture() {
        val view = shown()
        view.openBot(key("w-review"))
        idle(FRAME_SETTLE_MS)
        val t = Touch(view)
        t.swipe(400f, 240f, 300f, 240f, durationMs = 300, release = false)
        view.bind(SpotState(listOf(host(mine, mineBots), host(work, emptyList())), PairingState.Idle))
        t.move(100f, 240f)
        t.up(100f, 240f)
        idle(300)
        assertEquals(ShellRoute.Bot(key("m-review")), view.route)
        assertEquals(3, view.botPager.currentIndex)
    }

    @Test fun aFullScreenOpeningMidDragEndsTheDrag() {
        val view = shown()
        idle(FRAME_SETTLE_MS)
        val t = Touch(view)
        t.swipe(400f, 240f, 300f, 240f, durationMs = 300, release = false)
        view.bind(two.copy(pairing = PairingState.Contacting("我的電腦")))
        t.move(50f, 240f)
        t.up(50f, 240f)
        idle(300)
        assertEquals(0, view.overviewPager.currentIndex)
        assertEquals(0, (view.route as ShellRoute.Overview).pageIndex)
    }

    @Test fun aFullScreenOpeningMidSwipeDownKeepsTheBotPage() {
        val view = shown()
        view.openBot(key("m-lead"))
        idle(FRAME_SETTLE_MS)
        val t = Touch(view)
        t.swipe(240f, 100f, 240f, 160f, durationMs = 100, release = false)
        view.bind(two.copy(pairing = PairingState.Contacting("我的電腦")))
        t.move(240f, 400f)
        t.up(240f, 400f)
        assertEquals(ShellRoute.Bot(key("m-lead")), view.route)
    }

    @Test fun burnInWaitsWhileAFingerRestsOnTheScreen() {
        val view = shown()
        idle(FRAME_SETTLE_MS)
        val before = view.targetOffset
        val t = Touch(view)
        t.down(240f, 240f)
        scheduler.advance(BurnIn.PERIOD_MS)
        assertEquals(before, view.targetOffset)
        t.up(240f, 240f)
        idle(250)
        assertNotEquals(before, view.targetOffset)
    }

    @Test fun burnInReallyMovesTheFullScreenAndTheIndicatorOnScreen() {
        val unpaired = shown(SpotFixtures.unpaired)
        val title0 = unpaired.overlay.title.screenAt()
        unpaired.applyBurnIn(4, -4)
        idle(FRAME_SETTLE_MS)
        val title1 = unpaired.overlay.title.screenAt()
        assertEquals("the column keeps its own centre, so it moves with the screen", title0.first + 4, title1.first)
        assertTrue(
            "and moves up (rows may re-wrap to the moved circle): $title0 -> $title1",
            title1.second < title0.second,
        )

        val paged = shown()
        paged.applyBurnIn(0, 0)
        idle(FRAME_SETTLE_MS)
        val dots0 = paged.indicator.screenAt()
        paged.applyBurnIn(-4, 4)
        idle(FRAME_SETTLE_MS)
        assertEquals(
            "ty=${paged.getChildAt(
                0,
            ).translationY} top=${paged.indicator.top} h=${paged.height} off=${paged.committedOffset}",
            dots0.first - 4 to dots0.second + 4,
            paged.indicator.screenAt(),
        )
    }

    @Test fun theSuccessScreenEndingClearsThePairingInTheRepository() {
        shown(two.copy(pairing = PairingState.Paired("我的電腦")))
        scheduler.advance(2_000)
        assertEquals(1, cancels.size)
    }

    @Test fun backOnABotPageIsAnAccessibilityActionOfThePager() {
        val view = shown()
        view.openBot(key("m-lead"))
        idle(250)
        val info = AccessibilityNodeInfo.obtain().also { view.botPager.onInitializeAccessibilityNodeInfo(it) }
        assertTrue(info.actionList.any { it.id == R.id.shell_action_back_to_overview && it.label == "回到總覽" })
        assertTrue(view.botPager.performAccessibilityAction(R.id.shell_action_back_to_overview, null))
        assertTrue(view.route is ShellRoute.Overview)
    }

    private fun View.screenAt(): Pair<Int, Int> = IntArray(2).also { getLocationInWindow(it) }.let { it[0] to it[1] }

    @Test fun everyBindRebindsTheLivePages() {
        val view = shown()
        val first = view.overviewPage(0)
        val before = first.binds
        view.bind(two)
        assertTrue(first.binds > before)
    }

    // Forget

    @Test fun longPressOpensForgetConfirmationAndCancelChangesNothing() {
        val view = shown()
        view.showOverviewPage(1)
        idle(FRAME_SETTLE_MS)
        view.longPressHost(work.id)
        assertEquals(ShellScreen.Forget(work), view.overlay.screen)
        assertTrue(livePages(view).none { (it as RecordingPage).active })
        view.overlay.secondary.performClick()
        assertNull(view.overlay.screen)
        assertTrue(forgotten.isEmpty())
        assertEquals(1, view.overviewPager.currentIndex)
        assertTrue(view.overviewPage(1).active)
    }

    @Test fun confirmingForgetCallsBackOnceAndGoesToTheFirstOverviewPage() {
        val view = shown()
        view.requestSelector()
        view.selector.onSelected(dev.codyncspot.model.HostFilter.Single(work.id))
        view.longPressHost(work.id)
        view.overlay.primary.performClick()
        assertEquals(listOf(work.id), forgotten)
        assertEquals(0, (view.route as ShellRoute.Overview).pageIndex)
        view.bind(SpotState(listOf(host(mine, mineBots)), PairingState.Idle))
        assertEquals(0, (view.route as ShellRoute.Overview).pageIndex)
        assertEquals(listOf(work.id), forgotten)
    }

    @Test fun forgetConfirmationClosesWhenItsHostDisappears() {
        val view = shown()
        view.showOverviewPage(1)
        view.longPressHost(work.id)
        view.bind(SpotState(listOf(host(mine, mineBots)), PairingState.Idle))
        assertNull(view.overlay.screen)
        assertTrue(forgotten.isEmpty())
    }

    @Test fun hostAccessibilityActionOpensTheConfirmationNotTheForget() {
        val view = shown()
        val page = view.overviewPage(0)
        assertNull(page.hostActionLabel)
        view.longPressHost(mine.id)
        assertEquals(ShellScreen.Forget(mine), view.overlay.screen)
        assertTrue(forgotten.isEmpty())
        assertTrue(view.handleBack())
        assertNull(view.overlay.screen)
    }

    // Full screens over the pages

    @Test fun unpairedShowsItsScreenAndPairingWinsOverEverything() {
        val view = shown(SpotFixtures.unpaired)
        assertEquals(ShellScreen.Unpaired, view.overlay.screen)
        assertEquals(View.GONE, view.indicator.visibility)
        view.bind(two)
        view.longPressHost()
        view.bind(two.copy(pairing = PairingState.Contacting("我的電腦")))
        assertEquals(ShellScreen.Pairing(PairingState.Contacting("我的電腦")), view.overlay.screen)
        view.bind(two)
        assertEquals(ShellScreen.Forget(mine), view.overlay.screen)
    }

    @Test fun cancellingPairingCallsBackAndHidesTheScreen() {
        val view = shown(two.copy(pairing = PairingState.AwaitingApproval("我的電腦", "482913")))
        view.overlay.primary.performClick()
        assertEquals(1, cancels.size)
        assertNull(view.overlay.screen)
        view.bind(two.copy(pairing = PairingState.Failed(PairFailure.DENIED)))
        assertEquals(ShellScreen.Pairing(PairingState.Failed(PairFailure.DENIED)), view.overlay.screen)
        assertTrue(view.handleBack())
        assertEquals(2, cancels.size)
    }

    @Test fun waitingForLinkIsHandledSafely() {
        val view = shown(SpotFixtures.unpaired.copy(pairing = PairingState.WaitingForLink))
        assertEquals(ShellScreen.Pairing(PairingState.WaitingForLink), view.overlay.screen)
        view.overlay.primary.performClick()
        assertEquals(ShellScreen.Unpaired, view.overlay.screen)
    }

    @Test fun overlayBlocksTouchesAndTheBaseIsHiddenFromAccessibility() {
        val view = shown()
        view.longPressHost()
        val page = view.overviewPage(0)
        val clicks = page.clicks
        Touch(view).apply {
            down(240f, 240f)
            up(240f, 240f, 50)
        }
        assertEquals(clicks, page.clicks)
        val base = view.overviewPager.parent as View
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, base.importantForAccessibility)
    }

    @Test fun overlayAppearingMidGestureCancelsThePage() {
        val view = shown()
        val page = view.overviewPage(0)
        val t = Touch(view)
        t.down(240f, 240f)
        view.bind(two.copy(pairing = PairingState.Contacting("我的電腦")))
        t.move(241f, 240f)
        t.up(241f, 240f)
        assertEquals(1, page.cancels)
        assertEquals(0, page.clicks)
        assertTrue(cancels.isEmpty())
    }

    @Test fun onlyTheCurrentPageIsActiveAndAtMostThreePageViews() {
        val many = SpotState(
            listOf(host(mine, (1..40).map { SpotFixtures.bot(mine, "b$it", "Bot $it", position = it) })),
            PairingState.Idle,
        )
        val view = shown(many)
        view.showOverviewPage(5)
        assertEquals(3, view.overviewPager.childCount)
        assertEquals(0, view.botPager.childCount)
        assertEquals(listOf(5), (4..6).filter { view.overviewPage(it).active })
        assertEquals("6/10", view.indicator.label)
    }

    // Paired: about 2 s, on monotonic time

    @Test fun pairedShowsForTwoSecondsThenTheOverview() {
        val view = shown(two.copy(pairing = PairingState.Paired("我的電腦")))
        scheduler.advance(1_999)
        assertEquals(ShellScreen.Pairing(PairingState.Paired("我的電腦")), view.overlay.screen)
        scheduler.advance(1)
        assertNull(view.overlay.screen)
        assertTrue(view.overviewPage(0).active)
    }

    @Test fun rebindingTheSamePairedDoesNotRestartTheTwoSeconds() {
        val view = shown(two.copy(pairing = PairingState.Paired("我的電腦")))
        scheduler.advance(1_500)
        view.bind(two.copy(pairing = PairingState.Paired("我的電腦")))
        scheduler.advance(500)
        assertNull(view.overlay.screen)
    }

    @Test fun aNewPairingFlowGetsItsOwnTwoSeconds() {
        val view = shown(two.copy(pairing = PairingState.Paired("我的電腦")))
        scheduler.advance(2_000)
        view.bind(two)
        view.bind(two.copy(pairing = PairingState.Paired("我的電腦")))
        assertEquals(ShellScreen.Pairing(PairingState.Paired("我的電腦")), view.overlay.screen)
        scheduler.advance(2_000)
        assertNull(view.overlay.screen)
    }

    @Test fun anotherHostPairedRightAfterwardsGetsItsOwnTwoSeconds() {
        val view = shown(two.copy(pairing = PairingState.Paired("我的電腦")))
        scheduler.advance(1_500)
        view.bind(two.copy(pairing = PairingState.Paired("公司電腦")))
        scheduler.advance(1_000)
        assertEquals(ShellScreen.Pairing(PairingState.Paired("公司電腦")), view.overlay.screen)
        scheduler.advance(1_000)
        assertNull(view.overlay.screen)
    }

    @Test fun detachedTimeCountsAndAnExpiredPairedNeverFlashesBack() {
        val view = shown(two.copy(pairing = PairingState.Paired("我的電腦")))
        val parent = view.parent as android.view.ViewGroup
        scheduler.advance(1_000)
        parent.removeView(view)
        assertEquals(0, scheduler.pending)
        scheduler.advance(500)
        parent.addView(view)
        assertEquals(ShellScreen.Pairing(PairingState.Paired("我的電腦")), view.overlay.screen)
        scheduler.advance(499)
        assertTrue(view.overlay.screen is ShellScreen.Pairing)
        scheduler.advance(1)
        assertNull(view.overlay.screen)

        val again = shown(two.copy(pairing = PairingState.Paired("公司電腦")))
        val parent2 = again.parent as android.view.ViewGroup
        scheduler.advance(1_000)
        parent2.removeView(again)
        scheduler.advance(1_500)
        parent2.addView(again)
        assertNull(again.overlay.screen)
    }

    @Test fun wallClockJumpsDoNotMoveTheDeadlines() {
        val view = shown(two.copy(pairing = PairingState.Paired("我的電腦")))
        val pose = view.targetOffset
        wall -= 3_600_000
        view.bind(two.copy(pairing = PairingState.Paired("我的電腦")))
        wall += 86_400_000
        view.bind(two.copy(pairing = PairingState.Paired("我的電腦")))
        assertTrue(view.overlay.screen is ShellScreen.Pairing)
        assertEquals(pose, view.targetOffset)
        scheduler.advance(2_000)
        assertNull(view.overlay.screen)
    }

    @Test fun nothingIsScheduledWhileNotInTheForeground() {
        val view = shown(two.copy(pairing = PairingState.Paired("我的電腦")))
        assertEquals("one paired timeout and one burn-in tick", 2, scheduler.pending)
        view.setForeground(false)
        assertEquals(0, scheduler.pending)
        assertTrue(livePages(view).none { (it as RecordingPage).active })
        scheduler.advance(10 * BurnIn.PERIOD_MS)
        view.setForeground(true)
        assertNull("expired while away: straight to the overview", view.overlay.screen)
        assertEquals(1, scheduler.pending)
        view.visibility = View.GONE
        assertEquals(0, scheduler.pending)
        view.visibility = View.VISIBLE
        assertEquals(1, scheduler.pending)
    }

    // Burn-in

    @Test fun burnInMovesEveryFiveMinutesWithinFourPixels() {
        val view = shown()
        assertEquals(1, scheduler.pending)
        val seen = mutableListOf(view.targetOffset)
        scheduler.advance(BurnIn.PERIOD_MS - 1)
        assertEquals(seen.last(), view.targetOffset)
        scheduler.advance(1)
        assertNotEquals(seen.last(), view.targetOffset)
        repeat(20) {
            seen += view.targetOffset
            scheduler.advance(BurnIn.PERIOD_MS)
            assertNotEquals(seen.last(), view.targetOffset)
            assertEquals(1, scheduler.pending)
        }
        assertTrue(seen.all { (dx, dy) -> abs(dx) <= 4 && abs(dy) <= 4 })
        assertTrue(seen.toSet().size >= 5)
    }

    @Test fun burnInWaitsForADragToEnd() {
        val view = shown()
        idle(FRAME_SETTLE_MS)
        val before = view.targetOffset
        val t = Touch(view)
        t.swipe(400f, 240f, 300f, 240f, durationMs = 200, release = false)
        scheduler.advance(BurnIn.PERIOD_MS)
        assertEquals(before, view.targetOffset)
        t.up(300f, 240f)
        idle(300)
        assertNotEquals(before, view.targetOffset)
    }

    @Test fun burnInMovesTheWholeScreenOnceAndPagesLayOutForTheMovedCircle() {
        val view = shown()
        view.applyBurnIn(4, -4)
        idle(FRAME_SETTLE_MS)
        val content = view.getChildAt(0)
        assertEquals(4f, content.translationX)
        assertEquals(-4f, content.translationY)
        for (page in livePages(view)) {
            val vp = (page as RecordingPage).laidOutViewport!!
            assertEquals(236f, vp.centerX)
            assertEquals(244f, vp.centerY)
            assertEquals(240f, vp.radius)
            assertEquals("pages are not moved themselves", 0f, page.view.translationX)
        }
        view.applyBurnIn(-4, 4)
        idle(FRAME_SETTLE_MS)
        assertEquals("absolute, not added up", -4f, content.translationX)
    }

    @Test fun indicatorBoxStaysInsideTheCircleAndPagesEndAboveIt() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            val many =
                SpotState(
                    listOf(host(mine, (1..1000).map { SpotFixtures.bot(mine, "b$it", "B$it", position = it) })),
                    PairingState.Idle,
                )
            val view = shown(many)
            view.openBot(BotKey(mine.id, "b999"))
            for ((dx, dy) in OFFSETS) assertIndicatorFits(view, dx, dy, "font $scale ($dx,$dy)")
        }
    }

    private fun assertIndicatorFits(
        view: SpotScreenView,
        dx: Int,
        dy: Int,
        what: String,
    ) {
        view.applyBurnIn(dx, dy)
        idle(FRAME_SETTLE_MS)
        assertEquals("999/1000", view.indicator.label)
        val box = IntArray(2).also { view.indicator.getLocationInWindow(it) }
        val origin = IntArray(2).also { view.getLocationInWindow(it) }
        val left = box[0] - origin[0]
        val top = box[1] - origin[1]
        assertInsideCircle(what, left, top, left + view.indicator.width, top + view.indicator.height)
        val page = view.botPager.pageAt(998) as RecordingPage
        assertTrue("$what: content ends above the indicator", page.laidOutViewport!!.contentBottom + dy <= top)
    }

    // One layout pass carries both the new layout and the new translation.

    @Test fun everyDrawSeesPagesLaidOutForTheTranslationItIsDrawnWith() {
        val view = shown()
        val content = view.getChildAt(0)
        val mismatches = mutableListOf<String>()
        var preDraws = 0
        val check =
            ViewTreeObserver.OnPreDrawListener {
                preDraws++
                val cx = 240f - content.translationX
                val cy = 240f - content.translationY
                for (page in livePages(view)) {
                    val p = page as RecordingPage
                    if (p.visibility != View.VISIBLE) continue
                    val vp = p.laidOutViewport
                    val sameCircle = vp != null && vp.centerX == cx && vp.centerY == cy
                    if (!sameCircle || p.isLayoutRequested) {
                        mismatches += "${p.name}: $vp vs ($cx,$cy) requested=${p.isLayoutRequested}"
                    }
                }
                true
            }
        view.viewTreeObserver.addOnPreDrawListener(check)
        // Fast updates between frames: only the last one is drawn.
        view.applyBurnIn(4, 4)
        view.applyBurnIn(-4, 0)
        view.applyBurnIn(0, -4)
        idle(FRAME_SETTLE_MS)
        assertEquals(0 to -4, view.committedOffset)
        // Same page bounds, new viewport: pages still really lay out again.
        val page = view.overviewPage(0)
        val layouts = page.layouts
        view.applyBurnIn(4, -4)
        idle(FRAME_SETTLE_MS)
        assertTrue(page.layouts > layouts)
        // A page revealed by paging gets the current circle before it is drawn.
        Touch(view).swipe(400f, 240f, 100f, 240f, durationMs = 300)
        idle(300)
        view.applyBurnIn(-4, -4)
        Touch(view).swipe(400f, 240f, 100f, 240f, durationMs = 300)
        idle(300)
        // A page asking for layout after a frame is laid out again before the next draw.
        view.overviewPage(1).requestLayout()
        view.invalidate()
        idle(FRAME_SETTLE_MS)
        assertTrue("frames were drawn: $preDraws", preDraws > 3)
        assertEquals(emptyList<String>(), mismatches)
        val passes = view.layoutPasses
        idle(500)
        assertEquals("no layout loop once settled", passes, view.layoutPasses)
    }

    @Test fun mismatchedRegistrationIsDetected() {
        // Guard for the check above: a page given a viewport outside the shell's pass is caught.
        val view = shown()
        val page = view.overviewPage(0)
        page.setRoundViewport(1f, 2f, 3f, 4f)
        assertTrue(page.isLayoutRequested)
        idle(FRAME_SETTLE_MS)
        assertEquals("the shell's pass wins", 240f - view.committedOffset.first, page.laidOutViewport!!.centerX)
    }

    @Test fun firstBotIdOnTwoHostsStaysDistinct() {
        val twin = SpotFixtures.bot(work, "m-lead", "同 id", position = -1)
        val state = SpotState(listOf(host(mine, mineBots), host(work, workBots + twin)), PairingState.Idle)
        val view = shown(state)
        view.showOverviewPage(1)
        val target = BotKey(work.id, "m-lead")
        val index = view.selection.projection.pages.indexOfFirst { p -> p.slots.any { it?.key == target } }
        view.showOverviewPage(index)
        val cell = view.selection.projection.pages[index].slots.indexOfFirst { it?.key == target }
        view.tapBot(index, cell)
        assertEquals(ShellRoute.Bot(BotKey(work.id, "m-lead")), view.route)
    }

    private companion object {
        val OFFSETS = listOf(-4, 0, 4).flatMap { dx -> listOf(-4, 0, 4).map { dx to it } }
    }
}
