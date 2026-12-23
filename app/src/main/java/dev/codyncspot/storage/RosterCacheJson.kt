package dev.codyncspot.storage

import dev.codyncspot.data.CachedRoster
import dev.codyncspot.model.AvatarColor
import dev.codyncspot.model.AvatarShape
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostId
import org.json.JSONArray
import org.json.JSONObject

/**
 * The saved rosters' file format (#82). An explicit allowlist of what the screens draw: per computer its id and when it
 * was last heard from; per bot its id, name, status, dot, shape, colour, group members, lead, pinned and position.
 * Nothing else of the host or the pairing (no key, link, address or token) has a place here.
 *
 * Version 1 (before #98) also holds conversations between two bots, saved like any group. Nothing in it tells them from
 * the user's groups, so its groups are left out and come with the live roster; its bots are kept.
 *
 * Read on the main thread before the first frame, so it uses the platform's org.json (already loaded in every app
 * process) rather than a library whose classes would first have to load on the Spot's slow CPU.
 */
internal object RosterCacheJson {
    private const val VERSION = 2
    private const val VERSION_WITH_CONVERSATIONS = 1

    fun encode(rosters: Map<HostId, CachedRoster>): ByteArray {
        val hosts = JSONArray()
        rosters.forEach { (id, roster) ->
            val bots = JSONArray()
            roster.bots.forEach { bots.put(bot(it)) }
            hosts.put(
                JSONObject()
                    .put("computerId", id.computerId)
                    .put("lastSeenMillis", roster.lastSeenMillis ?: JSONObject.NULL)
                    .put("bots", bots),
            )
        }
        return JSONObject().put("version", VERSION).put("hosts", hosts).toString().toByteArray(Charsets.UTF_8)
    }

    private fun bot(bot: BotSummary) =
        JSONObject()
            .put("id", bot.key.botId)
            .put("name", bot.name)
            .put("status", bot.status.name)
            .put("dot", bot.dot?.name ?: JSONObject.NULL)
            .put("shape", bot.shape.name)
            .put("color", bot.color.name)
            .put("group", bot.isGroup)
            .put("members", JSONArray(bot.members))
            .put("lead", bot.lead)
            .put("pinned", bot.pinned)
            .put("position", bot.position)

    /** The saved rosters, or null when the bytes aren't this format (the caller then drops them). */
    @Suppress("TooGenericExceptionCaught") // Any malformed content (JSON, enum, type) means "no saved rosters".
    fun decode(bytes: ByteArray): Map<HostId, CachedRoster>? =
        try {
            val root = JSONObject(bytes.toString(Charsets.UTF_8))
            val version = root.get("version")
            require(version == VERSION || version == VERSION_WITH_CONVERSATIONS)
            val hosts = root.getJSONArray("hosts")
            (0 until hosts.length()).associate { index ->
                val host = hosts.getJSONObject(index)
                val id = HostId(host.text("computerId"))
                val seen = host.get("lastSeenMillis")
                val lastSeen = if (seen == JSONObject.NULL) null else (seen as Number).toLong()
                val bots = host.getJSONArray("bots")
                val saved = (0 until bots.length()).map { bot(id, bots.getJSONObject(it)) }
                id to CachedRoster(saved.filter { version == VERSION || !it.isGroup }, lastSeen)
            }
        } catch (_: Exception) {
            null
        }

    private fun bot(
        host: HostId,
        bot: JSONObject,
    ): BotSummary {
        val members = bot.getJSONArray("members")
        return BotSummary(
            key = BotKey(host, bot.text("id")),
            name = bot.text("name"),
            status = BotStatus.valueOf(bot.text("status")),
            dot = bot.get("dot").takeIf { it != JSONObject.NULL }?.let { BotDot.valueOf(it as String) },
            shape = AvatarShape.valueOf(bot.text("shape")),
            color = AvatarColor.valueOf(bot.text("color")),
            isGroup = bot.get("group") as Boolean,
            members = (0 until members.length()).map { members.get(it) as String },
            lead = bot.get("lead") as Boolean,
            pinned = bot.get("pinned") as Boolean,
            position = bot.get("position") as Int,
        )
    }

    private fun JSONObject.text(key: String): String = get(key) as String
}
