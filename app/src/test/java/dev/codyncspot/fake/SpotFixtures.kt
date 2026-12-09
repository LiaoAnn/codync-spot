package dev.codyncspot.fake

import dev.codyncspot.model.AvatarColor
import dev.codyncspot.model.AvatarShape
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostRef
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.model.UpdateSide

/**
 * The fake data every screenshot and screen test uses (#12), so all screens show the same hosts and bots.
 * Made up: no real host, address or bot.
 */
object SpotFixtures {
    /** 2026-12-09 10:42 in Taipei: a fixed "now" for "last updated" times. */
    const val NOW = 1_796_784_120_000L
    private const val TEN_MINUTES = 600_000L

    val mine = HostRef(HostId("c-mine-0001"), "我的電腦", "laptop")
    val work = HostRef(HostId("c-work-0002"), "公司電腦", "linux")
    val longHost = HostRef(HostId("c-long-0003"), "一台名字非常非常長的電腦，長到一行放不下也要能正常顯示", "macmini")

    // A test builder: named arguments with defaults read better than a parameter object here.
    @Suppress("LongParameterList")
    fun bot(
        host: HostRef,
        id: String,
        name: String,
        status: BotStatus = BotStatus.IDLE,
        dot: BotDot? = null,
        shape: AvatarShape = AvatarShape.BLOB,
        color: AvatarColor = AvatarColor.BLUE,
        position: Int = 0,
        pinned: Boolean = false,
        lead: Boolean = false,
        members: List<String> = emptyList(),
    ) = BotSummary(
        key = BotKey(host.id, id),
        name = name,
        status = status,
        dot = dot,
        shape = shape,
        color = color,
        isGroup = members.isNotEmpty(),
        members = members,
        lead = lead,
        pinned = pinned,
        position = position,
    )

    fun host(
        ref: HostRef,
        bots: List<BotSummary>,
        link: HostLink = HostLink.Connected,
        rosterReady: Boolean = true,
        lastSeenMillis: Long? = NOW,
    ) = HostSnapshot(ref, link, bots, rosterReady, lastSeenMillis)

    /** My computer's 5 bots: every status, every dot, all different looks. */
    val mineBots =
        listOf(
            bot(
                mine,
                "m-lead",
                "助理",
                BotStatus.WORKING,
                null,
                AvatarShape.BLOB,
                AvatarColor.BLUE,
                position = 0,
                lead = true,
            ),
            bot(
                mine,
                "m-research",
                "研究員",
                BotStatus.NEEDS_YOU,
                BotDot.NEEDS_YOU,
                AvatarShape.PEBBLE,
                AvatarColor.ORANGE,
                position = 1,
            ),
            bot(
                mine,
                "m-review",
                "審稿員",
                BotStatus.IDLE,
                BotDot.UNREAD,
                AvatarShape.SQUIRCLE,
                AvatarColor.VIOLET,
                position = 2,
            ),
            bot(
                mine,
                "m-ops",
                "部署小幫手",
                BotStatus.FAILED,
                BotDot.FAILED,
                AvatarShape.HEX,
                AvatarColor.RED,
                position = 3,
            ),
            bot(
                mine,
                "m-notes",
                "筆記",
                BotStatus.IDLE,
                null,
                AvatarShape.CLOUD,
                AvatarColor.GREEN,
                position = 4,
            ),
        )

    /** The work computer's 2 bots. */
    val workBots =
        listOf(
            bot(
                work,
                "w-review",
                "Code Review",
                BotStatus.WORKING,
                BotDot.UNREAD,
                AvatarShape.TABLET,
                AvatarColor.CYAN,
                position = 0,
            ),
            bot(
                work,
                "w-ci",
                "CI 看門狗",
                BotStatus.IDLE,
                null,
                AvatarShape.TEARDROP,
                AvatarColor.MAGENTA,
                position = 1,
            ),
        )

    val unpaired = SpotState(emptyList(), PairingState.Idle)
    val twoHosts = SpotState(listOf(host(mine, mineBots), host(work, workBots)), PairingState.Idle)
    val oneBot = SpotState(listOf(host(mine, mineBots.take(1))), PairingState.Idle)
    val noBots = SpotState(listOf(host(mine, emptyList())), PairingState.Idle)
    val connecting =
        SpotState(
            listOf(host(mine, emptyList(), HostLink.Connecting, rosterReady = false, lastSeenMillis = null)),
            PairingState.Idle,
        )

    /** The work computer unreachable for 10 minutes; mine fine. */
    val oneHostOffline =
        SpotState(
            listOf(host(mine, mineBots), host(work, workBots, HostLink.Offline, lastSeenMillis = NOW - TEN_MINUTES)),
            PairingState.Idle,
        )

    val allOffline =
        SpotState(
            listOf(
                host(mine, mineBots, HostLink.Offline, lastSeenMillis = NOW - TEN_MINUTES),
                host(work, workBots, HostLink.Offline, lastSeenMillis = NOW - TEN_MINUTES),
            ),
            PairingState.Idle,
        )

    val needsPairingAndUpdate =
        SpotState(
            listOf(
                host(mine, mineBots, HostLink.NeedsPairing(PairingLoss.REVOKED)),
                host(work, workBots, HostLink.UpdateNeeded(UpdateSide.HOST)),
            ),
            PairingState.Idle,
        )

    /** Long names, a group, values this app doesn't know (read as OTHER / BLOB / BLUE). */
    val oddities =
        SpotState(
            listOf(
                host(
                    longHost,
                    listOf(
                        bot(
                            longHost,
                            "l-long",
                            "一個名字非常非常長的 bot，用來測試換行和省略號會不會超出圓形螢幕",
                            BotStatus.WORKING,
                            BotDot.NEEDS_YOU,
                            AvatarShape.WEDGE,
                            AvatarColor.YELLOW,
                        ),
                        bot(
                            longHost,
                            "l-group",
                            "週會小組",
                            BotStatus.IDLE,
                            null,
                            AvatarShape.SQUIRCLE,
                            AvatarColor.BROWN,
                            position = 1,
                            members = listOf("l-long", "l-odd"),
                        ),
                        bot(
                            longHost,
                            "l-odd",
                            "未知狀態",
                            BotStatus.OTHER,
                            null,
                            AvatarShape.fromWire("star"),
                            AvatarColor.fromWire("pink"),
                            position = 2,
                        ),
                        bot(
                            longHost,
                            "l-gray",
                            "Gray",
                            BotStatus.IDLE,
                            null,
                            AvatarShape.PEBBLE,
                            AvatarColor.GRAY,
                            position = 3,
                        ),
                        bot(
                            longHost,
                            "l-black",
                            "Black",
                            BotStatus.IDLE,
                            null,
                            AvatarShape.HEX,
                            AvatarColor.BLACK,
                            position = 4,
                        ),
                    ),
                ),
            ),
            PairingState.Idle,
        )

    /** One of every pairing state (for the pairing screens), over no paired host. */
    val pairingStates =
        listOf(
            PairingState.Idle,
            PairingState.WaitingForLink,
            PairingState.Contacting("我的電腦"),
            PairingState.AwaitingApproval("我的電腦", "482913"),
            PairingState.Paired("我的電腦"),
        ) + PairFailure.entries.map { PairingState.Failed(it) }

    /** [pairingStates] as whole states with no host yet. */
    val pairingScreens = pairingStates.map { SpotState(emptyList(), it) }
}
