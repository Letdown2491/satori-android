package io.github.letdown2491.satori.relay

import android.util.Log

/**
 * Stops relay messages that would link an anonymous session to the signed-in account. While a
 * pubkey is blocked, no relay connection sends a message that contains it, whichever code built
 * the message. Checked at the last step before a message is written to a socket, including
 * messages that were queued before the session started.
 */
object OutgoingGuard {
    @Volatile private var blocked: String? = null

    /** Blocks [pubkeyHex] until [unblock]. */
    fun block(pubkeyHex: String) {
        blocked = pubkeyHex.lowercase()
    }

    fun unblock() {
        blocked = null
    }

    fun allows(message: String): Boolean {
        val pubkey = blocked ?: return true
        if (!message.contains(pubkey, ignoreCase = true)) return true
        // Log isn't available in unit tests.
        try { Log.w("OutgoingGuard", "Dropped a relay message that named the signed-in account") } catch (_: RuntimeException) {}
        return false
    }
}
