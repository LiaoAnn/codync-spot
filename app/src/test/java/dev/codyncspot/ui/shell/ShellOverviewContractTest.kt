package dev.codyncspot.ui.shell

import android.app.Application
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostHealthSummary
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostRef
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.OverviewGridPage
import dev.codyncspot.model.OverviewPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, manifest = Config.NONE)
class ShellOverviewContractTest {
    private val host = HostSnapshot(
        HostRef(HostId("offline"), "Offline computer", null),
        HostLink.Offline,
        emptyList(),
        false,
        null,
    )
    private val health = HostHealthSummary(listOf(host))
    private val grid = OverviewGridPage(HostFilter.All, List(4) { null })

    private class LegacyPage : RecordingPage(RuntimeEnvironment.getApplication()), ShellOverviewPage {
        var page: OverviewPage? = null
        override var onBotTapped: (dev.codyncspot.model.BotKey) -> Unit = {}
        override var onHostLongPressed: (HostId) -> Unit = {}
        override fun bind(page: OverviewPage) { this.page = page }
        override fun setHostAccessibilityAction(label: CharSequence, action: (() -> Unit)?) = Unit
    }

    private fun legacy() = LegacyPage()

    @Test
    fun oldAdaptersKeepTheirExistingBindAndHostActions() {
        val page = legacy()
        val old = OverviewPage(host, emptyList(), 0, 1)
        var requested: HostId? = null
        page.bind(old)
        page.onHostLongPressed = { requested = it }
        page.onHostLongPressed(host.host.id)
        assertSame(old, page.page)
        assertEquals(host.host.id, requested)
    }

    @Test
    fun oldAdaptersRejectMixedGridInsteadOfSilentlyDrawingAHostPage() {
        val page: ShellOverviewPage = legacy()
        assertThrows(UnsupportedOperationException::class.java) { page.bind(grid, health) }
    }

    @Test
    fun oldAdaptersRejectSelectorWiringInsteadOfDroppingCallback() {
        val page: ShellOverviewPage = legacy()
        assertThrows(UnsupportedOperationException::class.java) {
            page.onHostSelectorRequested = {}
        }
        assertThrows(UnsupportedOperationException::class.java) {
            page.onHostSelectorRequested
        }
    }

    @Test
    fun mixedAdapterReceivesScopeHealthAndStableSelectorFocusWithoutLegacyBind() {
        val old = legacy()
        var boundGrid: OverviewGridPage? = null
        var boundHealth: HostHealthSummary? = null
        val page = object : ShellOverviewPage by old {
            override var onHostSelectorRequested: (HostId?) -> Unit = {}

            override fun bind(page: OverviewGridPage, health: HostHealthSummary) {
                boundGrid = page
                boundHealth = health
            }
        }
        val single = grid.copy(scope = HostFilter.Single(host.host.id))
        page.bind(single, health)
        assertSame(single, boundGrid)
        assertSame(health, boundHealth)
        assertEquals(null, old.page)
        val requests = mutableListOf<HostId?>()
        page.onHostSelectorRequested = { requests += it }
        page.onHostSelectorRequested(null)
        page.onHostSelectorRequested(host.host.id)
        assertEquals(listOf(null, host.host.id), requests)
    }
}
