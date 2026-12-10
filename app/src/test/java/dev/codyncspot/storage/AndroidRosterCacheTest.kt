package dev.codyncspot.storage

import dev.codyncspot.data.CachedRoster
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.AvatarColor
import dev.codyncspot.model.AvatarShape
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** #82: the saved rosters hold display data only, survive a round trip and never break a launch. */
class AndroidRosterCacheTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val mine = SpotFixtures.mine
    private val rosters = mapOf(
        mine.id to CachedRoster(
            listOf(
                SpotFixtures.bot(
                    mine,
                    "b1",
                    "Code Review",
                    BotStatus.NEEDS_YOU,
                    BotDot.NEEDS_YOU,
                    AvatarShape.entries.last(),
                    AvatarColor.entries.last(),
                    position = 3,
                    pinned = true,
                    lead = true,
                ),
                SpotFixtures.bot(mine, "g1", "群組", members = listOf("b1", "b2")).copy(isGroup = true),
            ),
            lastSeenMillis = SpotFixtures.NOW,
        ),
        SpotFixtures.work.id to CachedRoster(emptyList(), null),
    )

    @Test
    fun roundTripsEveryShownField() {
        val cache = AndroidRosterCache(temporary.root)
        cache.save(rosters)
        assertEquals(rosters, AndroidRosterCache(temporary.root).load())
    }

    @Test
    fun storesOnlyTheAllowlistedDisplayFields() {
        val root = Json.parseToJsonElement(RosterCacheJson.encode(rosters).toString(Charsets.UTF_8)) as JsonObject
        assertEquals(setOf("version", "hosts"), root.keys)
        val host = (root.getValue("hosts") as JsonArray)[0] as JsonObject
        assertEquals(setOf("computerId", "lastSeenMillis", "bots"), host.keys)
        val bot = (host.getValue("bots") as JsonArray)[0] as JsonObject
        assertEquals(
            setOf("id", "name", "status", "dot", "shape", "color", "group", "members", "lead", "pinned", "position"),
            bot.keys,
        )
    }

    @Test
    fun missingCorruptOrUnknownDataIsNoneAndIsDeleted() {
        assertEquals(emptyMap<HostId, CachedRoster>(), AndroidRosterCache(temporary.root).load())
        val file = File(temporary.root, "rosters.json")
        for (bad in listOf("{", "[]", """{"version":2,"hosts":[]}""", """{"version":1,"hosts":[{"computerId":1}]}""")) {
            file.writeText(bad)
            assertEquals(emptyMap<HostId, CachedRoster>(), AndroidRosterCache(temporary.root).load())
            assertFalse("unreadable data is removed", file.exists())
        }
    }

    @Test
    fun savingNothingRemovesTheFile() {
        val cache = AndroidRosterCache(temporary.root)
        cache.save(rosters)
        assertTrue(File(temporary.root, "rosters.json").exists())
        cache.save(emptyMap())
        assertFalse(File(temporary.root, "rosters.json").exists())
    }
}
