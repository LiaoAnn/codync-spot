package dev.codyncspot.ui.bot

import android.content.Context
import dev.codyncspot.R
import dev.codyncspot.data.Clock
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.UpdateSide
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The page's two host lines: which computer the bot is on, and what is wrong with its connection (null: nothing). */
internal data class HostLines(
    val host: String,
    val note: String?,
)

/** Words for the host's connection, from upstream zh-Hant terms ("連不上", "連線中", "更新 Codync"). */
internal class BotPageText(
    private val context: Context,
    private val clock: Clock,
) {
    /** Tests pin a zone; otherwise the device's zone when the text is made. */
    var timeZone: TimeZone? = null

    fun lines(host: HostSnapshot): HostLines {
        val name = host.host.name
        return when (val link = host.link) {
            HostLink.Connected -> HostLines(name, null)
            HostLink.Connecting -> HostLines(name, context.getString(R.string.bot_page_connecting))
            HostLink.Offline -> HostLines(name, context.getString(R.string.bot_page_offline) + "\n" + lastSeen(host))
            is HostLink.NeedsPairing -> HostLines(name, context.getString(pairing(link.reason)))
            is HostLink.UpdateNeeded -> HostLines(name, context.getString(update(link.side)))
        }
    }

    private fun update(side: UpdateSide): Int =
        when (side) {
            UpdateSide.HOST -> R.string.bot_page_update_host
            UpdateSide.APP -> R.string.bot_page_update_app
        }

    private fun pairing(reason: PairingLoss): Int =
        when (reason) {
            PairingLoss.REVOKED -> R.string.bot_page_pairing_revoked
            PairingLoss.EXPIRED -> R.string.bot_page_pairing_expired
            PairingLoss.IDENTITY_CHANGED -> R.string.bot_page_pairing_identity
        }

    /**
     * "最後更新 M/d HH:mm": always with the date, so the note stays true however long the host stays away without a
     * new snapshot; never made up when unknown, never later than now (a host clock ahead of the Spot's).
     */
    private fun lastSeen(host: HostSnapshot): String {
        val seen = host.lastSeenMillis?.coerceAtMost(clock.nowMillis())
            ?: return context.getString(R.string.bot_page_never_seen)
        val format = SimpleDateFormat("M/d HH:mm", Locale.TAIWAN)
        format.timeZone = timeZone ?: TimeZone.getDefault()
        return context.getString(R.string.bot_page_last_seen, format.format(Date(seen)))
    }
}
