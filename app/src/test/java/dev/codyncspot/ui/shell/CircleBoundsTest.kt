package dev.codyncspot.ui.shell

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import dev.codyncspot.CircleContentCheck
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.avatar.AvatarComponents
import dev.codyncspot.ui.avatar.BotAvatarView
import dev.codyncspot.ui.avatar.MemberResolver
import dev.codyncspot.ui.bot.BotPageTestKit
import dev.codyncspot.ui.common.BotAvatarFactory
import dev.codyncspot.ui.overview.OverviewPageView
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Independent #42 audit: no screenshot or production files changed.
 * #18's final composition is tracked by #54; these are the existing independent pages and shell stand-ins.
 * No safe inset: every nontransparent important pixel centre must be within R240.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CircleBoundsTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val clock = Clock { SpotFixtures.NOW }
    private val failures = mutableListOf<String>()

    @After fun restoreFont() = RuntimeEnvironment.setFontScale(1f)

    @Test fun independentPagesAtEveryFontAndOffset() {
        matrix { scale, dx, dy ->
            for ((name, state) in fixtures()) {
                val components = AvatarComponents(
                    clock,
                    MemberResolver { key ->
                        state.hosts.flatMap { it.bots }.find { it.key == key }
                    },
                )
                val avatars = BotAvatarFactory {
                    (components.avatars.create(it) as BotAvatarView).apply { snapshotMillis = 400L }
                }
                for ((index, data) in state.overviewPages().withIndex()) {
                    val page = OverviewPageView(
                        context,
                        avatars,
                        components.dots,
                        components.statusLabels,
                        clock,
                    ).apply {
                        bind(data)
                        setRoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
                    }
                    audit("overview/$name/$index/$scale/$dx/$dy", shifted(page, dx, dy))
                }
                for (host in state.hosts) {
                    for (bot in host.bots) {
                        val page = BotPageTestKit.page(context, BotPageTestKit.official()).apply {
                            bind(bot, host)
                            setRoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
                        }
                        audit("bot/$name/${bot.key.botId}/$scale/$dx/$dy", shifted(page, dx, dy))
                    }
                }
            }
        }
        finish()
    }

    @Test fun shellFullScreensIndicatorsAndArrowsAtEveryFontAndOffset() {
        matrix { scale, dx, dy ->
            for ((name, state) in fixtures() + fullScreens()) {
                val screen = SpotScreenView(
                    context,
                    { FakeOverviewPage(it) },
                    { FakeBotPage(it) },
                    clock,
                    FakeScheduler(),
                ).apply { bind(state) }
                screen.applyBurnIn(dx, dy)
                if (state.hosts.isNotEmpty()) {
                    for (index in state.overviewPages().indices) {
                        screen.showOverviewPage(index)
                        audit("shell-overview/$name/$index/$scale/$dx/$dy", screen)
                    }
                    for (bot in state.botsInOrder()) {
                        screen.openBot(bot.key)
                        audit("shell-bot/$name/${bot.key.botId}/$scale/$dx/$dy", screen)
                    }
                    screen.handleBack()
                    val page = screen.overviewPager.pageAt(screen.overviewPager.currentIndex) as FakeOverviewPage
                    page.onHostLongPressed(state.hosts.first().host.id)
                    audit("forget/$name/$scale/$dx/$dy", screen)
                } else {
                    audit("fullscreen/$name/$scale/$dx/$dy", screen)
                }
            }
        }
        finish(knownStandIns = true)
    }

    private fun shifted(page: View, dx: Int, dy: Int): View = FrameLayout(context).apply {
        addView(page, FrameLayout.LayoutParams(480, 480))
        page.translationX = dx.toFloat()
        page.translationY = dy.toFloat()
    }

    private fun audit(name: String, root: View) {
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        root.measure(spec, spec)
        root.layout(0, 0, 480, 480)
        val shell = root as? SpotScreenView
        val ink = CircleContentCheck.inspect(
            root,
            skip = { view ->
                // Only settled pages count. Neighbours are intentionally outside the viewport.
                val pager = view.parent as? SwipePager
                val adjacent = pager != null && view !== pager.pageAt(pager.currentIndex)?.view
                // An opaque full screen deliberately hides base pages/indicator.
                val covered = shell?.overlay?.screen != null &&
                    (view === shell.overviewPager || view === shell.botPager || view === shell.indicator)
                adjacent || covered
            },
            groupInk = { group ->
                if (group is FakeOverviewPage || group is FakeBotPage) {
                    { canvas -> group.draw(canvas) }
                } else if (group is SwipePager) {
                    { _ -> Unit } // Actual parent composition is audited separately below.
                } else {
                    null
                }
            },
        )
        assertTrue("$name inspected no important content", ink.isNotEmpty())
        if (shell != null && shell.overlay.screen == null) auditActualArrows(name, shell)
        val outside = ink.filter { it.outside > 0 }
        if (outside.isNotEmpty()) failures += "$name: ${outside.joinToString()}"
    }

    private fun finish(knownStandIns: Boolean = false) {
        val expected = if (knownStandIns) {
            javaClass.getResourceAsStream("/circle-known-failures.txt")!!.bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() && !it.startsWith("#") }.toSet()
            }
        } else {
            emptySet()
        }
        // Exact comparison: new/worsened failures AND resolved/stale exceptions demand review.
        org.junit.Assert.assertEquals("Known stand-ins: #56; composition follow-up: #54", expected, failures.toSet())
    }

    private fun auditActualArrows(name: String, shell: SpotScreenView) {
        val pager = if (shell.botPager.visibility == View.VISIBLE) shell.botPager else shell.overviewPager
        val count = pager.adapter?.count ?: 0
        val hidden = (0 until pager.childCount).map { pager.getChildAt(it) } + shell.indicator
        val visibilities = hidden.map { it.visibility }
        val groups = groupsIn(shell)
        val backgrounds = groups.map { it.background }
        try {
            hidden.forEach { it.visibility = View.INVISIBLE }
            groups.forEach { it.background = null }
            val allArrows = CircleContentCheck.drawing(shell, "$name/actual-arrows") { shell.draw(it) }
            allArrows.filter { it.outside > 0 }.forEach { failures += "$name: $it" }
            for ((side, expected) in listOf(
                "left" to (count > 1 && pager.currentIndex > 0),
                "right" to (count > 1 && pager.currentIndex < count - 1),
            )) {
                val arrows = CircleContentCheck.drawing(shell, "$name/actual-$side-arrow") { canvas ->
                    if (side == "left") {
                        canvas.clipRect(-32, -32, 48, 512)
                    } else {
                        canvas.clipRect(432, -32, 512, 512)
                    }
                    shell.draw(canvas) // Includes actual dispatchDraw and Android scroll compensation.
                }
                org.junit.Assert.assertEquals("$name/$side arrow presence", expected, arrows.isNotEmpty())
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

    private fun matrix(block: (Float, Int, Int) -> Unit) {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for ((dx, dy) in listOf(0 to 0, -4 to -4, -4 to 4, 4 to -4, 4 to 4)) block(scale, dx, dy)
        }
    }

    private fun fixtures() = listOf(
        "many" to SpotFixtures.twoHosts,
        "single" to SpotState(
            listOf(SpotFixtures.host(SpotFixtures.mine, SpotFixtures.mineBots.take(1))), PairingState.Idle,
        ),
        "numeric" to SpotState(
            listOf(
                SpotFixtures.host(
                    SpotFixtures.mine,
                    (1..40).map {
                        SpotFixtures.bot(SpotFixtures.mine, "b$it", "Bot $it", position = it)
                    },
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
            "approve" to pairing(PairingState.AwaitingApproval("我的電腦", "482913")),
            "paired" to pairing(PairingState.Paired("我的電腦")),
        ) + PairFailure.entries.map { "failure-$it" to pairing(PairingState.Failed(it)) }
    }
}
