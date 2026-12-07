package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.nostr.Nip19
import io.github.letdown2491.satori.nostr.NostrUriData

/** What someone typed into the new message screen's search box. */
sealed interface ContactQuery {
    data object Empty : ContactQuery
    /** A public key, pasted as an npub, an nprofile or 64 hex characters. */
    data class Key(val pubkey: String, val relayHints: List<String> = emptyList()) : ContactQuery
    /** A NIP-05 address such as alice@example.com, to look up. */
    data class Address(val identifier: String) : ContactQuery
    /** Looks like a key but isn't a valid one. */
    data object BadKey : ContactQuery
    /** Words to match against names. */
    data class Text(val text: String) : ContactQuery

    companion object {
        private val HEX_KEY = Regex("^[0-9a-fA-F]{64}$")
        private val ADDRESS = Regex("^[A-Za-z0-9._-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$")

        fun parse(input: String): ContactQuery {
            val t = input.trim()
            if (t.isEmpty()) return Empty
            val bare = if (t.startsWith("nostr:", ignoreCase = true)) t.substring(6) else t
            val lower = bare.lowercase()
            if (lower.startsWith("npub1") || lower.startsWith("nprofile1")) {
                val ref = Nip19.decodeNostrUri("nostr:$lower") as? NostrUriData.ProfileRef
                return ref?.let { Key(it.pubkey, it.relays) } ?: BadKey
            }
            if (HEX_KEY.matches(bare)) return Key(bare.lowercase())
            if (ADDRESS.matches(bare)) return Address(bare.lowercase())
            return Text(t)
        }
    }
}
