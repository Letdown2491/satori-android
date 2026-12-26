package io.github.letdown2491.satori.nostr

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.bouncycastle.crypto.digests.Blake3Digest
import java.io.ByteArrayOutputStream

/**
 * Zaps in Scruple eCash, as proposed in https://github.com/nostr-protocol/nips/pull/2579 and used
 * by Scroop. The zap event itself carries the money: an eCash token only the recipient can spend.
 *
 * Kind 10022 says how someone takes these zaps: their wallet's key and the mints they use.
 * Kind 9322 is one zap. Amounts are in grains; 1 XSL is 100,000,000 grains.
 */
object NipScruple {
    const val KIND_CONFIG = 10022
    const val KIND_ZAP = 9322

    private const val KEY_LENGTH = 166
    private const val TOKEN_PREFIX = "scashA"
    private val CONTEXT_DOMAIN = "scruple-nostr-tip-v1".toByteArray()

    @Serializable
    data class Mint(val id: String, val url: String)

    @Serializable
    data class Config(
        val pubkey: String,
        val previousPubkeys: List<String> = emptyList(),
        val mints: List<Mint>,
        val relays: List<String> = emptyList()
    )

    data class Zap(
        val id: String,
        val sender: String,
        val createdAt: Long,
        val token: String,
        val recipient: String,
        val mintId: String,
        val eventId: String?,
        val aTag: String?,
        val message: String,
        val salt: String?
    )

    /** What a zap is for. With neither an event nor an address it's for the person. */
    @Serializable
    data class Target(val recipient: String, val eventId: String? = null, val aTag: String? = null, val kind: Int? = null) {
        /** What buttons watch to show that this zap is on its way. */
        val progressKey: String get() = eventId ?: aTag ?: recipient

        companion object {
            fun of(event: NostrEvent) = Target(event.pubkey, eventId = event.id, kind = event.kind)
        }
    }

    /** One note inside a token. [lockedTo] is null unless only that wallet key can spend it. */
    data class Note(val amount: Long, val lockedTo: String?, val locktime: Long)

    fun parseConfig(event: NostrEvent): Config? {
        if (event.kind != KIND_CONFIG) return null
        val key = event.tags.firstOrNull { it.size >= 2 && it[0] == "pubkey" }?.get(1)?.let(::walletKey) ?: return null
        val mints = event.tags.mapNotNull(::mintOf).distinctBy { it.id }
        if (mints.isEmpty()) return null
        return Config(
            pubkey = key,
            previousPubkeys = event.tags.filter { it.size >= 2 && it[0] == "pubkey_prev" }
                .mapNotNull { walletKey(it[1]) }.filter { it != key }.distinct(),
            mints = mints,
            relays = event.tags.filter { it.size >= 2 && it[0] == "relay" }
                .map { it[1].trim().trimEnd('/') }.filter { it.startsWith("wss://") || it.startsWith("ws://") }.distinct()
        )
    }

    /** The older way to say the same, inside a kind 0 profile. */
    fun parseProfile(profile: JsonObject): Config? {
        fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val key = profile.text("scruple_pk")?.let(::walletKey) ?: return null
        val mints = (profile["scruple_mints"] as? JsonArray).orEmpty().mapNotNull { entry ->
            val mint = entry as? JsonObject ?: return@mapNotNull null
            mintOf(listOf("mint", mint.text("fed_id") ?: return@mapNotNull null, mint.text("url") ?: return@mapNotNull null))
        }.distinctBy { it.id }
        return if (mints.isEmpty()) null else Config(pubkey = key, mints = mints)
    }

    /**
     * The tags of a kind 10022 event that takes zaps with [pubkey]. A key another wallet left there
     * becomes a previous key, and mints, relays and tags this app doesn't know are kept.
     */
    fun turnOn(current: List<List<String>>, pubkey: String, mints: List<Mint>): List<List<String>> {
        val key = pubkey.lowercase()
        val previous = keysIn(current).filter { it != key }
        val listed = current.mapNotNull(::mintOf)
        // Only this wallet's own mints: a zap from a mint it hasn't joined couldn't be received.
        val ours = mints.map { mint -> listed.firstOrNull { it.id == mint.id } ?: mint }
        return listOf(listOf("pubkey", key)) + previous.map { listOf("pubkey_prev", it) } +
            ours.map { listOf("mint", it.id, it.url) } + current.filter { it.firstOrNull() !in MANAGED_TAGS }
    }

    /** Stops taking zaps. Without an active key or a mint, apps no longer offer them. */
    fun turnOff(current: List<List<String>>): List<List<String>> =
        keysIn(current).map { listOf("pubkey_prev", it) } + current.filter { it.firstOrNull() !in MANAGED_TAGS }

