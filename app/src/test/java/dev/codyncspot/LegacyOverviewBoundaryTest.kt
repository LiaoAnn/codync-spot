package dev.codyncspot

import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.OverviewPage
import dev.codyncspot.ui.overview.OverviewPageView
import dev.codyncspot.ui.shell.ShellOverviewPage
import dev.codyncspot.ui.shell.host
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LegacyOverviewBoundaryTest {
    @Test fun assembledProductionPagesUseMixedAndRejectLegacyDispatch() {
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(SpotFixtures.twoHosts)
        val screen = presentation.screen
        val activity = host(screen)
        try {
            screen.selection.projection.pages.forEachIndexed { index, grid ->
                screen.showOverviewPage(index)
                val adapter = screen.overviewPager.pageAt(index) as ShellOverviewPage
                val view = adapter.view as OverviewPageView
                assertEquals(grid.slots.filterNotNull().map { it.bot.key }, view.cells.map { it.boundKey })
                val before = view.cells.map { it.name.text.toString() }
                val legacy = SpotFixtures.twoHosts.overviewPages().first()
                assertThrows(UnsupportedOperationException::class.java) { adapter.bind(legacy) }
                assertEquals(before, view.cells.map { it.name.text.toString() })
            }
        } finally {
            screen.setForeground(false)
            activity.finish()
        }
    }

    @Test fun unimplementedMixedBindingThrowsWithoutInvokingLegacyOverride() {
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(SpotFixtures.twoHosts)
        val activity = host(presentation.screen)
        try {
            val production = presentation.screen.overviewPager.pageAt(0) as ShellOverviewPage
            var legacyCalls = 0
            val legacyOnly = object : ShellOverviewPage by production {
                override fun bind(page: OverviewPage) { legacyCalls++ }
                override fun bind(
                    page: dev.codyncspot.model.OverviewGridPage,
                    health: dev.codyncspot.model.HostHealthSummary,
                ) = super<ShellOverviewPage>.bind(page, health)
            }
            val projection = presentation.screen.selection.projection
            assertThrows(UnsupportedOperationException::class.java) {
                legacyOnly.bind(projection.pages.first(), projection.health)
            }
            assertEquals(0, legacyCalls)
        } finally {
            presentation.screen.setForeground(false)
            activity.finish()
        }
    }
}
