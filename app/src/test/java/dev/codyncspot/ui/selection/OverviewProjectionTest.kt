package dev.codyncspot.ui.selection

import dev.codyncspot.model.AvatarColor
import dev.codyncspot.model.AvatarShape
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostRef
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.OverviewGridPage
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.model.UpdateSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverviewProjectionTest {
    private val a = HostId("a")
    private val b = HostId("b")

    private fun bot(
        host: HostId,
        id: String,
        status: BotStatus = BotStatus.IDLE,
        dot: BotDot? = null,
    ) = BotSummary(
        BotKey(host, id), id, status, dot, AvatarShape.BLOB, AvatarColor.BLUE,
        false, emptyList(), false, false, 0,
    )

    private fun host(
        id: HostId,
        bots: List<BotSummary> = emptyList(),
        link: HostLink = HostLink.Connected,
        ready: Boolean = true,
    ) = HostSnapshot(HostRef(id, "same name", null), link, bots, ready, 1L)

    private fun state(vararg hosts: HostSnapshot) = SpotState(hosts.toList(), PairingState.Idle)

    @Test
    fun countsAndSlotsNeverLoseOrDuplicateBots() {
        listOf(0, 1, 2, 3, 4, 5, 6, 8, 9).forEach { count ->
            val input = (0 until count).map { bot(a, "bot$it") }
            val result = projectOverview(state(host(a, input)))
            assertEquals("count=$count", maxOf(1, (count + 3) / 4), result.pages.size)
            assertTrue(result.pages.all { it.slots.size == 4 })
            val flattened = result.pages.flatMap { it.slots }.filterNotNull()
            assertEquals(input.map { it.key }.toSet(), flattened.map { it.key }.toSet())
            assertEquals(count, flattened.size)
            assertEquals(result.bots, flattened)
            assertTrue(result.pages.flatMap { it.slots }.drop(count).all { it == null })
        }
        assertTrue(projectOverview(state()).pages.isEmpty())
    }

    @Test
    fun allMixesHostsAndSingleUsesSameOrdering() {
        val input = state(host(a, (1..5).map { bot(a, "a$it") }), host(b, listOf(bot(b, "b1"))))
        val all = projectOverview(input)
        assertEquals(listOf(4, 2), all.pages.map { page -> page.slots.count { it != null } })
        assertEquals(2, projectOverview(input, HostFilter.Single(a)).pages.size)
        assertEquals(1, projectOverview(input, HostFilter.Single(b)).pages.size)
        assertEquals(all.bots.filter { it.key.host == a }, projectOverview(input, HostFilter.Single(a)).bots)
        val pair = projectOverview(state(host(a, listOf(bot(a, "same"))), host(b, listOf(bot(b, "same")))))
        assertEquals(1, pair.pages.size)
        assertEquals(listOf(BotKey(a, "same"), BotKey(b, "same")), pair.bots.map { it.key })
    }

    @Test
    fun statusAndDotUseHighestPriorityWithoutRewritingDot() {
        val bots = listOf(
            bot(a, "other", BotStatus.OTHER),
            bot(a, "idle", dot = BotDot.UNREAD),
            bot(a, "working", BotStatus.WORKING),
            bot(a, "failed", BotStatus.FAILED),
            bot(a, "dotFailed", BotStatus.IDLE, BotDot.FAILED),
            bot(a, "needs", BotStatus.NEEDS_YOU, BotDot.FAILED),
            bot(a, "dotNeeds", BotStatus.FAILED, BotDot.NEEDS_YOU),
        )
        val result = projectOverview(state(host(a, bots))).bots
        assertEquals(
            listOf("dotNeeds", "needs", "dotFailed", "failed", "working", "idle", "other"),
            result.map { it.key.botId },
        )
        assertEquals(bots.associate { it.key to it.dot }, result.associate { it.key to it.bot.dot })
    }

    @Test
    fun tiesUsePinnedThenPairingOrderThenLocalPositionNameAndKey() {
        val input = state(
            host(
                b,
                listOf(
                    bot(b, "z").copy(position = 2),
                    bot(b, "n2").copy(name = "n", position = 1),
                    bot(b, "n1").copy(name = "n", position = 1),
                    bot(b, "early").copy(position = 0),
                ),
            ),
            host(
                a,
                listOf(
                    bot(a, "firstPosition").copy(position = -10),
                    bot(a, "pinned").copy(pinned = true, position = 99),
                ),
            ),
        )
        assertEquals(
            listOf("pinned", "early", "n1", "n2", "z", "firstPosition"),
            projectOverview(input).bots.map { it.key.botId },
        )
    }

    @Test
    fun staleAndPartialFollowFreshAndRecoveryReorders() {
        val fresh = host(a, listOf(bot(a, "idle")))
        val old = host(b, listOf(bot(b, "urgent", BotStatus.NEEDS_YOU)), HostLink.Offline)
        listOf(old, old.copy(link = HostLink.Connected, rosterReady = false)).forEach { stale ->
            val result = projectOverview(state(stale, fresh))
            assertEquals(listOf("idle", "urgent"), result.bots.map { it.key.botId })
            assertTrue(result.bots.first().isFresh)
            assertFalse(result.bots.last().isFresh)
        }
        val recovered = projectOverview(state(old.copy(link = HostLink.Connected), fresh))
        assertEquals(listOf("urgent", "idle"), recovered.bots.map { it.key.botId })
        assertTrue(recovered.bots.all { it.isFresh })
    }

    @Test
    fun healthIncludesEmptyHostsWithoutInventingHostPages() {
        val input = state(
            host(a, listOf(bot(a, "ok"))),
            host(b, link = HostLink.Offline),
            host(HostId("pair"), link = HostLink.NeedsPairing(PairingLoss.REVOKED)),
            host(HostId("update"), link = HostLink.UpdateNeeded(UpdateSide.HOST)),
            host(HostId("connecting"), link = HostLink.Connecting, ready = false),
            host(HostId("partial"), ready = false),
        )
        val result = projectOverview(input)
        assertEquals(1, result.pages.size)
        assertEquals(6, result.health.hosts.size)
        assertEquals(1, result.health.healthy)
        assertEquals(1, result.health.offline)
        assertEquals(1, result.health.needsPairing)
        assertEquals(1, result.health.updateNeeded)
        assertEquals(2, result.health.loading)
        val single = projectOverview(input, HostFilter.Single(b))
        assertEquals(1, single.health.offline)
        assertEquals(1, single.health.hosts.size)
        assertEquals(listOf(null, null, null, null), single.pages.single().slots)
    }

    @Test
    fun groupContextStaysOnItsHostWithDuplicateMemberId() {
        val memberA = bot(a, "member")
        val memberB = bot(b, "member")
        val group = bot(b, "group").copy(isGroup = true, members = listOf("member"))
        val result = projectOverview(state(host(a, listOf(memberA)), host(b, listOf(memberB, group))))
        val item = result.bots.single { it.bot.isGroup }
        assertEquals(b, item.host.host.id)
        assertEquals(memberB, item.host.bots.single { it.key.botId == item.bot.members.single() })
    }

    @Test
    fun normalizationWaitsForInitializationAndRetainsOffline() {
        val saved = HostFilter.Single(b)
        assertEquals(saved, normalizeHostFilter(saved, emptyList(), initialized = false))
        assertEquals(HostFilter.All, normalizeHostFilter(saved, emptyList(), initialized = true))
        assertEquals(saved, normalizeHostFilter(saved, listOf(host(b, link = HostLink.Offline)), true))
        assertEquals(HostFilter.All, normalizeHostFilter(saved, listOf(host(a)), true))
    }

    @Test
    fun anchorUsesFirstSurvivingFullKeyAndOtherwiseClamps() {
        val bots = (1..9).map { bot(a, "a$it") }
        val old = projectOverview(state(host(a, bots)))
        val promoted = bots.map { if (it.key.botId == "a9") it.copy(status = BotStatus.NEEDS_YOU) else it }
        val next = projectOverview(state(host(a, promoted)))
        assertEquals(1, next.anchoredPageIndex(old.pages[1], 1))
        assertEquals(0, next.pageIndexOf(BotKey(a, "a9")))
        assertEquals(-1, next.pageIndexOf(BotKey(b, "a9")))
        val removed = projectOverview(state(host(a, bots.take(1))))
        assertEquals(0, removed.anchoredPageIndex(old.pages[2], 2))
        assertEquals(-1, projectOverview(state()).anchoredPageIndex(old.pages[0], 0))
        val missingFirst =
            old.pages[0].copy(
                slots = listOf(old.bots.first().copy(bot = bot(b, "gone")), old.bots.last(), null, null),
            )
        assertEquals(2, old.anchoredPageIndex(missingFirst, 0))
        assertEquals(0, old.anchoredPageIndex(null, -2))
    }

    @Test(expected = IllegalArgumentException::class)
    fun gridRejectsVariableSlotCount() {
        OverviewGridPage(HostFilter.All, emptyList())
    }
}
