package dev.codyncspot.model

/**
 * What the screens show of one bot or group. Built by the roster (#14) from the host's `bot` event; nothing else of
 * the bot (model, chats, settings) is kept.
 *
 * @property key its host and `id`.
 * @property name `name`.
 * @property status from `outside.status`, else `status` ([BotStatus.fromWire]); NEEDS_YOU while a card of the bot waits
 *   in a conversation between two bots (#100).
 * @property dot from `dot`, else `unread` and `waiting` ([BotDot.resolve]); null for none. NEEDS_YOU as for [status].
 * @property shape `avatarShape` ([AvatarShape.fromWire]).
 * @property color `avatarColor` ([AvatarColor.fromWire]).
 * @property isGroup `kind == "group"`. Never a conversation between two bots: the roster leaves those out (#98).
 * @property members a group's member bot ids (`members`), on the same host; empty for a bot.
 * @property lead `lead`: the host's lead bot (its needs-you badge sits top-right upstream).
 * @property pinned `pinned`: ordered before the others.
 * @property position `position`: the user's order in the roster.
 */
data class BotSummary(
    val key: BotKey,
    val name: String,
    val status: BotStatus,
    val dot: BotDot?,
    val shape: AvatarShape,
    val color: AvatarColor,
    val isGroup: Boolean,
    val members: List<String>,
    val lead: Boolean,
    val pinned: Boolean,
    val position: Int,
)
