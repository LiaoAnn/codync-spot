package dev.codyncspot

import android.view.accessibility.AccessibilityNodeInfo
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.hostselector.HostSelectorView
import dev.codyncspot.ui.shell.TransientHostFilterStore
import dev.codyncspot.ui.shell.host
import dev.codyncspot.ui.shell.idle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Actual production shell, fixed chrome, avatars and selector; large-font files remain internal evidence. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HostSelectorAppScreenshotTest {
    @Test fun allSingleMenuHealthAndForgetInTheProductionShell() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for ((name, state) in states()) shoot(name, state, scale)
        }
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun shoot(name: String, state: SpotState, scale: Float) {
        val presentation = SpotPresentation(
            RuntimeEnvironment.getApplication(),
            Clock { SpotFixtures.NOW },
            TransientHostFilterStore(),
        )
        presentation.bind(state)
        val screen = presentation.screen
        val activity = host(screen)
        try {
            screen.applyBurnIn(0, 0)
            idle(60)
            val prefix = "selector-app-" + (if (scale == 1f) "normal" else "large-internal") + "-" + name
            fun capture(suffix: String) = RoundShot.capture(screen, "$prefix-$suffix")
            capture("all-first")
            screen.showOverviewPage(screen.selection.projection.pages.lastIndex)
            capture("all-last")
            screen.requestSelector()
            idle(60)
            assertTrue(screen.selectorOpen)
            capture("menu-all-top")
            val menu = screen.selector.view as HostSelectorView
            if (state.hosts.size == 4) {
                repeat(state.hosts.size) {
                    menu.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null)
                }
                idle(60)
                assertEquals(
                    "last host visible at the bottom",
                    android.view.View.VISIBLE,
                    menu.rows.last().visibility,
                )
                capture("menu-all-bottom")
            }
            menu.onSelected(HostFilter.Single(state.hosts.last().host.id))
            idle(60)
            assertEquals(HostFilter.Single(state.hosts.last().host.id), screen.selection.filter)
            capture("single")
            screen.requestSelector()
            idle(60)
            capture("menu-single")
            menu.rows.last().performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null)
            idle(60)
            capture("forget-confirm")
        } finally {
            screen.setForeground(false)
            activity.finish()
        }
    }

    private fun states(): List<Pair<String, SpotState>> {
        val two = SpotFixtures.twoHosts
        return listOf(
            "connected" to two,
            "one-offline" to SpotFixtures.oneHostOffline,
            "no-cache" to two.copy(
                hosts = two.hosts.mapIndexed { i, h ->
                    if (i == 1) h.copy(link = HostLink.Offline, bots = emptyList(), rosterReady = false) else h
                },
            ),
            "all-offline" to two.copy(hosts = two.hosts.map { it.copy(link = HostLink.Offline) }),
            "empty" to two.copy(hosts = two.hosts.map { it.copy(bots = emptyList()) }),
            "long-names" to SpotFixtures.oddities,
            "four-hosts" to two.copy(
                hosts = two.hosts + (1..2).map { n ->
                    SpotFixtures.host(SpotFixtures.mine.copy(id = HostId("extra-$n"), name = "更多的測試電腦 $n"), emptyList())
                },
            ),
        )
    }
}
