package dev.codyncspot.ui.hostselector

import android.content.Context
import dev.codyncspot.R
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSnapshot

internal fun selectorHealthText(context: Context, host: HostSnapshot): String = context.getString(
    when (host.link) {
        HostLink.Connected -> if (host.rosterReady) R.string.selector_connected else R.string.selector_loading
        HostLink.Connecting -> R.string.selector_loading
        HostLink.Offline -> R.string.selector_offline
        is HostLink.NeedsPairing -> R.string.selector_pairing
        is HostLink.UpdateNeeded -> R.string.selector_update
    },
)

// Loading is not an error. Durable problems supply selector focus and accessible health details.
internal fun selectorNeedsAttention(host: HostSnapshot): Boolean =
    host.link == HostLink.Offline || host.link is HostLink.NeedsPairing || host.link is HostLink.UpdateNeeded

/** At most two visible lines, with the full text also bound to the row's accessible description. */
internal fun selectorHealthDetails(
    context: Context,
    host: HostSnapshot,
    nowMillis: Long = dev.codyncspot.data.SystemClock.nowMillis(),
): String = when (val link = host.link) {
    HostLink.Offline -> {
        val last = host.lastSeenMillis?.let {
            val stamp = java.text.SimpleDateFormat("M/d HH:mm", java.util.Locale.TAIWAN)
                .format(java.util.Date(it.coerceAtMost(nowMillis)))
            context.getString(R.string.selector_last_update, stamp)
        } ?: context.getString(R.string.selector_never_updated)
        selectorHealthText(context, host) + "\n" + last
    }
    is HostLink.NeedsPairing -> context.getString(
        when (link.reason) {
            dev.codyncspot.model.PairingLoss.REVOKED -> R.string.selector_pairing_revoked
            dev.codyncspot.model.PairingLoss.EXPIRED -> R.string.selector_pairing_expired
            dev.codyncspot.model.PairingLoss.IDENTITY_CHANGED -> R.string.selector_pairing_identity
        },
    ) + "\n" + context.getString(R.string.selector_pairing_guide)
    is HostLink.UpdateNeeded -> context.getString(
        if (link.side == dev.codyncspot.model.UpdateSide.HOST) {
            R.string.selector_update_host
        } else {
            R.string.selector_update_app
        },
    )
    else -> selectorHealthText(context, host)
}

/** A duplicate computer name is distinguished by its stable pairing-order label, as in the selector rows. */
internal fun selectorHostLabel(context: Context, host: HostSnapshot, hosts: List<HostSnapshot>): String =
    if (hosts.count { it.host.name == host.host.name } > 1) {
        context.getString(
            R.string.selector_duplicate,
            host.host.name,
            hosts.indexOfFirst { it.host.id == host.host.id } + 1,
        )
    } else {
        host.host.name
    }

/** One quiet visible line. Full problem text, dates and pairing instructions stay in selectorHealthDetails. */
internal fun selectorHealthSummary(
    context: Context,
    host: HostSnapshot,
    nowMillis: Long = dev.codyncspot.data.SystemClock.nowMillis(),
    timeZone: java.util.TimeZone = java.util.TimeZone.getDefault(),
): String = when (val link = host.link) {
    HostLink.Connected -> if (host.rosterReady) "" else context.getString(R.string.selector_loading_short)
    HostLink.Connecting -> context.getString(R.string.selector_loading_short)
    HostLink.Offline -> host.lastSeenMillis?.let { seen ->
        val stamp = compactSeenAt(seen.coerceAtMost(nowMillis), nowMillis, timeZone)
        context.getString(R.string.selector_offline_compact, stamp)
    } ?: context.getString(R.string.selector_offline)
    is HostLink.NeedsPairing -> context.getString(R.string.selector_pairing)
    is HostLink.UpdateNeeded -> context.getString(
        if (link.side == dev.codyncspot.model.UpdateSide.HOST) {
            R.string.selector_update_host_short
        } else {
            R.string.selector_update_app_short
        },
    )
}

private fun compactSeenAt(seen: Long, now: Long, timeZone: java.util.TimeZone): String {
    val day = java.util.Calendar.getInstance(timeZone).apply { timeInMillis = seen }
    val today = java.util.Calendar.getInstance(timeZone).apply { timeInMillis = now }
    val sameDay = day.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR) &&
        day.get(java.util.Calendar.DAY_OF_YEAR) == today.get(java.util.Calendar.DAY_OF_YEAR)
    return java.text.SimpleDateFormat(if (sameDay) "HH:mm" else "M/d HH:mm", java.util.Locale.TAIWAN).apply {
        this.timeZone = timeZone
    }.format(java.util.Date(seen))
}
