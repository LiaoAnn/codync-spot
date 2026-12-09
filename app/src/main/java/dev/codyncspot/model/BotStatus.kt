package dev.codyncspot.model

/**
 * A bot's status as the Spot shows it: from the bot's `outside.status`, else its `status`
 * (upstream `outsideStatus`).
 */
enum class BotStatus {
    /** `idle`, or no status at all. */
    IDLE,

    /** `working`. */
    WORKING,

    /** `needsYou` (`needsInput` from a host before 2.57.0): a card waits on the user. */
    NEEDS_YOU,

    /** `failed` (`error` from a host before 2.57.0). */
    FAILED,

    /** A value this app doesn't know (a newer host's): shown as such, never breaks the list. */
    OTHER,
    ;

    companion object {
        /** The status from a bot's `outside.status` ([outside]) and its `status`; [outside] wins when present. */
        fun fromWire(
            outside: String?,
            status: String?,
        ): BotStatus =
            when (outside ?: status) {
                null, "idle" -> IDLE
                "working" -> WORKING
                "needsYou", "needsInput" -> NEEDS_YOU
                "failed", "error" -> FAILED
                else -> OTHER
            }
    }
}

/**
 * A bot's notification dot, as Codync clients draw it (upstream `docs/design/notification-dots.md`): one dot, no
 * number. Null means no dot.
 */
enum class BotDot(
    val wire: String,
) {
    /** Something new the user hasn't seen (white). */
    UNREAD("unread"),

    /** Something the user started failed or was stopped (coral). */
    FAILED("failed"),

    /** A card waits on the user (amber). */
    NEEDS_YOU("needsYou"),
    ;

    companion object {
        /**
         * The dot from a bot's `dot` field; a host before dots sends none, so it is worked out from `unread` and
         * `waiting` (amber while a card waits, else white while something is unread). A value this app doesn't know
         * shows no dot. Same rule as upstream's `NotificationDot`.
         */
        fun resolve(
            dot: String?,
            unread: Int,
            waiting: Int,
        ): BotDot? =
            if (dot != null) {
                entries.firstOrNull { it.wire == dot }
            } else {
                when {
                    waiting > 0 -> NEEDS_YOU
                    unread > waiting -> UNREAD
                    else -> null
                }
            }
    }
}
