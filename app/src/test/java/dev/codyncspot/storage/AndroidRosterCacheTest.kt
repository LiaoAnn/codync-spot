package dev.codyncspot.storage

import dev.codyncspot.data.CachedRoster
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.AvatarColor
import dev.codyncspot.model.AvatarShape
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostId
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** #82: the saved rosters hold display data only, survive a round trip and never break a launch. */
// Robolectric: the format uses the platform's org.json.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], manifest = Config.NONE)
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
        val root = JSONObject(RosterCacheJson.encode(rosters).toString(Charsets.UTF_8))
        assertEquals(setOf("version", "hosts"), root.keys().asSequence().toSet())
        val host = root.getJSONArray("hosts").getJSONObject(0)
        assertEquals(setOf("computerId", "lastSeenMillis", "bots"), host.keys().asSequence().toSet())
        val bot = host.getJSONArray("bots").getJSONObject(0)
        assertEquals(
            setOf("id", "name", "status", "dot", "shape", "color", "group", "members", "lead", "pinned", "position"),
            bot.keys().asSequence().toSet(),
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