    private val MANAGED_TAGS = setOf("pubkey", "pubkey_prev", "mint")

    private fun keysIn(tags: List<List<String>>): List<String> =
        tags.filter { it.size >= 2 && (it[0] == "pubkey" || it[0] == "pubkey_prev") }.mapNotNull { walletKey(it[1]) }.distinct()

    fun buildZapTags(token: String, target: Target, mint: Mint, amount: Long, salt: String, relayHint: String?): List<List<String>> =
        buildList {
            add(listOf("scash", token))
            add(listOf("salt", salt))
            add(listOf("p", target.recipient))
            add(listOf("u", mint.id, mint.url))
            add(listOf("amount", amount.toString()))
            target.eventId?.let { add(listOfNotNull("e", it, relayHint)) }
            target.aTag?.let { add(listOf("a", it)) }
            target.kind?.let { add(listOf("k", it.toString())) }
        }

    /** Only reads the event. The token inside still has to be checked and claimed. */
    fun parseZap(event: NostrEvent): Zap? {
        if (event.kind != KIND_ZAP) return null
        fun tag(name: String) = event.tags.firstOrNull { it.size >= 2 && it[0] == name }?.get(1)
        val salt = tag("salt")?.trim()?.lowercase()
        if (salt != null && !salt.isHexOf(64)) return null
        return Zap(
            id = event.id,
            sender = event.pubkey,
            createdAt = event.created_at,
            token = tag("scash")?.takeIf { it.startsWith(TOKEN_PREFIX) } ?: return null,
            recipient = tag("p")?.lowercase()?.takeIf { it.isHexOf(64) } ?: return null,
            mintId = tag("u")?.lowercase()?.takeIf { it.isHexOf(64) } ?: return null,
            eventId = tag("e")?.lowercase()?.takeIf { it.isHexOf(64) },
            aTag = tag("a"),
            message = event.content,
            salt = salt
        )
    }

    /**
     * The hash that ties a token to who sent it, to whom and for what. The sender works it into the
     * token's secrets, so nobody can copy the token into an event of their own.
     */
    fun contextHash(sender: String, target: Target): String {
        val out = ByteArrayOutputStream()
        fun text(value: String?) {
            val bytes = value.orEmpty().toByteArray()
            repeat(4) { out.write(bytes.size ushr (8 * it)) }
            out.write(bytes)
        }
        out.write(CONTEXT_DOMAIN)
        out.write(sender.hexToByteArray())
        out.write(target.recipient.hexToByteArray())
        text(target.eventId)
        text(target.aTag)
        val data = out.toByteArray()
        return ByteArray(32).also { hash ->
            Blake3Digest(256).apply { update(data, 0, data.size) }.doFinal(hash, 0)
        }.toHex()
    }

    /**
     * The grains [walletKey] can claim, or null if the token isn't theirs for good. A note with a
     * locktime could still be taken back by its sender, so it doesn't count.
     *
     * A token has to hold exactly one note, as the SDK makes them. The SDK knows a token by its first
     * note, so a copy of someone's zap with another note added would keep the real one from ever
     * being claimed.
     */
    fun claimable(notes: List<Note>, walletKey: String): Long? {
        val note = notes.singleOrNull() ?: return null
        if (note.lockedTo?.lowercase() != walletKey.lowercase() || note.locktime != 0L) return null
        return note.amount.takeIf { it > 0 }
    }

    /** An address a mint can be reached at, or null. Plain http is only safe for an onion address. */
    fun mintUrl(text: String): String? {
        val typed = text.trim().trimEnd('/')
        val url = if ("://" in typed) typed else "https://$typed"
        val uri = try { java.net.URI(url) } catch (_: Exception) { return null }
        val host = uri.host ?: return null
        val safe = uri.scheme == "https" || (uri.scheme == "http" && host.endsWith(".onion"))
        return url.takeIf { safe && '.' in host && uri.userInfo == null && uri.query == null && uri.fragment == null }
    }

    private fun mintOf(tag: List<String>): Mint? {
        if (tag.size < 3 || tag[0] != "mint") return null
        val id = tag[1].trim().lowercase().takeIf { it.isHexOf(64) } ?: return null
        return Mint(id, mintUrl(tag[2]) ?: return null)
    }

    private fun walletKey(text: String): String? = text.trim().lowercase().takeIf { it.isHexOf(KEY_LENGTH) }

    private fun String.isHexOf(length: Int) = this.length == length && all { it in '0'..'9' || it in 'a'..'f' }
}
