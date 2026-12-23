package dev.codyncspot.roster

import dev.codyncspot.data.RosterResult
import dev.codyncspot.model.AvatarColor
import dev.codyncspot.model.AvatarShape
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RosterMappingTest {
    private fun RosterImpl.event(raw: String) = apply(Json.parseToJsonElement(raw).jsonObject)
    private fun roster(id: String = "fixture") = RosterImpl(HostId(id)).also {
        assertEquals(
            RosterResult.Ready(emptyList<dev.codyncspot.model.BotSummary>()),
            it.event("""{"type":"hello","rev":0,"catchUp":0}"""),
        )
    }

    @Test
    fun mapsEveryFieldAndUpdatesDeletesFiltersWithoutCrossHostEffects() {
        val a = roster("a")
        val b = roster("b")
        val raw = """{"type":"bot",
    "rev":1,
    "bot":{"id":"x",
    "name":"Group",
    "outside":{"status":"needsInput"},
    "status":"error",
    "dot":"failed",
    "avatarShape":"hex",
    "avatarColor":"red",
    "kind":"group",
    "members":["y",
    "z"],
    "lead":true,
    "pinned":true,
    "position":7}}"""
        val bot = (a.event(raw) as RosterResult.Ready).bots.single()
        assertEquals(HostId("a"), bot.key.host)
        assertEquals("x", bot.key.botId)
        assertEquals("Group", bot.name)
        assertEquals(BotStatus.NEEDS_YOU, bot.status)
        assertEquals(BotDot.FAILED, bot.dot)
        assertEquals(AvatarShape.HEX, bot.shape)
        assertEquals(AvatarColor.RED, bot.color)
        assertTrue(bot.isGroup)
        assertEquals(listOf("y", "z"), bot.members)
        assertTrue(bot.lead)
        assertTrue(bot.pinned)
        assertEquals(7, bot.position)
        b.event(raw)
        for (filter in listOf("\"hidden\":true", "\"kind\":\"plain\"", "\"deleted\":true")) {
            a.event(raw)
            assertTrue(
                (a.event("""{"type":"bot","rev":2,"bot":{"id":"x",$filter}}""") as RosterResult.Ready).bots.isEmpty(),
            )
            assertEquals(1, (b.event("""{"type":"entry","rev":2}""") as RosterResult.Ready).bots.size)
        }
        val updated = (
            b.event(
                """{"type":"bot","rev":3,"bot":{"id":"x","name":"Updated"}}""",
            ) as RosterResult.Ready
            ).bots.single()
        assertEquals("Updated", updated.name)
        assertFalse(updated.isGroup)
        assertTrue(updated.members.isEmpty())
        a.reset()
        assertEquals(3L, b.rev)
    }

    @Test
    fun mappingUsesContractDefaultsAndOldStatusNames() {
        val r = roster()
        for ((wire, status) in listOf(
            "idle" to BotStatus.IDLE,
            "working" to BotStatus.WORKING,
            "needsInput" to BotStatus.NEEDS_YOU,
            "error" to BotStatus.FAILED,
            "future" to BotStatus.OTHER,
        )) {
            val bot = (
                r.event(
                    """{"type":"bot",
    "rev":1,
    "bot":{"id":"x",
    "name":"X",
    "status":"$wire",
    "dot":"future",
    "unread":4,
    "avatarShape":"future",
    "avatarColor":"future"}}""",
                ) as RosterResult.Ready
                ).bots.single()
            assertEquals(status, bot.status)
            assertEquals(null, bot.dot)
            assertEquals(AvatarShape.BLOB, bot.shape)
            assertEquals(AvatarColor.BLUE, bot.color)
        }
        for ((unread, waiting, dot) in listOf(
            Triple(0, 0, null),
            Triple(1, 0, BotDot.UNREAD),
            Triple(2, 1, BotDot.NEEDS_YOU),
        )) {
            val bot = (
                r.event(
                    """{"type":"bot","rev":2,"bot":{"id":"x","name":"X","unread":$unread,"waiting":$waiting}}""",
                ) as RosterResult.Ready
                ).bots.single()
            assertEquals(dot, bot.dot)
        }
    }

    @Test
    fun legacyCatchUpUsesRevisionAndMalformedRowsStillCount() {
        var errors = 0
        val r = RosterImpl(HostId("fixture")) { errors++ }
        assertEquals(RosterResult.Loading, r.event("""{"type":"hello","rev":4}"""))
        assertEquals(RosterResult.Loading, r.event("""{"type":"entry","rev":3}"""))
        assertTrue(r.event("""{"type":"entry","rev":4}""") is RosterResult.Ready)
        r.reset()
        r.event("""{"type":"hello","rev":10,"catchUp":2}""")
        assertEquals(RosterResult.Loading, r.event("""{"type":"bot","rev":1,"bot":{"id":"broken","name":[]}}"""))
        assertTrue(r.event("""{"type":"unknown"}""") is RosterResult.Ready)
        assertEquals(1, errors)
        assertEquals(10L, r.rev)
    }

    /** Shapes as codync-host v2.64.3 sends them (`host/src/hub/sync.rs` `bot_json`); see skill codync-protocol. */
    @Test
    fun conversationsBetweenBotsAreNotListedButGroupsAre() {
        val r = roster()
        r.event(row("a", "Ann"))
        r.event(row("b", "Ben"))
        r.event(row("two", "Pair", """"kind":"group","members":["a","b"]"""))
        r.event(row("null", "Crew", """"kind":"group","members":["a","b"],"conversation":null"""))
        r.event(row("local", "Ann ⇄ Ben", """"kind":"group","members":["a","b"],"conversation":{}"""))
        val listed = r.event(
            row(
                "away",
                "Ann ⇄ Cat",
                """"kind":"group","members":["a"],"conversation":{"peer":{"id":"c@far","name":"Cat"}}""",
            ),
        ).ids()
        assertEquals("the user's own group of the same two bots stays", setOf("a", "b", "two", "null"), listed)
    }

    @Test
    fun aNameThatLooksLikeAConversationIsStillListed() {
        val listed = roster().event(row("g", "Ann ⇄ Ben", """"kind":"group","members":["a","b"]""")).ids()
        assertEquals(setOf("g"), listed)
    }

    @Test
    fun aRowThatBecomesAConversationLeavesTheList() {
        val r = roster()
        assertEquals(setOf("g"), r.event(row("g", "G", """"kind":"group","members":["a","b"]""")).ids())
        val gone = r.event(row("g", "G", """"kind":"group","members":["a","b"],"conversation":{}"""))
        assertEquals(emptySet<String>(), gone.ids())
    }

    @Test
    fun onlyKnownKindsAreListed() {
        val r = roster()
        r.event(row("agent", "A", """"kind":"agent""""))
        r.event(row("none", "B"))
        r.event(row("group", "C", """"kind":"group","members":[]"""))
        assertEquals(setOf("agent", "none", "group"), r.event(row("new", "D", """"kind":"future"""")).ids())
    }

    @Test
    fun aConversationStillCountsForTheCatchUpAndRevision() {
        val r = RosterImpl(HostId("fixture"))
        r.event("""{"type":"hello","rev":9,"catchUp":2}""")
        assertEquals(RosterResult.Loading, r.event(row("a", "Ann")))
        val ready = r.event(row("c", "Ann ⇄ Ben", """"kind":"group","members":["a","b"],"conversation":{}"""))
        assertEquals(setOf("a"), ready.ids())
        assertEquals(9L, r.rev)
    }

    private fun row(id: String, name: String, more: String = "") =
        """{"type":"bot","rev":1,"bot":{"id":"$id","name":"$name"${if (more.isEmpty()) "" else ",$more"}}}"""

    private fun RosterResult.ids() = (this as RosterResult.Ready).bots.map { it.key.botId }.toSet()
}
