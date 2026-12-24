package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.BlossomAddress
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/**
 * Finds a picture whose Blossom server is down or has dropped it (NIP-B7, #82): when a link
 * whose last part is a SHA-256 fails, the same file is looked for on the poster's own media
 * servers (their kind 10063 list), in their order, at most [BlossomAddress.MAX_ALTERNATES].
 * [copies] only counts a copy that hashes to the address, and keeps the bytes that were checked.
 */
class BlossomHealer(
    /** The poster's media servers, from their kind 10063 list. */
    private val serversOf: suspend (pubkey: String) -> List<String>,
    private val copies: CheckedCopies,
) {
    /** What to load in place of [url], posted by [author], or null. */
    suspend fun heal(url: String, author: String): String? {
        val (hash, ext) = BlossomAddress.target(url) ?: return null
        return copies.find(url, hash, "$hash$ext") {
            flow { emitAll(BlossomAddress.alternates(url, serversOf(author)).asFlow()) }
        }
    }
}
