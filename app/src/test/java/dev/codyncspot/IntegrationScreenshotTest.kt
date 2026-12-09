package dev.codyncspot

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import dev.codyncspot.fake.FakeSpotRepository
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.avatar.BotAvatarView
import dev.codyncspot.ui.bot.BotPageView
import dev.codyncspot.ui.overview.OverviewPageView
import dev.codyncspot.ui.shell.assertInsideCircle
import dev.codyncspot.ui.shell.idleNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = IntegrationTestApp::class, qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IntegrationScreenshotTest {
    private val app = RuntimeEnvironment.getApplication() as IntegrationTestApp
    private val offsets = listOf(-4, 0, 4).flatMap { x -> listOf(-4, 0, 4).map { y -> x to y } }

    private fun bounds(view: View): Rect {
        var x = 0f
        var y = 0f
        var node: View? = view
        while (node != null) {
            x += node.left + node.translationX
            y += node.top + node.translationY
            val parent = node.parent as? View
            x -= parent?.scrollX ?: 0
            y -= parent?.scrollY ?: 0
            node = parent
        }
        return Rect(x.toInt(), y.toInt(), x.toInt() + view.width, y.toInt() + view.height)
    }

    private fun leaves(view: View): List<View> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is ViewGroup -> (0 until view.childCount).flatMap { leaves(view.getChildAt(it)) }
        else -> listOf(view)
    }

    private fun check(view: View, indicator: View?) {
        val parts = leaves(view).filter { it.width > 0 && it.height > 0 }
        assertTrue("real composed page has visible content", parts.isNotEmpty())
        for (part in parts) {
            val box = bounds(part)
            assertInsideCircle(part.javaClass.simpleName, box.left, box.top, box.right, box.bottom)
            if (indicator != null) assertFalse("content overlaps indicator", Rect.intersects(box, bounds(indicator)))
        }
    }

    private fun checkPageOffset(
        screen: dev.codyncspot.ui.shell.SpotScreenView,
        botMode: Boolean,
        font: Float,
        offset: Pair<Int, Int>,
    ) {
        val (dx, dy) = offset
        screen.applyBurnIn(dx, dy)
        idleNow()
        RoundShot.capture(screen, "main-geometry-$font-$botMode-$dx-$dy")
        val pager = if (botMode) screen.botPager else screen.overviewPager
        val page = pager.pageAt(pager.currentIndex)!!.view
        check(page, screen.indicator.takeIf { it.visibility == View.VISIBLE })
        assertEquals(dx to dy, screen.committedOffset)
        // Re-measuring a stable state must not apply the movement a second time.
        val before = bounds(leaves(page).first { it.width > 0 })
        RoundShot.capture(screen, "main-geometry-$font-$botMode-$dx-$dy")
        assertEquals(before, bounds(leaves(page).first { it.width > 0 }))
    }

    @Test
    fun formalPagesAndOverlayFitAllNineBurnInExtremesAtBothFontScales() {
        for (font in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(font)
            val long = SpotFixtures.oddities.hosts.single().let {
                it.copy(link = HostLink.Offline, bots = it.bots.take(1))
            }
            val repository = FakeSpotRepository(SpotState(listOf(long), PairingState.Idle))
            app.providedRepository = repository
            val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
            val screen = activity.get().screen
            for (botMode in listOf(false, true)) {
                if (botMode) screen.openBot(long.bots.first().key)
                if (botMode) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                        .idleFor(java.time.Duration.ofMillis(ROUTE_TRANSITION_SETTLE_MS))
                }
                if (botMode) screen.indicator.setPages(1000, 999, numbersOnly = true)
                for (offset in offsets) checkPageOffset(screen, botMode, font, offset)
            }
            repository.emit(repository.state.value.copy(pairing = PairingState.AwaitingApproval("測試電腦", "123456")))
            idleNow()
            for ((dx, dy) in offsets) {
                screen.applyBurnIn(dx, dy)
                RoundShot.capture(screen, "main-geometry-overlay-$font-$dx-$dy")
                check(screen.overlay, null)
            }
            activity.pause().stop().destroy()
        }
    }

    @Test
    fun officialAvatarAndNameReallyMoveWithTheShell() {
        for (botMode in listOf(false, true)) {
            app.providedRepository = FakeSpotRepository(SpotFixtures.oneBot)
            val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
            val screen = activity.get().screen
            if (botMode) screen.openBot(SpotFixtures.oneBot.hosts.single().bots.single().key)
            if (botMode) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(java.time.Duration.ofMillis(ROUTE_TRANSITION_SETTLE_MS))
            }
            screen.applyBurnIn(0, 0)
            RoundShot.capture(screen, "main-movement-$botMode-before")
            val page = if (botMode) screen.botPager.pageAt(0)!!.view else screen.overviewPager.pageAt(0)!!.view
            val avatar = leaves(page).filterIsInstance<BotAvatarView>().single()
            val before = bounds(avatar)
            screen.applyBurnIn(4, -4)
            RoundShot.capture(screen, "main-movement-$botMode-after")
            val after = bounds(avatar)
            assertEquals("avatar centre x moves", 4f, after.exactCenterX() - before.exactCenterX(), 1f)
            assertEquals("avatar centre y moves", -4f, after.exactCenterY() - before.exactCenterY(), 1f)
            activity.pause().stop().destroy()
        }
    }

    @Test
    fun memberLookupIsHostScopedAndRefreshedBeforeBothPageTypesBind() {
        val one = SpotFixtures.mine
        val two = SpotFixtures.work
        val member = SpotFixtures.bot(one, "same", "成員")
        val other = SpotFixtures.bot(two, "same", "另一台", BotStatus.WORKING)
        val group = SpotFixtures.bot(one, "group", "群組", pinned = true, members = listOf("same"))
        val state = SpotState(
            listOf(SpotFixtures.host(one, listOf(group, member)), SpotFixtures.host(two, listOf(other))),
            PairingState.Idle,
        )
        val repository = FakeSpotRepository(state)
        app.providedRepository = repository
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        val screen = activity.get().screen
        val overview = screen.overviewPager.pageAt(0)!!.view as OverviewPageView
        val slot = screen.selection.projection.pages[0].slots.indexOfFirst { it?.key == group.key }
        val groupAvatar = overview.cells[slot].avatarView as BotAvatarView
        assertEquals(1, groupAvatar.resolvedMemberCount)
        screen.openBot(group.key)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(java.time.Duration.ofMillis(ROUTE_TRANSITION_SETTLE_MS))
        val botPage = screen.botPager.pageAt(screen.botPager.currentIndex)!!.view as BotPageView
        assertEquals(1, (botPage.avatar.view as BotAvatarView).resolvedMemberCount)
        // Group summary is unchanged; only its member vanished. The same id on another host must not fill it.
        repository.emit(state.copy(hosts = listOf(SpotFixtures.host(one, listOf(group)), state.hosts[1])))
        idleNow()
        assertEquals(0, (botPage.avatar.view as BotAvatarView).resolvedMemberCount)
        screen.handleBack()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(java.time.Duration.ofMillis(ROUTE_TRANSITION_SETTLE_MS))
        val updated = screen.overviewPager.pageAt(0)!!.view as OverviewPageView
        assertEquals(0, (updated.cells.first().avatarView as BotAvatarView).resolvedMemberCount)
        activity.pause().stop().destroy()
    }
}
