package dev.codyncspot.ui.bot

import android.content.Context
import dev.codyncspot.R
import dev.codyncspot.data.Clock
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.UpdateSide
import java.text.SimpleDateFormat
import java.util.Calendar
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
    var timeZone: TimeZone = TimeZone.getDefault()

    fun lines(host: HostSnapshot): HostLines {
        val name = host.host.name
        return when (val link = host.link) {
            HostLink.Connected -> HostLines(name, null)
            HostLink.Connecting -> HostLines(name, context.getString(R.string.bot_page_connecting))
            HostLink.Offline -> HostLines(context.getString(R.string.bot_page_offline, name), lastSeen(host))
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

    /** "最後更新 HH:mm" today, with the date (M/d) when it was another day; never made up when unknown. */
    private fun lastSeen(host: HostSnapshot): String {
        val seen = host.lastSeenMillis ?: return context.getString(R.string.bot_page_never_seen)
        val sameDay = day(seen) == day(clock.nowMillis())
        val format = SimpleDateFormat(if (sameDay) "HH:mm" else "M/d HH:mm", Locale.TAIWAN)
        format.timeZone = timeZone
        return context.getString(R.string.bot_page_last_seen, format.format(Date(seen)))
    }

    private fun day(millis: Long): Int {
        val calendar = Calendar.getInstance(timeZone)
        calendar.timeInMillis = millis
        return calendar.get(Calendar.YEAR) * DAYS_PER_YEAR_KEY + calendar.get(Calendar.DAY_OF_YEAR)
    }

    private companion object {
        const val DAYS_PER_YEAR_KEY = 1000
    }
}
