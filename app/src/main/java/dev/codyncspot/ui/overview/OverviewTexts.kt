package dev.codyncspot.ui.overview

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

/** What a page says about its host besides the bots. Only this page's host is looked at. */
internal sealed interface HostNote {
    /** Bots are shown; [line] (if any) sits under the host's name. [stale]: old data, dimmed and still. */
    data class Bots(
        val line: String?,
        val stale: Boolean,
        val warning: Boolean,
    ) : HostNote

    /** No bots shown: one message in the middle. */
    data class Message(
        val title: String,
        val body: String?,
    ) : HostNote
}

/** Words from upstream Codync v2.58.3 zh-Hant.json where it has them (正在連線…, 正在重新連線…, 連不上). */
internal class OverviewTexts(
    private val context: Context,
    private val clock: Clock,
) {
    fun note(host: HostSnapshot): HostNote =
        when (val link = host.link) {
            is HostLink.NeedsPairing -> HostNote.Message(text(R.string.overview_pairing_title), pairing(link.reason))
            is HostLink.UpdateNeeded -> HostNote.Message(text(R.string.overview_update_title), update(link.side))
            HostLink.Offline ->
                if (host.bots.isEmpty()) {
                    HostNote.Message(offline(host.lastSeenMillis), null)
                } else {
                    HostNote.Bots(offline(host.lastSeenMillis), stale = true, warning = true)
                }
            HostLink.Connecting ->
                if (host.bots.isEmpty()) {
                    HostNote.Message(text(R.string.overview_connecting), null)
                } else {
                    HostNote.Bots(text(R.string.overview_reconnecting), stale = true, warning = false)
                }
            HostLink.Connected ->
                when {
                    host.bots.isEmpty() && !host.rosterReady -> HostNote.Message(
                        text(R.string.overview_connecting),
                        null,
                    )
                    host.bots.isEmpty() -> HostNote.Message(text(R.string.overview_empty), null)
                    !host.rosterReady -> HostNote.Bots(
                        text(R.string.overview_connecting),
                        stale = false,
                        warning = false,
                    )
                    else -> HostNote.Bots(null, stale = false, warning = false)
                }
        }

    fun lastUpdate(lastSeenMillis: Long?): String = if (lastSeenMillis == null) {
        text(R.string.selector_never_updated)
    } else {
        context.getString(
            R.string.selector_last_update,
            SimpleDateFormat("M/d HH:mm", Locale.ROOT).format(Date(lastSeenMillis)),
        )
    }

    private fun text(id: Int) = context.getString(id)

    private fun pairing(reason: PairingLoss) =
        text(
            when (reason) {
                PairingLoss.REVOKED -> R.string.overview_pairing_revoked
                PairingLoss.EXPIRED -> R.string.overview_pairing_expired
                PairingLoss.IDENTITY_CHANGED -> R.string.overview_pairing_identity
            },
        )

    private fun update(side: UpdateSide) =
        text(
            when (side) {
                UpdateSide.HOST -> R.string.overview_update_host
                UpdateSide.APP -> R.string.overview_update_app
            },
        )

    /** "連不上・最後更新 HH:mm", with the date when it wasn't today. */
    fun offline(lastSeenMillis: Long?): String {
        if (lastSeenMillis == null) return text(R.string.overview_offline_never)
        val now = Calendar.getInstance().apply { timeInMillis = clock.nowMillis() }
        val then = Calendar.getInstance().apply { timeInMillis = lastSeenMillis }
        val today =
            now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
        val pattern = if (today) "HH:mm" else "M/d HH:mm"
        return context.getString(
            R.string.overview_offline,
            SimpleDateFormat(pattern, Locale.ROOT).format(Date(lastSeenMillis)),
        )
    }
}
