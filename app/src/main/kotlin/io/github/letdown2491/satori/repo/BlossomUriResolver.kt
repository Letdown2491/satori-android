package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.BlossomAddress
import io.github.letdown2491.satori.nostr.BlossomUri

/**
 * Turns a BUD-10 `blossom:` URI into a loadable copy of the blob (#83). It is looked for on the
 * servers that might hold it, the URI's own `xs` hints first, then the signed-in account's Blossom
 * servers, on the BUD-01 route (`https://<server>/<sha256>`). The URI is content-addressed, so
 * only bytes that hash to it count, and [copies] keeps those bytes, so the loader shows what was
 * checked rather than fetching the blob a second time unchecked.
 */
class BlossomUriResolver(
    private val copies: CheckedCopies,
    /** The signed-in account's configured Blossom servers, read per resolution. */
    private val accountServers: () -> List<String>,
) {
    suspend fun resolve(rawUri: String): String? {
        val uri = BlossomUri.parse(rawUri) ?: return null
        val name = uri.sha256 + (uri.ext?.let { ".$it" } ?: "")
        return copies.find(rawUri, uri.sha256, name) {
            (uri.serverHints.distinct().take(MAX_HINTS) + accountServers()).map(uri::candidateUrls).distinct()
        }
    }

    companion object {
        /** The most of a link's own servers tried: whoever wrote the post chose them. */
        const val MAX_HINTS = BlossomAddress.MAX_ALTERNATES
    }
}
