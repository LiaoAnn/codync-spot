package dev.codyncspot.roster

import dev.codyncspot.model.BotStatus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Which bots wait on the user in a conversation between two bots (#100). The lists leave the conversation out (#98) and
 * the host marks only its row, so the roster shows "needs you" on the bot that raised the card.
 *
 * The conversation's row says how many cards wait. A card names its bot: the `entry` events. The host sends only the
 * newest entries of each chat to a new subscriber, so while the row counts more cards than are known, the bot's
 * `groupChats` names it: it says `needsYou` for a conversation where the bot's turn stopped at an approval or question.
 *
 * `groupChats` alone isn't enough: a login, password or connector request ends the bot's turn, which takes the
 * conversation out of `groupChats` while the card waits. Nor does it decide alone: it comes with the bot's row, which
 * may be older than the conversation's.
 */
internal class ConversationCards {
    /** By conversation id: how many cards wait there, when any does. */
    private val waiting = mutableMapOf<String, Int>()

    /** By bot id: the chats its `groupChats` says need the user. */
    private val needing = mutableMapOf<String, Set<String>>()

    /** By entry id: the cards that wait, in any chat (an entry may come before its conversation's row). */
    private val cards = mutableMapOf<String, Card>()

    private data class Card(
        val chat: String,
        val bot: String,
    )

    fun reset() {
        waiting.clear()
        needing.clear()
        cards.clear()
    }

    /** A row of the host's `bot` events, listed or not. */
    fun onRow(
        id: String,
        row: JsonObject,
    ) {
        val gone = row.flag("deleted")
        val count = if (gone || row.flag("hidden") || !row.isConversation()) 0 else row.integer("waiting")
        if (count > 0) waiting[id] = count else waiting -= id
        needing[id] = if (gone) emptySet() else chatsNeedingTheUser(row)
        if (gone) cards.values.removeAll { it.chat == id }
    }

    private fun chatsNeedingTheUser(row: JsonObject): Set<String> =
        (row["groupChats"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .filter { BotStatus.fromWire(null, it.text("status")) == BotStatus.NEEDS_YOU }
            .mapNotNull { it.text("group") }
            .toSet()

    /** An `entry` event. Anything that isn't a card waiting on the user only clears the one it was. */
    fun onEntry(event: JsonObject) {
        val entry = event["entry"] as? JsonObject ?: return
        val id = entry.text("id") ?: return
        val chat = entry.text("botId")
        val bot = (entry["data"] as? JsonObject)?.let { askingBot(entry.text("kind"), it) }
        if (chat != null && bot != null) cards[id] = Card(chat, bot) else cards -= id
    }

    /** Who raised the card [data] while it waits on the user, else null (upstream `WAITING_CARD`). */
    private fun askingBot(
        kind: String?,
        data: JsonObject,
    ): String? {
        val request = data["connectionRequest"] as? JsonObject
        val pending = data.text("status") == PENDING
        return when {
            data.flag("removed") -> null
            kind == "permission" && pending -> data.text("author")
            kind == "notice" && request?.text("status") == PENDING -> request.text("botId")
            kind == "notice" && data.flag("decision") && pending -> data.text("author")
            else -> null
        }
    }

    fun needsUser(bot: String): Boolean =
        waiting.any { (chat, count) ->
            val known = cards.values.filter { it.chat == chat }
            known.any { it.bot == bot } || (known.size < count && chat in needing[bot].orEmpty())
        }

    private companion object {
        const val PENDING = "pending"
    }
}
