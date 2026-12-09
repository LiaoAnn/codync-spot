package dev.codyncspot.ui.overview

import android.app.Activity
import android.content.Context
import android.graphics.RectF
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import dev.codyncspot.R
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.OverviewPage
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.UpdateSide
import dev.codyncspot.ui.common.BotAvatar
import dev.codyncspot.ui.common.BotAvatarFactory
import dev.codyncspot.ui.common.BotDotFactory
import dev.codyncspot.ui.common.BotDotIndicator
import dev.codyncspot.ui.common.StatusLabelFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.hypot

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Suppress("LargeClass") // One class per screen keeps every overview behaviour next to its helpers.
class OverviewPageViewTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val mine = SpotFixtures.mine
    private var statusLabelsCreated = 0
    private val originalZone = TimeZone.getDefault()

    @Before fun zone() = TimeZone.setDefault(TimeZone.getTimeZone("Asia/Taipei"))

    @After fun restore() {
        RuntimeEnvironment.setFontScale(1f)
        TimeZone.setDefault(originalZone)
    }

    private class FakeAvatar(
        context: Context,
    ) : View(context),
        BotAvatar {
        override val view: View get() = this
        val bound = mutableListOf<BotSummary>()
        var moving = false
        var size = 0

        override fun bind(bot: BotSummary) {
            bound += bot
        }

        override fun setAnimating(on: Boolean) {
            moving = on
        }

        override fun setSizePx(px: Int) {
            size = px
            requestLayout()
        }

        override fun onMeasure(
            widthMeasureSpec: Int,
            heightMeasureSpec: Int,
        ) = setMeasuredDimension(size, size)
    }

    private class FakeDot(
        context: Context,
    ) : View(context),
        BotDotIndicator {
        override val view: View get() = this
        val bound = mutableListOf<BotDot?>()

        override fun bind(dot: BotDot?) {
            bound += dot
            visibility = if (dot == null) GONE else VISIBLE
        }

        override fun onMeasure(
            widthMeasureSpec: Int,
            heightMeasureSpec: Int,
        ) = setMeasuredDimension(16, 16)
    }

    private fun newPage(clock: Clock = Clock { SpotFixtures.NOW }) =
        OverviewPageView(
            context,
            BotAvatarFactory { FakeAvatar(it) },
            BotDotFactory { FakeDot(it) },
            StatusLabelFactory {
                statusLabelsCreated++
                error("the overview shows no status text")
            },
            clock,
        )

    private fun OverviewPageView.layoutRound(): OverviewPageView {
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        measure(spec, spec)
        layout(0, 0, 480, 480)
        return this
    }

    private fun View.rectIn(root: View): RectF {
        var x = left.toFloat()
        var y = top.toFloat()
        var p = parent
        while (p !== root) {
            val v = p as View
            x += v.left
            y += v.top
            p = v.parent
        }
        return RectF(x, y, x + width, y + height)
    }

    private fun RectF.inCircle(
        cx: Float = 240f,
        cy: Float = 240f,
        r: Float = 240f,
    ): Boolean =
        listOf(left to top, right to top, left to bottom, right to bottom).all { (x, y) ->
            hypot(x - cx, y - cy) <= r + 0.5f
        }

    private fun OverviewCellView.avatar() = avatarView as FakeAvatar

    private fun OverviewCellView.dot() = dotView as FakeDot

    private fun pageOf(
        bots: List<BotSummary>,
        link: HostLink = HostLink.Connected,
        lastSeen: Long? = SpotFixtures.NOW,
    ) = OverviewPage(SpotFixtures.host(mine, bots, link, lastSeenMillis = lastSeen), bots, 0, 1)

    private val twoHostPages = SpotFixtures.twoHosts.overviewPages()

    @Test fun oneToFourBotsFitTheCircleAtBothFontScales() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for (n in 1..4) checkFits(n, scale)
        }
    }

    private fun checkFits(
        n: Int,
        scale: Float,
    ) {
        val view = newPage().apply { bind(pageOf(SpotFixtures.mineBots.take(n))) }.layoutRound()
        assertEquals("cells for $n at $scale", n, view.cells.size)
        view.cells.forEach { cell ->
            val tag = "$n bots, font $scale, ${cell.name.text}"
            assertTrue("avatar ≥ 100: $tag", cell.avatar().size >= 100)
            assertTrue("avatar in circle: $tag", cell.avatar().rectIn(view).inCircle())
            assertTrue("name in circle: $tag", cell.name.rectIn(view).inCircle())
            assertTrue("name ≥ 20sp: $tag", cell.name.textSize >= 20f * scale - 0.01f)
            assertEquals("one line: $tag", 1, cell.name.maxLines)
            assertTrue("touch ≥ 64: $tag", cell.width >= 64 && cell.height >= 64)
            assertTrue("name under avatar: $tag", cell.name.top >= cell.avatar().bottom)
            assertTrue("bottom band free: $tag", cell.rectIn(view).bottom <= 450f)
        }
        val boxes = view.cells.map { it.rectIn(view) }
        boxes.forEachIndexed { i, box ->
            boxes.drop(i + 1).forEach { assertFalse("cells overlap: $n at $scale", RectF.intersects(box, it)) }
        }
        listOf(view.headerIcon, view.headerName, view.headerPage).forEach {
            assertTrue("header in circle: $n at $scale", it.rectIn(view).inCircle())
        }
    }

    @Test fun cellsFillTheSameFourSlotsInOrderRegardlessOfBotCount() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            val full = newPage().apply { bind(pageOf(SpotFixtures.mineBots.take(4))) }.layoutRound()
            val expected = full.cells.map { it.rectIn(full) to it.avatarView.rectIn(full) }
            for (count in 1..4) {
                val view = newPage().apply { bind(pageOf(SpotFixtures.mineBots.take(count))) }.layoutRound()
                assertEquals(count, view.cells.size)
                assertEquals(SpotFixtures.mineBots.take(count), view.cells.map { it.avatar().bound.last() })
                view.cells.forEachIndexed { index, cell ->
                    assertEquals("cell $index of $count at $scale", expected[index].first, cell.rectIn(view))
                    assertEquals(
                        "avatar $index of $count at $scale",
                        expected[index].second,
                        cell.avatarView.rectIn(view),
                    )
                }
            }
        }
    }

    @Test fun tappingACellReportsItsWholeBotKey() {
        val view = newPage()
        val taps = mutableListOf<BotKey>()
        view.onBotTapped = { taps += it }
        view.bind(twoHostPages[0])
        view.layoutRound()
        view.cells.forEach { it.performClick() }
        assertEquals(twoHostPages[0].bots.map { it.key }, taps)

        // Same bot id on another host: the key keeps its host.
        val work = SpotFixtures.work
        val twin = SpotFixtures.bot(work, "m-lead", "同名")
        taps.clear()
        view.bind(OverviewPage(SpotFixtures.host(work, listOf(twin)), listOf(twin), 0, 1))
        view.layoutRound()
        view.cells.single().performClick()
        assertEquals(listOf(BotKey(work.id, "m-lead")), taps)
    }

    @Test fun cellsAreWholeTouchTargetsWithFullDescriptionsAndNoStatusText() {
        val view = newPage().apply { bind(twoHostPages[0]) }.layoutRound()
        val cell = view.cells[1] // 研究員: needs you, needs-you dot
        assertTrue(cell.isClickable)
        val description = cell.contentDescription.toString()
        listOf("研究員", "需要你", "我的電腦").forEach { assertTrue(description, description.contains(it)) }
        assertTrue(view.cells[2].contentDescription.toString().contains("未讀"))
        assertTrue(view.cells[3].contentDescription.toString().contains("失敗"))
        view.cells.forEach {
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, it.avatar().importantForAccessibility)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, it.name.importantForAccessibility)
            assertFalse(it.avatar().isClickable)
            assertEquals(3, it.childCount) // avatar, dot, name: no status label
        }
        assertEquals(0, statusLabelsCreated)
    }

    @Test fun dotsComeFromTheModelUnchanged() {
        val view = newPage().apply { bind(twoHostPages[0]) }.layoutRound()
        assertEquals(twoHostPages[0].bots.map { it.dot }, view.cells.map { it.dot().bound.last() })
        val visible = view.cells.filter { it.dot().visibility == View.VISIBLE }
        visible.forEach { cell ->
            val dot = cell.dot().rectIn(view)
            val name = cell.name.rectIn(view)
            assertTrue("dot beside the name", dot.right <= name.left + 1f && dot.centerY() in name.top..name.bottom)
        }
    }

    @Test fun rebindingTheSamePageBindsEveryAvatarAgain() {
        val view = newPage()
        view.bind(twoHostPages[0])
        val first = view.cells.map { it.avatar() }
        view.bind(twoHostPages[0])
        view.cells.forEach { assertTrue(it.avatar().bound.isNotEmpty()) }
        val total = (first + view.cells.map { it.avatar() }).distinct().sumOf { it.bound.size }
        assertEquals(8, total)
    }

    @Test fun animatesOnlyWhileActiveAndConnected() {
        val view = newPage().apply { bind(twoHostPages[0]) }
        assertEquals(4, view.cells.size)
        assertTrue("off by default", view.cells.none { it.avatar().moving })
        view.setActive(true)
        assertTrue(view.cells.all { it.avatar().moving })
        view.setActive(false)
        assertTrue(view.cells.none { it.avatar().moving })

        val offlinePages = SpotFixtures.oneHostOffline.overviewPages()
        view.setActive(true)
        view.bind(offlinePages.last()) // work computer, offline
        assertEquals(2, view.cells.size)
        assertTrue("offline stays still", view.cells.none { it.avatar().moving })
        view.bind(offlinePages.first()) // my computer is fine
        assertTrue(view.cells.all { it.avatar().moving })
        view.bind(pageOf(SpotFixtures.mineBots.take(2), HostLink.Connecting))
        assertTrue("reconnecting stays still", view.cells.none { it.avatar().moving })
        view.bind(twoHostPages[0].copy(host = twoHostPages[0].host.copy(rosterReady = false)))
        assertTrue("roster not ready stays still", view.cells.none { it.avatar().moving })
    }

    @Test fun offlineDimsOldBotsAndShowsLastUpdate() {
        val pages = SpotFixtures.oneHostOffline.overviewPages()
        val view = newPage().apply { bind(pages.last()) }.layoutRound()
        assertEquals(View.VISIBLE, view.notice.visibility)
        assertEquals("連不上・最後更新 10:32", view.notice.text.toString())
        assertEquals(2, view.cells.size)
        view.cells.forEach {
            assertTrue(it.avatar().alpha < 1f)
            assertTrue(it.contentDescription.toString().contains("連不上"))
        }
        assertTrue(view.notice.rectIn(view).inCircle())

        view.bind(pages.first()).also { view.layoutRound() }
        assertEquals("other host unaffected", View.INVISIBLE, view.notice.visibility)
        view.cells.forEach { assertEquals(1f, it.avatar().alpha) }

        view.bind(pageOf(SpotFixtures.mineBots.take(1), HostLink.Offline, lastSeen = null))
        assertEquals("連不上・尚無更新紀錄", view.notice.text.toString())
        view.bind(pageOf(SpotFixtures.mineBots.take(1), HostLink.Offline, SpotFixtures.NOW - 86_400_000L))
        assertEquals("連不上・最後更新 12/8 10:42", view.notice.text.toString())
        view.bind(pageOf(SpotFixtures.mineBots.take(1), HostLink.Connecting))
        assertEquals("正在重新連線…", view.notice.text.toString())
    }

    @Test fun hostStatesWithoutBotsShowOneMessage() {
        val view = newPage()
        fun message(page: OverviewPage): Pair<String, String> {
            view.bind(page)
            view.layoutRound()
            assertEquals(0, view.cells.size)
            assertEquals(View.VISIBLE, view.messageTitle.visibility)
            assertTrue(view.messageTitle.rectIn(view).inCircle())
            val body = if (view.messageBody.visibility == View.VISIBLE) view.messageBody.text.toString() else ""
            return view.messageTitle.text.toString() to body
        }
        assertEquals("正在連線…" to "", message(SpotFixtures.connecting.overviewPages().single()))
        assertEquals("這台電腦沒有 bot" to "", message(SpotFixtures.noBots.overviewPages().single()))
        val bots = SpotFixtures.mineBots.take(2)
        val revoked = message(pageOf(bots, HostLink.NeedsPairing(PairingLoss.REVOKED)))
        assertEquals("需要重新配對", revoked.first)
        assertTrue(revoked.second, revoked.second.contains("重新配對"))
        val expired = message(pageOf(bots, HostLink.NeedsPairing(PairingLoss.EXPIRED))).second
        val identity = message(pageOf(bots, HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED))).second
        assertEquals(3, setOf(revoked.second, expired, identity).size)
        val host = message(pageOf(bots, HostLink.UpdateNeeded(UpdateSide.HOST)))
        val app = message(pageOf(bots, HostLink.UpdateNeeded(UpdateSide.APP)))
        assertEquals("需要更新", host.first)
        assertNotEquals(host.second, app.second)
        // Back to a normal page: the message goes away.
        view.bind(twoHostPages[0])
        assertEquals(View.GONE, view.messageTitle.visibility)
        assertEquals(View.GONE, view.messageBody.visibility)
    }

    @Test fun headerNamesHostAndPageAndShortensLongNames() {
        val view = newPage().apply { bind(twoHostPages[1]) }.layoutRound()
        assertEquals("我的電腦", view.headerName.text.toString())
        assertEquals("2/2", view.headerPage.text.toString().trim('・', ' '))
        assertTrue(view.header.contentDescription.toString().contains("我的電腦"))

        RuntimeEnvironment.setFontScale(1.3f)
        val long = newPage().apply { bind(SpotFixtures.oddities.overviewPages().first()) }.layoutRound()
        assertTrue(long.headerName.layout.getEllipsisCount(0) > 0)
        assertEquals("1/2", long.headerPage.text.toString().trim('・', ' '))
        assertEquals(0, long.headerPage.layout.getEllipsisCount(0))
        assertTrue(long.headerName.rectIn(long).inCircle() && long.headerPage.rectIn(long).inCircle())
        val name = long.cells.first().name
        assertTrue(name.layout.getEllipsisCount(0) > 0)
    }

    @Test fun longHostNamesEllipsizeWithoutLosingTheIconOrPageAtBothFontsAndShifts() {
        val shifts = listOf(-4, 0, 4).flatMap { dx -> listOf(-4, 0, 4).map { dy -> dx to dy } }
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            val view = newPage().apply { bind(SpotFixtures.oddities.overviewPages().first()) }
            shifts.forEach { (dx, dy) ->
                view.setRoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
                view.layoutRound()
                assertEquals(android.text.TextUtils.TruncateAt.END, view.headerName.ellipsize)
                assertEquals(1, view.headerName.lineCount)
                assertTrue(view.headerName.layout.getEllipsisCount(0) > 0)
                val visibleEnd = view.headerName.layout.getEllipsisStart(0)
                val visibleText = view.headerName.text.take(visibleEnd).toString() + "…"
                val slack = view.headerName.width - view.headerName.paint.measureText(visibleText)
                assertTrue("unused name width $slack at $scale", slack in -1f..2f)
                assertEquals(0, view.headerPage.layout.getEllipsisCount(0))
                assertTrue(view.headerIcon.width > 0)
                val icon = view.headerIcon.rectIn(view)
                val name = view.headerName.rectIn(view)
                val page = view.headerPage.rectIn(view)
                assertTrue(icon.right <= name.left && name.right <= page.left)
                assertEquals(480f, icon.left + page.right, 2f)
                listOf(icon, name, page).forEach { assertTrue(it.inCircle(240f - dx, 240f - dy)) }
            }
        }
    }

    private fun touch(
        view: View,
        action: Int,
        x: Float,
        y: Float,
        down: Long,
    ) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun idle(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    @Test fun hostLongPressNeedsThreeSecondsAndCancels() {
        val view = newPage().apply { bind(twoHostPages[0]) }.layoutRound()
        val pressed = mutableListOf<HostId>()
        view.onHostLongPressed = { pressed += it }
        val h = view.header
        val x = h.width / 2f
        val y = h.height / 2f

        var down = SystemClock.uptimeMillis()
        touch(h, MotionEvent.ACTION_DOWN, x, y, down)
        idle(2_999)
        assertTrue(pressed.isEmpty())
        idle(1)
        assertEquals(listOf(mine.id), pressed)
        touch(h, MotionEvent.ACTION_UP, x, y, down)

        pressed.clear()
        down = SystemClock.uptimeMillis()
        touch(h, MotionEvent.ACTION_DOWN, x, y, down)
        idle(500)
        touch(h, MotionEvent.ACTION_UP, x, y, down)
        idle(3_000)
        assertTrue("short press", pressed.isEmpty())

        val slop = ViewConfiguration.get(context).scaledTouchSlop
        down = SystemClock.uptimeMillis()
        touch(h, MotionEvent.ACTION_DOWN, x, y, down)
        touch(h, MotionEvent.ACTION_MOVE, x + slop + 4, y, down)
        idle(3_500)
        assertTrue("moved away", pressed.isEmpty())
        touch(h, MotionEvent.ACTION_UP, x, y, down)

        down = SystemClock.uptimeMillis()
        touch(h, MotionEvent.ACTION_DOWN, x, y, down)
        touch(h, MotionEvent.ACTION_CANCEL, x, y, down)
        idle(3_500)
        assertTrue("cancelled", pressed.isEmpty())

        down = SystemClock.uptimeMillis()
        touch(h, MotionEvent.ACTION_DOWN, x, y, down)
        view.bind(twoHostPages[2])
        idle(3_500)
        assertTrue("rebind cancels", pressed.isEmpty())
        assertTrue("header touch ≥ 64", h.height >= 64)
    }

    @Test fun hostAccessibilityActionIsDroppedWhenThePageShowsAnotherHost() {
        val view = newPage().apply { bind(twoHostPages[0]) }.layoutRound()
        var forgets = 0
        view.setHostAccessibilityAction("忘記這台電腦") { forgets++ }
        view.bind(twoHostPages[1]) // same host, next page: keeps it
        assertEquals(1, view.header.createAccessibilityNodeInfo().actionList.count { it.label != null })
        view.bind(twoHostPages[2]) // another host: the old host's action must not survive
        assertTrue(view.header.createAccessibilityNodeInfo().actionList.none { it.label != null })
        assertFalse(view.header.performAccessibilityAction(R.id.overview_host_action, null))
        assertEquals(0, forgets)
    }

    @Test fun hostLongPressSurvivesSmallMovesAndStopsOnDetach() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = newPage().apply { bind(twoHostPages[0]) }
        activity.setContentView(view)
        view.layoutRound()
        val pressed = mutableListOf<HostId>()
        view.onHostLongPressed = { pressed += it }
        val h = view.header
        val x = h.width / 2f
        val y = h.height / 2f
        val slop = ViewConfiguration.get(context).scaledTouchSlop

        var down = SystemClock.uptimeMillis()
        touch(h, MotionEvent.ACTION_DOWN, x, y, down)
        touch(h, MotionEvent.ACTION_MOVE, x + slop - 1, y, down)
        idle(3_000)
        assertEquals("a small move keeps the hold", listOf(mine.id), pressed)
        touch(h, MotionEvent.ACTION_UP, x, y, down)

        pressed.clear()
        down = SystemClock.uptimeMillis()
        touch(h, MotionEvent.ACTION_DOWN, x, y, down)
        (view.parent as android.view.ViewGroup).removeView(view)
        idle(3_500)
        assertTrue("detached", pressed.isEmpty())
    }

    @Test fun hostAccessibilityActionIsOneReplaceableAction() {
        val view = newPage().apply { bind(twoHostPages[0]) }.layoutRound()
        fun actions(): List<AccessibilityNodeInfo.AccessibilityAction> =
            view.header.createAccessibilityNodeInfo().actionList.filter { it.label != null }
        assertTrue(actions().isEmpty())
        var forgets = 0
        view.setHostAccessibilityAction("忘記這台電腦") { forgets++ }
        view.setHostAccessibilityAction("忘記這台電腦") { forgets += 10 }
        val action = actions().single()
        assertEquals("忘記這台電腦", action.label.toString())
        assertTrue(view.header.performAccessibilityAction(action.id, null))
        assertEquals(10, forgets)
        view.setHostAccessibilityAction("忘記這台電腦", null)
        assertTrue(actions().isEmpty())
        assertFalse(view.header.performAccessibilityAction(action.id, null))
    }

    @Test fun viewportRelaysOutWithinTheMovedCircleWithoutTranslation() {
        val shifts = listOf(-4, 0, 4).flatMap { dx -> listOf(-4, 0, 4).map { dy -> dx to dy } }
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for (n in 1..4) {
                val view = newPage().apply { bind(pageOf(SpotFixtures.mineBots.take(n))) }.layoutRound()
                shifts.forEach { (dx, dy) -> checkShift(view, dx, dy, "n=$n font=$scale dx=$dx dy=$dy") }
            }
        }
    }

    /** The shell moved the page by (dx, dy): the page gets the circle where it now lands, in its own px. */
    private fun checkShift(
        view: OverviewPageView,
        dx: Int,
        dy: Int,
        tag: String,
    ) {
        val cx = 240f - dx
        val cy = 240f - dy
        val bottom = 450f - dy
        view.setRoundViewport(cx, cy, 240f, bottom)
        view.layoutRound()
        view.cells.forEach { cell ->
            assertTrue(tag, cell.avatar().size >= 100)
            val contents = listOf(cell.avatarView, cell.name) +
                if (cell.dotView.visibility == View.VISIBLE) listOf(cell.dotView) else emptyList()
            contents.forEach { child ->
                val screen = child.rectIn(view).apply { offset(dx.toFloat(), dy.toFloat()) }
                assertFalse("$tag arrow left $screen", RectF.intersects(screen, RectF(0f, 213f, 36f, 267f)))
                assertFalse("$tag arrow right $screen", RectF.intersects(screen, RectF(444f, 213f, 480f, 267f)))
            }
            assertTrue(tag, cell.avatar().rectIn(view).inCircle(cx, cy))
            assertTrue("$tag name ${cell.name.text}", cell.name.rectIn(view).inCircle(cx, cy))
            assertTrue("$tag ${cell.rectIn(view)}", cell.rectIn(view).bottom <= bottom)
        }
        val headerContents = listOf(view.headerIcon, view.headerName, view.headerPage)
        headerContents.forEach { assertTrue(tag, it.rectIn(view).inCircle(cx, cy)) }
        val headerBottom = headerContents.maxOf { it.rectIn(view).bottom }
        val firstAvatarTop = view.cells.minOf { it.avatarView.rectIn(view).top }
        val minimumGap = if (context.resources.configuration.fontScale >= 1.3f) 39f else 11f
        assertTrue("$tag header gap ${firstAvatarTop - headerBottom}", firstAvatarTop - headerBottom >= minimumGap)
        assertEquals(0f, view.translationX)
        assertEquals(0f, view.translationY)
    }

    @Test fun viewportSetterOnlySchedulesLayoutWhenItChanges() {
        val view = newPage().apply { bind(twoHostPages[0]) }.layoutRound()
        view.setRoundViewport(240f, 240f, 240f, 450f)
        assertFalse("default viewport is unchanged", view.isLayoutRequested)
        view.setRoundViewport(236f, 244f, 240f, 446f)
        assertTrue(view.isLayoutRequested)
        view.layoutRound()
        // Nominal anchors: the shell moves the page for burn-in; the page must not shift back against it, so the
        // 2×2 grid stays centred on the page's own middle (240), not on the moved circle (236, 244).
        val centres = view.cells.map { it.rectIn(view) }
        assertEquals(480f, centres[0].centerX() + centres[1].centerX(), 1f)
        assertEquals(480f, centres[2].centerX() + centres[3].centerX(), 1f)
        assertTrue(runCatching { view.setRoundViewport(240f, 240f, 0f, 450f) }.isFailure)
        assertTrue(runCatching { view.setRoundViewport(Float.NaN, 240f, 240f, 450f) }.isFailure)
        assertTrue(abs(view.translationX) + abs(view.translationY) == 0f)
    }
}
