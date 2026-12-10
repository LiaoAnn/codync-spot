package dev.codyncspot.spot

import dev.codyncspot.data.CachedRoster
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSnapshot

/**
 * What a computer shows before its live roster has arrived in this run (#82): its saved bots, by the rules the screens
 * already have for old data. Connecting → "正在重新連線…", dimmed and still; unreachable → "連不上・最後更新 …";
 * needs pairing or an update → that message (bots are not shown). A connected link without its roster yet is shown as
 * still connecting, so saved bots never look live.
 *
 * Once the live roster arrived (the caller tracks it), the live snapshot is shown as is, even when it is empty.
 */
internal object SavedRosterOverlay {
    fun apply(
        live: HostSnapshot,
        saved: CachedRoster?,
    ): HostSnapshot {
        if (saved == null || saved.bots.isEmpty() || live.bots.isNotEmpty()) return live
        val bots = saved.bots.map { it.copy(key = it.key.copy(host = live.host.id)) }
        return live.copy(
            link = if (live.link == HostLink.Connected) HostLink.Connecting else live.link,
            bots = bots,
            rosterReady = false,
            // The saved bots are as old as their own time, whatever this connection has heard since.
            lastSeenMillis = saved.lastSeenMillis,
        )
    }
}
