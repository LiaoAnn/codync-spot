package dev.codyncspot.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotStateTest {
    private val mine = HostRef(HostId("c-mine"), "我的電腦", "laptop")
    private val work = HostRef(HostId("c-work"), "公司電腦", null)

    private fun bot(
        host: HostRef,
        id: String,
        name: String = id,
        pinned: Boolean = false,
        position: Int = 0,
    ) = BotSummary(
        key = BotKey(host.id, id),
        name = name,
        status = BotStatus.IDLE,
        dot = null,
        shape = AvatarShape.BLOB,
        color = AvatarColor.BLUE,
        isGroup = false,
        members = emptyList(),
        lead = false,
        pinned = pinned,
        position = position,
    )

    private fun host(
        ref: HostRef,
        bots: List<BotSummary>,
    ) = HostSnapshot(ref, HostLink.Connected, bots, rosterReady = true, lastSeenMillis = 1L)

    @Test
    fun noHostsIsUnpaired() {
        assertTrue(SpotState(emptyList(), PairingState.Idle).isUnpaired)
        assertFalse(SpotState(listOf(host(mine, emptyList())), PairingState.Idle).isUnpaired)
    }

    @Test
    fun botsGoInHostOrderThenPinnedThenPositionThenName() {
        val state =
            SpotState(
                listOf(
                    host(
                        mine,
                        listOf(
                            bot(mine, "b", position = 2),
                            bot(mine, "a", position = 2),
                            bot(mine, "p", pinned = true, position = 9),
                            bot(mine, "z", position = 1),
                        ),
                    ),
                    host(work, listOf(bot(work, "w2", position = 1), bot(work, "w1", position = 0))),
                ),
                PairingState.Idle,
            )
        assertEquals(listOf("p", "z", "a", "b", "w1", "w2"), state.botsInOrder().map { it.key.botId })
    }

    @Test
    fun theSameBotIdOnTwoHostsStaysTwoBots() {
        val state =
            SpotState(listOf(host(mine, listOf(bot(mine, "x"))), host(work, listOf(bot(work, "x")))), PairingState.Idle)
        val keys = state.botsInOrder().map { it.key }
        assertEquals(listOf(BotKey(mine.id, "x"), BotKey(work.id, "x")), keys)
        assertEquals(1, state.indexOfBot(BotKey(work.id, "x")))
        assertEquals(-1, state.indexOfBot(BotKey(work.id, "missing")))
    }

    @Test
    fun overviewPagesHoldFourBotsOfOneHostEach() {
        fun pagesFor(count: Int) =
            SpotState(
                listOf(host(mine, (1..count).map { bot(mine, "b$it", position = it) })),
                PairingState.Idle,
            ).overviewPages()

        assertEquals(listOf(0), pagesFor(0).map { it.bots.size })
        assertEquals(listOf(1), pagesFor(1).map { it.bots.size })
        assertEquals(listOf(4), pagesFor(4).map { it.bots.size })
        assertEquals(listOf(4, 1), pagesFor(5).map { it.bots.size })
        assertEquals(listOf(4, 4, 1), pagesFor(9).map { it.bots.size })
        val nine = pagesFor(9)
        assertEquals(listOf(0, 1, 2), nine.map { it.pageInHost })
        assertTrue(nine.all { it.pagesInHost == 3 })
    }

    @Test
    fun twoHostsNeverShareAPageAndAnEmptyHostStillGetsOne() {
        val state =
            SpotState(
                listOf(host(mine, (1..5).map { bot(mine, "m$it", position = it) }), host(work, emptyList())),
                PairingState.Idle,
            )
        val pages = state.overviewPages()
        assertEquals(listOf(mine.id, mine.id, work.id), pages.map { it.host.host.id })
        pages.forEach { page -> assertTrue(page.bots.all { it.key.host == page.host.host.id }) }
        assertEquals(0, pages[2].bots.size)
        assertEquals(1, pages[2].pagesInHost)
    }

    @Test
    fun aBotFindsItsOverviewPageAndBack() {
        val state =
            SpotState(
                listOf(host(mine, (1..5).map { bot(mine, "m$it", position = it) }), host(work, listOf(bot(work, "w")))),
                PairingState.Idle,
            )
        val pages = state.overviewPages()
        state.botsInOrder().forEach { bot ->
            val page = state.pageIndexOf(bot.key)
            assertTrue(pages[page].bots.contains(bot))
        }
        assertEquals(1, state.pageIndexOf(BotKey(mine.id, "m5")))
        assertEquals(2, state.pageIndexOf(BotKey(work.id, "w")))
        assertEquals(-1, state.pageIndexOf(BotKey(work.id, "gone")))
    }
}
