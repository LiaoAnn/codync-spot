package dev.codyncspot.fake

import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fixtures every screenshot test shares: they must keep covering what #12 lists. */
class SpotFixturesTest {
    @Test
    fun twoHostsHoldSevenBotsWithEveryStatusAndDot() {
        val state = SpotFixtures.twoHosts
        assertEquals(listOf("我的電腦", "公司電腦"), state.hosts.map { it.host.name })
        assertEquals(listOf(5, 2), state.hosts.map { it.bots.size })
        val bots = state.botsInOrder()
        assertTrue(
            bots.map {
                it.status
            }.containsAll(listOf(BotStatus.IDLE, BotStatus.WORKING, BotStatus.NEEDS_YOU, BotStatus.FAILED)),
        )
        assertTrue(bots.mapNotNull { it.dot }.containsAll(BotDot.entries))
        assertEquals(bots.size, bots.map { it.shape to it.color }.toSet().size)
        assertTrue(state.hosts.all { it.link == HostLink.Connected })
    }

    @Test
    fun theOtherStatesAreThere() {
        assertEquals(1, SpotFixtures.oneBot.botsInOrder().size)
        assertEquals(0, SpotFixtures.noBots.botsInOrder().size)
        assertTrue(SpotFixtures.unpaired.isUnpaired)
        assertEquals(listOf(HostLink.Connected, HostLink.Offline), SpotFixtures.oneHostOffline.hosts.map { it.link })
        assertTrue(SpotFixtures.allOffline.hosts.all { it.link == HostLink.Offline && it.bots.isNotEmpty() })
        assertTrue(SpotFixtures.needsPairingAndUpdate.hosts.any { it.link is HostLink.NeedsPairing })
        assertTrue(SpotFixtures.needsPairingAndUpdate.hosts.any { it.link is HostLink.UpdateNeeded })
        assertTrue(SpotFixtures.connecting.hosts.all { it.link == HostLink.Connecting && !it.rosterReady })
    }

    @Test
    fun longNamesGroupsAndUnknownValuesAreCovered() {
        val bots = SpotFixtures.oddities.botsInOrder()
        assertTrue(SpotFixtures.oddities.hosts.any { it.host.name.length >= 20 })
        assertTrue(bots.any { it.name.length >= 20 })
        assertTrue(bots.any { it.isGroup && it.members.size >= 2 })
        assertTrue(bots.any { it.status == BotStatus.OTHER })
    }

    @Test
    fun everyPairingStateHasAFixture() {
        val kinds = SpotFixtures.pairingStates.map { it::class }.toSet()
        assertTrue(kinds.contains(PairingState.Idle::class))
        assertTrue(kinds.contains(PairingState.WaitingForLink::class))
        assertTrue(kinds.contains(PairingState.Contacting::class))
        assertTrue(kinds.contains(PairingState.AwaitingApproval::class))
        assertTrue(kinds.contains(PairingState.Paired::class))
        assertTrue(kinds.contains(PairingState.Failed::class))
    }
}
