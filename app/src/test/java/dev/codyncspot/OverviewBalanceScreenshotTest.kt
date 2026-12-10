package dev.codyncspot

import android.view.View
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.bot.BotPageView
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

/** Before/after evidence uses the real app adapter, chrome, avatars, dots and navigation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OverviewBalanceScreenshotTest {
    @Test fun formalAppBalanceCases() {
        RuntimeEnvironment.setFontScale(1f)
        val metrics = mutableListOf<String>()
        for (case in listOf("all-first", "all-last", "single", "two-bots", "bot", "numeric")) {
            val source: SpotState = if (case == "two-bots") {
                SpotFixtures.twoHosts.copy(hosts = listOf(SpotFixtures.host(SpotFixtures.work, SpotFixtures.workBots)))
            } else if (case == "numeric") {
                val bots = (0 until 36).map { i ->
                    SpotFixtures.bot(SpotFixtures.mine, "many-$i", "Bot $i", position = i)
                }
                SpotFixtures.twoHosts.copy(hosts = listOf(SpotFixtures.host(SpotFixtures.mine, bots)))
            } else {
                SpotFixtures.twoHosts
            }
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
                if (case == "single") {
                    screen.requestSelector()
                    screen.selector.onSelected(HostFilter.Single(SpotFixtures.mine.id))
                }
                if (case == "all-last") screen.showOverviewPage(1)
                if (case == "bot") screen.openBot(SpotFixtures.workBots.first().key)
                idle(300)
                screen.setForeground(false)
                idle(60)
                RoundShot.capture(screen, "balance-normal-$case")
                if (case == "bot") {
                    val page = screen.botPager.pageAt(screen.botPager.currentIndex)!!.view as BotPageView
                    metrics += "$case headerSp=${page.hostView.textSize} avatar=${page.characterSize} " +
                        "box=${rect(page.avatar.view)} name=${rect(page.nameView)}"
                    assertEquals("Code Review", page.nameView.text.toString())
                } else {
                    val page = screen.overviewPager.pageAt(screen.overviewPager.currentIndex)!!.view as OverviewPageView
                    metrics += "$case headerSp=${page.headerName.textSize} header=${rect(page.headerName)} " +
                        "indicator=${rect(screen.indicator)}"
                    metrics += page.cells.map { cell ->
                        "${cell.name.text}: avatar=${rect(cell.avatarView)} name=${rect(cell.name)} " +
                            "dot=${rect(cell.dotView)} ellipsis=${cell.name.layout.getEllipsisCount(0)}"
                    }
                }
            } finally {
                activity.finish()
            }
        }
        File("/tmp/overview-balance-metrics.txt").writeText(metrics.joinToString("\n"))
    }

    private fun rect(view: View): String {
        val xy = IntArray(2).also { view.getLocationOnScreen(it) }
        return "${xy[0]},${xy[1]}..${xy[0] + view.width},${xy[1] + view.height}"
    }
}
