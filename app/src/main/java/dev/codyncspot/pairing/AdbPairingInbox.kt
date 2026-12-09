package dev.codyncspot.pairing

import dev.codyncspot.data.PairingInbox
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import java.security.MessageDigest

/** Latest-only memory handoff. Offers wait until MainActivity resumes; no link is persisted. */
class AdbPairingInbox(
    private val beforeDelivery: () -> Unit = {},
) : PairingInbox {
    private val pending = Channel<String>(1, BufferOverflow.DROP_OLDEST)
    override val links = pending.receiveAsFlow()
    private val seen = linkedSetOf<List<Byte>>()
    private var staged: String? = null
    private var isOpen = false

    /** Stage only: an old Activity's collector must not consume the offer just before onStop cancels it. */
    @Synchronized
    fun deliver(link: String) {
        val value = if (link.length <= MAX_LENGTH) link.trim() else ""
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).toList()
        if (!seen.add(fingerprint)) return
        if (seen.size > MAX_SEEN) seen.remove(seen.first())
        staged = value
    }

    /** MainActivity.onResume is the only production caller; its repository collector is already registered. */
    @Synchronized
    fun flush() {
        if (!isOpen) return
        val value = staged ?: return
        beforeDelivery()
        pending.trySend(value)
        staged = null
    }

    @Synchronized
    override fun open() {
        isOpen = true
    }

    @Synchronized
    override fun close() {
        isOpen = false
        // Preserve a queued offer the old collector did not consume, preferring any newer staged offer.
        val unconsumed = pending.tryReceive().getOrNull()
        if (staged == null) staged = unconsumed
    }

    private companion object {
        const val MAX_LENGTH = 16 * 1024
        const val MAX_SEEN = 32
    }
}
