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
