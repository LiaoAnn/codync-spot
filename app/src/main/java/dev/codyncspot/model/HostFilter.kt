package dev.codyncspot.model

/** Display scope only; never changes repository subscriptions or paired credentials. */
sealed interface HostFilter {
    data object All : HostFilter

    data class Single(val hostId: HostId) : HostFilter
}
