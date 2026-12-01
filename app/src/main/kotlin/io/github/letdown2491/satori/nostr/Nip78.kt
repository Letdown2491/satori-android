package io.github.letdown2491.satori.nostr

/**
 * NIP-78: Arbitrary custom app data (kind 30078).
 * Used for the encrypted NWC connection backup. Other apps store their own
 * data under this kind, so always target an exact d-tag.
 */
object Nip78 {
    const val KIND = 30078

    /** Create a tombstone for a specific d-tag value. */
    suspend fun createDeleteEventForDTag(signer: NostrSigner, dTag: String): NostrEvent {
        val tags = listOf(
            listOf("d", dTag),
            listOf("deleted", "true")
        )
        return signer.signEvent(kind = KIND, content = "", tags = tags)
    }

    // ─── NWC connection backup ────────────────────────────────────────
    //
    // Cross-platform NWC URI backup per `NWC_BACKUP_PARITY.md`. iOS
    // and Android both publish to / read from the same flat `d` tag
    // (`nwc-wallet-backup` — no `satori-` prefix, intentional, for
    // cross-platform interop). Content is the raw NWC URI string,
    // NIP-44 v2 encrypted to self.

    const val NWC_BACKUP_D_TAG = "nwc-wallet-backup"

    /** Build + sign a kind-30078 event carrying the encrypted NWC URI. */
    suspend fun createNwcBackupEvent(signer: NostrSigner, uri: String): NostrEvent {
        val encrypted = signer.nip44Encrypt(uri.trim(), signer.pubkeyHex)
        val tags = listOf(
            listOf("d", NWC_BACKUP_D_TAG),
            listOf("client", "Satori"),
            listOf("encryption", "nip44")
        )
        return signer.signEvent(kind = KIND, content = encrypted, tags = tags)
    }

    /**
     * Decrypt a kind-30078 NWC-backup event and return the raw URI.
     * Returns null when the content is empty, decrypt fails, or the
     * plaintext doesn't look like a `nostr+walletconnect://` URI.
     */
    suspend fun decryptNwcBackup(signer: NostrSigner, event: NostrEvent): String? {
        if (event.content.isBlank()) return null
        return try {
            val decrypted = signer.nip44Decrypt(event.content, event.pubkey).trim()
            if (decrypted.startsWith("nostr+walletconnect://", ignoreCase = true)) decrypted else null
        } catch (_: Exception) {
            null
        }
    }

    /** Filter to fetch the user's NWC backup (single addressable event). */
    fun nwcBackupFilter(pubkeyHex: String): Filter = Filter(
        kinds = listOf(KIND),
        authors = listOf(pubkeyHex),
        dTags = listOf(NWC_BACKUP_D_TAG),
        limit = 1
    )
}
