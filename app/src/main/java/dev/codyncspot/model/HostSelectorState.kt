package dev.codyncspot.model

/** Rows remain in pairing order, independently of the bot ordering. All is a separate, non-forgettable row. */
data class HostSelectorState(
    val selected: HostFilter,
    val hosts: List<HostSnapshot>,
    val focusHostId: HostId? = null,
) {
    val health: HostHealthSummary
        get() = HostHealthSummary(
            hosts.filter { selected == HostFilter.All || (selected as HostFilter.Single).hostId == it.host.id },
        )
}
