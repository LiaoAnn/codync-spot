package dev.codyncspot

import android.view.View
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.SpotState
import dev.codyncspot.model.UpdateSide
import dev.codyncspot.ui.bot.BotPageView
import dev.codyncspot.ui.hostselector.HostSelectorView
import dev.codyncspot.ui.overview.OverviewPageView
import dev.codyncspot.ui.shell.TransientHostFilterStore
import dev.codyncspot.ui.shell.host
import dev.codyncspot.ui.shell.idle
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Actual production app composition, never the former test-only collapsed-notice study. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompactHealthScreenshotTest {
    @Test fun allAndSingleNormalOfflineMenuAndBotOffline() {
        RuntimeEnvironment.setFontScale(1f)
        val metrics = mutableListOf<String>()
        for (case in listOf(
            "all-normal", "all-offline", "all-menu", "single-normal", "single-offline", "single-menu",
            "bot-normal", "bot-offline", "pairing-menu", "update-menu",
            "all-pairing-menu", "single-pairing-menu", "all-ready-menu", "single-ready-menu",
        )) {
            val link = when {
                case.contains("ready") -> HostLink.Connected
                case.contains("pairing") -> HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED)
                case.startsWith("update") -> HostLink.UpdateNeeded(UpdateSide.HOST)
                case.endsWith("offline") || case.endsWith("menu") -> HostLink.Offline
                else -> HostLink.Connected
            }
            val source = source(link)
            val app = SpotPresentation(
                RuntimeEnvironment.getApplication(),
                Clock { SpotFixtures.NOW },
                TransientHostFilterStore(),
            )
            app.bind(source)
            val screen = app.screen
            val activity = host(screen)
            try {
                screen.applyBurnIn(0, 0)
                if (case.startsWith("single")) {
                    screen.requestSelector()
                    screen.selector.onSelected(HostFilter.Single(SpotFixtures.work.id))
                }
                if (case.startsWith("bot")) screen.openBot(SpotFixtures.workBots.first().key)
                idle(300)
                if (case.endsWith("menu")) {
                    val page = screen.overviewPager.pageAt(screen.overviewPager.currentIndex)!!.view as OverviewPageView
                    page.header.performClick()
                    idle(300)
                }
                // Freeze the local fade without dismissing the real shell's open menu.
                screen.selector.setAnimating(false)
                idle(60)
                RoundShot.capture(screen, "compact-normal-$case")
                recordCase(screen, case, metrics)
            } finally {
                screen.setForeground(false)
                activity.finish()
            }
        }
        File("/tmp/compact-health-metrics.txt").writeText(metrics.joinToString("\n"))
    }

    private fun recordCase(
        screen: dev.codyncspot.ui.shell.SpotScreenView,
        case: String,
        metrics: MutableList<String>,
    ) {
        if (case.startsWith("bot")) {
            val page = screen.botPager.pageAt(screen.botPager.currentIndex)!!.view as BotPageView
            metrics += "$case character=${page.characterSize} top=${page.avatar.view.top}"
        } else {
            val page = screen.overviewPager.pageAt(screen.overviewPager.currentIndex)!!.view as OverviewPageView
            metrics += "$case headerBottom=${page.headerName.bottom} " +
                "grid=${page.cells.map { it.top to it.avatarView.width }} " +
                "nameBottom=${page.cells.maxOf { it.top + it.name.bottom }}"
            val review = page.cells.firstOrNull { it.name.text.toString() == "Code Review" }
            metrics += "$case reviewEllipsis=${review?.name?.layout?.getEllipsisCount(0)}"
            assertEquals(4, page.cells.size)
            if (case.endsWith("menu")) {
                assertEquals(true, screen.selectorOpen)
                assertEquals(View.VISIBLE, (screen.selector as HostSelectorView).visibility)
            }
        }
    }

    private fun source(link: HostLink): SpotState {
        val mine = SpotFixtures.mineBots.take(2).map { it.copy(status = BotStatus.IDLE, dot = null) }
        val work = SpotFixtures.workBots.map { it.copy(status = BotStatus.IDLE) } + (0..2).map { i ->
            SpotFixtures.mineBots[i].copy(
                key = BotKey(SpotFixtures.work.id, "extra-$i"),
                name = listOf("資料整理", "紀錄", "排程")[i],
                status = BotStatus.IDLE,
                dot = null,
                position = i + 2,
                lead = false,
            )
        }
        return SpotFixtures.twoHosts.copy(
            hosts = listOf(
                SpotFixtures.host(SpotFixtures.mine, mine),
                SpotFixtures.host(SpotFixtures.work, work, link, lastSeenMillis = SpotFixtures.NOW - 600_000),
            ),
        )
    }
}
