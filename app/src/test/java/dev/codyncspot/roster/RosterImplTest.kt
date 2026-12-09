package dev.codyncspot.roster

import dev.codyncspot.data.RosterResult
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.HostId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RosterImplTest {
    private fun RosterImpl.event(raw: String) = apply(Json.parseToJsonElement(raw).jsonObject)

    @Test
    fun catchUpCountsIconsAndResyncClearsRevision() {
        val roster = RosterImpl(HostId("fixture"))
        assertEquals(RosterResult.Loading, roster.event("""{"type":"hello","rev":50,"catchUp":2}"""))
        assertEquals(RosterResult.Loading, roster.event("""{"type":"entry","rev":2}"""))
        assertTrue(roster.event("""{"type":"icons"}""") is RosterResult.Ready)
        assertEquals(50L, roster.rev)
        assertEquals(RosterResult.ResyncRequested, roster.event("""{"type":"resync"}"""))
        assertEquals(0L, roster.rev)
        assertEquals(RosterResult.Loading, roster.event("""{"type":"entry","rev":60}"""))
    }

    @Test
    fun malformedBotDoesNotDestroyRosterAndLegacyDotWorks() {
        var malformed = 0
        val roster = RosterImpl(HostId("fixture")) { malformed++ }
        roster.event("""{"type":"hello","rev":0,"catchUp":0}""")
        roster.event("""{"type":"bot","rev":1,"bot":{"id":"a","name":"A","unread":1}}""")
        val result = roster.event("""{"type":"bot","rev":2,"bot":{"id":[]}}""") as RosterResult.Ready
        assertEquals(1, malformed)
        assertEquals(BotDot.UNREAD, result.bots.single().dot)
    }
}
