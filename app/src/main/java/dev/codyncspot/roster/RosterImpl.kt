package dev.codyncspot.roster

import dev.codyncspot.data.Roster
import dev.codyncspot.data.RosterResult
import dev.codyncspot.model.AvatarColor
import dev.codyncspot.model.AvatarShape
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostId
import dev.codyncspot.model.SpotState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.util.logging.Logger

/** One host's event reducer. Call apply/reset serially from its connection. */
class RosterImpl(
    private val hostId: HostId,
    private val logMalformed: () -> Unit = { Logger.getLogger("Roster").warning("Skipped malformed bot event") },
) : Roster {
    private val bots = linkedMapOf<String, BotSummary>()
    private val conversationCards = ConversationCards()
    private var head: Long? = null
    private var remaining: Long? = null
    private var ready = false
    override var rev: Long = 0
        private set

    override fun reset() {
        bots.clear()
        conversationCards.reset()
        head = null
        remaining = null
        ready = false
        rev = 0
    }

    override fun apply(event: JsonObject): RosterResult =
        when (event.text("type")) {
            "resync" -> {
                reset()
                RosterResult.ResyncRequested
            }
            "hello" -> applyHello(event)
            else -> applyUpdate(event)
        }

    private fun applyHello(event: JsonObject): RosterResult {
        head = event.number("rev")?.takeIf { it >= 0 } ?: return RosterResult.Loading
        remaining = event.number("catchUp")?.takeIf { it >= 0 }
        ready = remaining?.let { it == 0L } ?: (head == 0L)
        return result()
    }

    private fun applyUpdate(event: JsonObject): RosterResult {
        if (head == null) return RosterResult.Loading
        val type = event.text("type")
        if (type == "bot") applyBot(event)
        if (type == "entry") conversationCards.onEntry(event)
        if (type == "bot" || type == "entry") rev = maxOf(rev, event.number("rev") ?: 0)
        remaining?.let { remaining = (it - 1).coerceAtLeast(0) }
        ready = ready || (remaining?.let { it == 0L } ?: (rev >= requireNotNull(head)))
        return result()
    }

    private fun result(): RosterResult =
        if (ready) {
            rev = maxOf(rev, requireNotNull(head))
            RosterResult.Ready(bots.values.map(::withConversationCards).sortedWith(SpotState.botOrder))
        } else {
            RosterResult.Loading
        }

    /** Its own state is kept in [bots], so it comes back once the card is answered. */
    private fun withConversationCards(bot: BotSummary): BotSummary =
        if (conversationCards.needsUser(bot.key.botId)) {
            bot.copy(status = BotStatus.NEEDS_YOU, dot = BotDot.NEEDS_YOU)
        } else {
            bot
        }

    private fun applyBot(event: JsonObject) {
        try {
            val bot = event["bot"] as? JsonObject ?: error("Missing bot")
            val id = requireNotNull(bot.text("id")).also { require(it.isNotBlank()) }
            conversationCards.onRow(id, bot)
            if (bot.flag("deleted") || bot.flag("hidden") || !bot.isBotOrGroup()) {
                bots.remove(id)
                return
            }
            val group = bot.text("kind") == "group"
            bots[id] = BotSummary(
                key = BotKey(hostId, id),
                name = requireNotNull(bot.text("name")),
                status = BotStatus.fromWire((bot["outside"] as? JsonObject)?.text("status"), bot.text("status")),
                dot = BotDot.resolve(bot.text("dot"), bot.integer("unread"), bot.integer("waiting")),
                shape = AvatarShape.fromWire(bot.text("avatarShape")),
                color = AvatarColor.fromWire(bot.text("avatarColor")),
                isGroup = group,
                members = if (group) members(bot) else emptyList(),
                lead = bot.flag("lead"),
                pinned = bot.flag("pinned"),
                position = bot.integer("position"),
            )
        } catch (_: IllegalArgumentException) {
            logMalformed()
        } catch (_: IllegalStateException) {
            logMalformed()
        }
    }

    private fun members(bot: JsonObject): List<String> {
        val members = bot["members"] ?: return emptyList()
        require(members is JsonArray)
        return members.map { value ->
            require(value is JsonPrimitive && value.isString)
            value.content
        }
    }
}

/**
 * The screens list bots and the user's groups, nothing else (#98). A conversation between two bots is a group with a
 * `conversation` object, which no other row has (codync-host 2.61.0 and later; the official apps leave it out of their
 * lists by the same field). A `kind` this app doesn't know is left out too.
 */
private fun JsonObject.isBotOrGroup(): Boolean = !isConversation() && text("kind") in LISTED_KINDS

internal fun JsonObject.isConversation(): Boolean = this["conversation"].let { it != null && it !is JsonNull }

/** Null: a host that sends no `kind` means a bot. */
private val LISTED_KINDS = setOf(null, "agent", "group")

internal fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.number(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

internal fun JsonObject.integer(key: String): Int = (this[key] as? JsonPrimitive)?.intOrNull ?: 0

internal fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true
