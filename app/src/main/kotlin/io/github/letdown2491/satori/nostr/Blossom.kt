package io.github.letdown2491.satori.nostr

import java.security.MessageDigest
import java.util.Base64

object Blossom {
    const val KIND_SERVER_LIST = 10063
    const val KIND_AUTH = 24242
    const val DEFAULT_SERVER = "https://blossom.primal.net"

    fun parseServerList(event: NostrEvent): List<String> {
        return event.tags.mapNotNull { tag ->
            if (tag.size >= 2 && tag[0] == "server") tag[1] else null
        }
    }

    fun buildServerListTags(urls: List<String>): List<List<String>> {
        return urls.map { listOf("server", it) }
    }

    fun sha256Hex(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(data).toHex()
    }

    /** What a token allows (BUD-11): `media` for /media and `upload` for /upload. */
    enum class AuthAction(val tagValue: String) {
        UPLOAD("upload"),
        MEDIA("media")
    }

    fun createUploadAuth(
        privkey: ByteArray,
        pubkey: ByteArray,
        sha256Hex: String
    ): List<String> = createAuthHeaders(privkey, pubkey, sha256Hex, AuthAction.UPLOAD)

    fun createMediaAuth(
        privkey: ByteArray,
        pubkey: ByteArray,
        sha256Hex: String
    ): List<String> = createAuthHeaders(privkey, pubkey, sha256Hex, AuthAction.MEDIA)

    private fun createAuthHeaders(
        privkey: ByteArray,
        pubkey: ByteArray,
        sha256Hex: String,
        action: AuthAction
    ): List<String> {
        val event = NostrEvent.create(
            privkey = privkey,
            pubkey = pubkey,
            kind = KIND_AUTH,
            content = "Upload",
            tags = authTags(sha256Hex, action),
            createdAt = authCreatedAt()
        )
        return authHeaders(event)
    }

    suspend fun createUploadAuth(
        signer: NostrSigner,
        sha256Hex: String
    ): List<String> = createAuthHeaders(signer, sha256Hex, AuthAction.UPLOAD)

    suspend fun createMediaAuth(
        signer: NostrSigner,
        sha256Hex: String
    ): List<String> = createAuthHeaders(signer, sha256Hex, AuthAction.MEDIA)

    private suspend fun createAuthHeaders(
        signer: NostrSigner,
        sha256Hex: String,
        action: AuthAction
    ): List<String> {
        val event = signer.signEvent(
            kind = KIND_AUTH,
            content = "Upload",
            tags = authTags(sha256Hex, action),
            createdAt = authCreatedAt()
        )
        return authHeaders(event)
    }

    internal fun authTags(sha256Hex: String, action: AuthAction): List<List<String>> {
        // Long enough for a big video on a slow connection to more than one server. The token is
        // only good for this file.
        val expiration = (System.currentTimeMillis() / 1000 + 30 * 60).toString()
        return listOf(
            listOf("t", action.tagValue),
            listOf("x", sha256Hex),
            listOf("expiration", expiration)
        )
    }

    /** BUD-11 requires a time in the past, so allow for small clock differences. */
    internal fun authCreatedAt(): Long = System.currentTimeMillis() / 1000 - 10

    /**
     * The same signed token in both encodings, in the order to try them. BUD-11 requires URL-safe
     * base64 without padding, but many servers, such as Primal and those built on khatru, only
     * read standard base64, and every server we tested reads that.
     */
    internal fun authHeaders(event: NostrEvent): List<String> {
        val json = event.toJson().toByteArray(Charsets.UTF_8)
        return listOf(Base64.getEncoder(), Base64.getUrlEncoder().withoutPadding())
            .map { "Nostr " + it.encodeToString(json) }
            .distinct()
    }
}
