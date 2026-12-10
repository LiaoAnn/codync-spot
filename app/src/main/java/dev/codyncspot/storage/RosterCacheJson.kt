package dev.codyncspot.storage

import dev.codyncspot.data.CachedRoster
import dev.codyncspot.model.AvatarColor
import dev.codyncspot.model.AvatarShape
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * The saved rosters' file format (#82). An explicit allowlist of what the screens draw: per computer its id and when it
 * was last heard from; per bot its id, name, status, dot, shape, colour, group members, lead, pinned and position.
 * Nothing else of the host or the pairing (no key, link, address or token) has a place here.
 */
internal object RosterCacheJson {
    private const val VERSION = 1

    fun encode(rosters: Map<HostId, CachedRoster>): ByteArray =
        buildJsonObject {
            put("version", VERSION)
            putJsonArray("hosts") {
                rosters.forEach { (id, roster) ->
                    add(
                        buildJsonObject {
                            put("computerId", id.computerId)
                            put("lastSeenMillis", roster.lastSeenMillis)
                            put("bots", buildJsonArray { roster.bots.forEach { add(bot(it)) } })
                        },
                    )
                }
            }
        }.toString().toByteArray(Charsets.UTF_8)

    private fun bot(bot: BotSummary) =
        buildJsonObject {
            put("id", bot.key.botId)
            put("name", bot.name)
            put("status", bot.status.name)
            put("dot", bot.dot?.name)
            put("shape", bot.shape.name)
            put("color", bot.color.name)
            put("group", bot.isGroup)
            put("members", buildJsonArray { bot.members.forEach { add(it) } })
            put("lead", bot.lead)
            put("pinned", bot.pinned)
            put("position", bot.position)
        }

    /** The saved rosters, or null when the bytes aren't this format (the caller then drops them). */
    fun decode(bytes: ByteArray): Map<HostId, CachedRoster>? =
        runCatching {
            val root = Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as JsonObject
            require(root.int("version") == VERSION)
            (root.getValue("hosts") as JsonArray).associate { element ->
                val host = element as JsonObject
                val id = HostId(host.text("computerId"))
                val lastSeen = (host["lastSeenMillis"] as? JsonPrimitive)?.longOrNull
                id to CachedRoster((host.getValue("bots") as JsonArray).map { bot(id, it as JsonObject) }, lastSeen)
            }
        }.getOrNull()

    private fun bot(
        host: HostId,
        bot: JsonObject,
    ) = BotSummary(
        key = BotKey(host, bot.text("id")),
        name = bot.text("name"),
        status = BotStatus.valueOf(bot.text("status")),
        dot = bot["dot"]?.takeIf { it != JsonNull }?.let { BotDot.valueOf((it as JsonPrimitive).content) },
        shape = AvatarShape.valueOf(bot.text("shape")),
        color = AvatarColor.valueOf(bot.text("color")),
        isGroup = bot.flag("group"),
        members = (bot.getValue("members") as JsonArray).map {
            (it as JsonPrimitive).also { m -> require(m.isString) }.content
        },
        lead = bot.flag("lead"),
        pinned = bot.flag("pinned"),
        position = bot.int("position"),
    )

    private fun JsonObject.text(key: String): String =
        (getValue(key) as JsonPrimitive).also { require(it.isString) }.content

    private fun JsonObject.int(key: String): Int = requireNotNull((getValue(key) as JsonPrimitive).intOrNull)

    private fun JsonObject.flag(key: String): Boolean = requireNotNull((getValue(key) as JsonPrimitive).booleanOrNull)
}
