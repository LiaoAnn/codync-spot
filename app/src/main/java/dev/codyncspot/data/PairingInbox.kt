package dev.codyncspot.data

import kotlinx.coroutines.flow.Flow

/** Where pairing links come into the app (#18; how is the owner's choice, #11 question 2). */
interface PairingInbox {
    /** Links received while open. Never logged. */
    val links: Flow<String>

    /** Start accepting a link. */
    fun open()

    /** Stop accepting links. */
    fun close()
}
