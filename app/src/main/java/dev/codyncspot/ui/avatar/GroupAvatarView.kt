package dev.codyncspot.ui.avatar

import android.content.Context
import dev.codyncspot.data.Clock
import dev.codyncspot.data.SystemClock
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotSummary

/** Explicit member snapshot injection, with the same lifecycle and scheduling as BotAvatarView. */
class GroupAvatarView private constructor(
    context: Context,
    clock: Clock,
    private val snapshot: GroupMembers,
) : BotAvatarView(context, clock, snapshot) {
    constructor(context: Context, clock: Clock = SystemClock) : this(context, clock, GroupMembers())

    fun bind(group: BotSummary, members: List<BotSummary>) {
        snapshot.bots = members.filter { it.key.host == group.key.host }.associateBy { it.key }
        super.bind(group)
    }

    private class GroupMembers : MemberResolver {
        var bots = emptyMap<BotKey, BotSummary>()
        override fun resolve(key: BotKey): BotSummary? = bots[key]
    }
}
