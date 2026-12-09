package dev.codyncspot.model

/** A codync-host's identity: its `computerId` (from the pairing link's `id` and the host's `hello`). */
@JvmInline
value class HostId(val computerId: String)

/**
 * A paired host as the screens name it.
 *
 * @property name the host's display name (pairing link `name`, then `hello.name`).
 * @property device what the computer is, from `hello.device` (see [deviceFromWire]); null when unknown. The screens
 *   draw a computer icon from it, like upstream's `ComputerBadge`.
 */
data class HostRef(
    val id: HostId,
    val name: String,
    val device: String?,
) {
    companion object {
        /** The `device` values upstream codync-host v2.58.3 sends (`host/src/service/mod.rs`, `Device`). */
        val DEVICES = setOf("laptop", "macmini", "macstudio", "imac", "macpro", "desktop", "linux", "cloud")

        /** [raw] when it is one of [DEVICES], else null. */
        fun deviceFromWire(raw: String?): String? = raw?.takeIf { it in DEVICES }
    }
}

/** A bot's id is unique only on its own host: screens, ordering and navigation always use the pair. */
data class BotKey(
    val host: HostId,
    val botId: String,
)
