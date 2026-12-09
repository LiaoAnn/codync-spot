package dev.codyncspot.ui.selection

import dev.codyncspot.model.AvatarColor
import dev.codyncspot.model.AvatarShape
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostRef
import dev.codyncspot.model.HostSelectorState
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import org.junit.Assert.assertEquals
import org.junit.Test

class MixedHostPriorityTest {
    @Test
    fun priorityCrossesHostBoundariesWhileMenuKeepsPairingOrder() {
        val a = HostId("a")
        val b = HostId("b")
        fun bot(id: HostId, name: String, status: BotStatus) =
            BotSummary(
                BotKey(id, name), name, status, null, AvatarShape.BLOB, AvatarColor.BLUE,
                false, emptyList(), false, false, 0,
            )
        fun host(id: HostId, bots: List<BotSummary>) =
            HostSnapshot(HostRef(id, "duplicate", null), HostLink.Connected, bots, true, null)
        val hosts = listOf(
            host(a, listOf(bot(a, "idle", BotStatus.IDLE), bot(a, "failed", BotStatus.FAILED))),
            host(b, listOf(bot(b, "needs", BotStatus.NEEDS_YOU), bot(b, "working", BotStatus.WORKING))),
        )
        val projection = projectOverview(SpotState(hosts, PairingState.Idle))
        assertEquals(1, projection.pages.size)
        assertEquals(listOf(b, a, b, a), projection.bots.map { it.key.host })
        assertEquals(listOf("needs", "failed", "working", "idle"), projection.bots.map { it.bot.name })
        val menu = HostSelectorState(HostFilter.All, hosts)
        assertEquals(listOf(a, b), menu.hosts.map { it.host.id })
        assertEquals(2, menu.health.healthy)
        assertEquals(1, menu.copy(selected = HostFilter.Single(b)).health.healthy)
        assertEquals(listOf(a, b), menu.copy(selected = HostFilter.Single(b)).hosts.map { it.host.id })
    }
}
