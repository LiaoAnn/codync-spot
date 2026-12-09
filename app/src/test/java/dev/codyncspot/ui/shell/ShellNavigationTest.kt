package dev.codyncspot.ui.shell

import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.ui.selection.pageIndexOf
import dev.codyncspot.ui.selection.projectOverview
import org.junit.Assert.assertEquals
import org.junit.Test

class ShellNavigationTest {
    private val projection = projectOverview(SpotFixtures.twoHosts)

    @Test fun backUsesTheLatestMixedPageRatherThanTheHostsOldPage() {
        assertEquals(2, projection.pages.size)
        for (item in projection.bots) {
            assertEquals(projection.pageIndexOf(item.key), ShellNavigation.backFrom(item.key, projection).pageIndex)
        }
    }

    @Test fun missingHostsReturnToStart() {
        val empty = projectOverview(SpotFixtures.unpaired)
        assertEquals(ShellNavigation.START, ShellNavigation.overviewAt(empty, 20))
        assertEquals(ShellNavigation.START, ShellNavigation.backFrom(projection.bots.first().key, empty))
    }

    @Test fun overviewStoresAFullKeyAnchorAndClamps() {
        val page = ShellNavigation.overviewAt(projection, 99)
        assertEquals(1, page.pageIndex)
        assertEquals(projection.pages[1].slots.first()!!.key, page.anchor)
    }
}
