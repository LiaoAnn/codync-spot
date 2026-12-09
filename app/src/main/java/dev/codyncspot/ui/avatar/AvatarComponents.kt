package dev.codyncspot.ui.avatar

import android.content.Context
import dev.codyncspot.R
import dev.codyncspot.data.Clock
import dev.codyncspot.data.SystemClock
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.ui.common.BotAvatarFactory
import dev.codyncspot.ui.common.BotDotFactory
import dev.codyncspot.ui.common.StatusLabelFactory

/** Lookup is host-scoped and called only when a view is bound. */
fun interface MemberResolver {
    fun resolve(key: BotKey): BotSummary?
}

/** Missing resolver uses the approved group-own-appearance fallback. */
class AvatarComponents(
    clock: Clock = SystemClock,
    memberResolver: MemberResolver = MemberResolver { null },
) {
    val avatars = BotAvatarFactory { BotAvatarView(it, clock, memberResolver) }
    val dots = BotDotFactory { BotDotView(it) }
    val statusLabels = StatusLabelFactory { StatusLabelView(it) }
}

internal fun Context.statusText(status: BotStatus): String =
    getString(
        when (status) {
            BotStatus.IDLE -> R.string.avatar_idle
            BotStatus.WORKING -> R.string.avatar_working
            BotStatus.NEEDS_YOU -> R.string.avatar_needs_you
            BotStatus.FAILED -> R.string.avatar_failed
            BotStatus.OTHER -> R.string.avatar_other
        },
    )

internal fun Context.dotText(dot: BotDot?): String =
    getString(
        when (dot) {
            BotDot.NEEDS_YOU -> R.string.avatar_needs_you
            BotDot.FAILED -> R.string.avatar_failed
            BotDot.UNREAD -> R.string.avatar_unread
            null -> R.string.avatar_no_dot
        },
    )
