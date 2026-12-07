package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.nostr.SignerCancelledException
import io.github.letdown2491.satori.nostr.SignerRejectedException
import io.github.letdown2491.satori.nostr.SignerUnavailableException
import io.github.letdown2491.satori.relay.RelayReply
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonArray

/** The relay operations the editor needs. */
interface ReplaceableEventRelays {
    val indexers: List<String>

    /** Write relays to use when the account has no published relay list. */
    fun configuredWriteRelays(): List<String>

    /** Write relay URLs in a kind 10002 event. */
    fun writeRelaysIn(relayList: NostrEvent): List<String>

    suspend fun query(urls: Collection<String>, filter: Filter): Map<String, RelayReply>

    /** Returns true once at least one of [urls] accepts the event. */
    suspend fun publish(event: NostrEvent, urls: Collection<String>): Boolean
}

/** Newest version of each replaceable event seen on this device. Must survive restarts. */
interface RevisionStore {
    fun newest(address: String): Long?
    fun record(address: String, createdAt: Long)
    fun forget(address: String)
}

sealed interface EditResult {
    /** [privateTags] is null when encrypted content was kept without being decrypted. */
    data class Saved(val event: NostrEvent, val privateTags: List<List<String>>?) : EditResult
    /**
     * [event] is the published version, which already had this change. [privateTags] are its
     * private entries if they were decrypted while checking, otherwise null.
     */
    data class Unchanged(val event: NostrEvent?, val privateTags: List<List<String>>? = null) : EditResult
    data object AlreadyExists : EditResult
    /** Too few relays answered, or they only returned an older version than one already seen. */
    data object CouldNotLoad : EditResult
    /** Nothing is published, and the caller did not ask to create it. */
    data object DoesNotExist : EditResult
    data object CouldNotDecrypt : EditResult
    data object Declined : EditResult
    data object KeptChanging : EditResult
    /** Sent, but no relay confirmed it. */
    data object Unconfirmed : EditResult
    data class Failed(val error: Exception) : EditResult
    /** The account has no key or signer, so it can only browse. */
    data object ReadOnly : EditResult
}

sealed interface NewContent {
    /** Keep the published content byte for byte, including encrypted content. */
    data object Keep : NewContent
    data class Plain(val text: String) : NewContent
    data class Private(val tags: List<List<String>>) : NewContent
}

data class Replacement(val tags: List<List<String>>, val content: NewContent = NewContent.Keep)

/** Thrown by an edit that must create something new. */
class AlreadyExistsException : Exception()

class PrivateTagsUnreadableException(cause: Throwable) : Exception(cause)

/** The published version being edited, or null in [event] when creating a new one. */
class CurrentRevision internal constructor(val event: NostrEvent?, private val signer: NostrSigner) {
    val tags: List<List<String>> get() = event?.tags.orEmpty()
    internal var decrypted: List<List<String>>? = null
        private set

    /** Decrypts the private tags. Throws, rather than returning an empty list, if it can't. */
    suspend fun privateTags(): List<List<String>> {
        decrypted?.let { return it }
        val content = event?.content.orEmpty()
        val result = if (content.isBlank()) emptyList() else try {
            Json.parseToJsonElement(signer.nip44Decrypt(content, signer.pubkeyHex)).jsonArray.map { tag ->
                tag.jsonArray.map { value ->
                    require(value is JsonPrimitive && value.isString) { "Private tag value is not a string" }
                    value.content
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignerRejectedException) {
            throw e
        } catch (e: SignerCancelledException) {
            throw e
        } catch (e: SignerUnavailableException) {
            throw e
        } catch (e: Exception) {
            throw PrivateTagsUnreadableException(e)
        }
        decrypted = result
        return result
    }
}

/**
 * The only place that replaces an existing replaceable or addressable event.
 *
 * Each save starts from the newest published event, never from a local copy of parsed data,
 * so anything the app doesn't understand is kept. It needs answers from most of the account's
 * write relays and most indexers. The event is loaded again after signing, because an external
 * signer can stay open for a long time. Callers update local state only on [EditResult.Saved].
 */
class ReplaceableEventEditor(
    private val relays: ReplaceableEventRelays,
    private val revisions: RevisionStore,
    private val now: () -> Long = { System.currentTimeMillis() / 1000 }
) {
    private val mutex = Mutex()

    /** [answered] holds the relays that finished answering the query for this event. */
    private class Head(val event: NostrEvent?, val answered: List<String>)

    suspend fun edit(
        signer: NostrSigner,
        kind: Int,
        dTag: String? = null,
        create: Boolean = false,
        transform: suspend (CurrentRevision) -> Replacement?
    ): EditResult = mutex.withLock {
        require((kind in 30000..39999) == (dTag != null)) { "Only addressable kinds have a d tag" }
        try {
            repeat(MAX_ATTEMPTS) {
                val head = load(signer.pubkeyHex, kind, dTag) ?: return@withLock EditResult.CouldNotLoad
                if (head.event == null && !create) return@withLock EditResult.DoesNotExist

                val current = CurrentRevision(head.event, signer)
                val replacement = transform(current)
                    ?: return@withLock EditResult.Unchanged(head.event, current.decrypted)
                require(dTag == null || replacement.tags.count { it.firstOrNull() == "d" } == 1 &&
                    listOf("d", dTag) in replacement.tags.map { it.take(2) }) { "The d tag must not change" }

                val content = when (val new = replacement.content) {
                    NewContent.Keep -> head.event?.content.orEmpty()
                    is NewContent.Plain -> new.text
                    is NewContent.Private -> signer.nip44Encrypt(encode(new.tags), signer.pubkeyHex)
                }
                if (head.event?.tags == replacement.tags && head.event.content == content) {
                    val privateTags = (replacement.content as? NewContent.Private)?.tags ?: current.decrypted
                    return@withLock EditResult.Unchanged(head.event, privateTags)
                }
                val createdAt = maxOf(now(), (head.event?.created_at ?: 0L) + 1)
                val signed = signer.signEvent(kind, content, replacement.tags, createdAt)

                val latest = load(signer.pubkeyHex, kind, dTag) ?: return@withLock EditResult.CouldNotLoad
                if (latest.event?.id != head.event?.id) return@repeat

                if (!relays.publish(signed, latest.answered)) return@withLock EditResult.Unconfirmed
                revisions.record(address(signer.pubkeyHex, kind, dTag), signed.created_at)
                val privateTags = (replacement.content as? NewContent.Private)?.tags
                    ?: current.decrypted
                    ?: emptyList<List<String>>().takeIf { content.isBlank() }
                return@withLock EditResult.Saved(signed, privateTags)
            }
            EditResult.KeptChanging
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignerRejectedException) {
            EditResult.Declined
        } catch (e: SignerCancelledException) {
            EditResult.Declined
        } catch (e: AlreadyExistsException) {
            EditResult.AlreadyExists
        } catch (e: PrivateTagsUnreadableException) {
            EditResult.CouldNotDecrypt
        } catch (e: Exception) {
            EditResult.Failed(e)
        }
    }

    /** Call after the user deletes an event, so its absence is expected. */
    fun onDeleted(pubkey: String, kind: Int, dTag: String) = revisions.forget(address(pubkey, kind, dTag))

    /** Returns null unless the newest version, or its absence, is established. */
    private suspend fun load(pubkey: String, kind: Int, dTag: String?): Head? {
        val relayLists = relays.query(relays.indexers, filter(pubkey, KIND_RELAY_LIST, null))
        if (!hasMajority(relays.indexers, relayLists)) return null
        val (relayListKnown, relayList) = newest(relayLists, pubkey, KIND_RELAY_LIST, null)
        if (!relayListKnown) return null

        val writeRelays = (relayList?.let { relays.writeRelaysIn(it) } ?: relays.configuredWriteRelays())
            .distinct()
        if (writeRelays.isEmpty()) return null

        val replies = relays.query((writeRelays + relays.indexers).distinct(), filter(pubkey, kind, dTag))
        if (!hasMajority(writeRelays, replies) || !hasMajority(relays.indexers, replies)) return null
        val (known, event) = newest(replies, pubkey, kind, dTag)
        return if (known) Head(event, replies.filterValues { it.complete }.keys.toList()) else null
    }

    /** First value is false when relays only have something older than a version already seen. */
    private fun newest(
        replies: Map<String, RelayReply>,
        pubkey: String,
        kind: Int,
        dTag: String?
    ): Pair<Boolean, NostrEvent?> {
        val event = replies.values.flatMap { it.events }
            .filter { it.pubkey == pubkey && it.kind == kind && (dTag == null || dTagOf(it) == dTag) }
            // NIP-01: on a tie, the lowest ID wins.
            .minWithOrNull(compareByDescending<NostrEvent> { it.created_at }.thenBy { it.id })
        val address = address(pubkey, kind, dTag)
        val seen = revisions.newest(address)
        if (seen != null && (event == null || event.created_at < seen)) return false to null
        if (event != null) revisions.record(address, event.created_at)
        return true to event
    }

    private fun hasMajority(urls: List<String>, replies: Map<String, RelayReply>): Boolean =
        urls.isNotEmpty() && urls.count { replies[it]?.complete == true } > urls.size / 2

    private fun filter(pubkey: String, kind: Int, dTag: String?): Filter =
        if (dTag == null) Filter(kinds = listOf(kind), authors = listOf(pubkey), limit = 1)
        else Filter(kinds = listOf(kind), authors = listOf(pubkey), dTags = listOf(dTag), limit = 1)

    private fun encode(tags: List<List<String>>): String = buildJsonArray {
        for (tag in tags) add(buildJsonArray { for (value in tag) add(JsonPrimitive(value)) })
    }.toString()

    companion object {
        private const val KIND_RELAY_LIST = 10002
        private const val MAX_ATTEMPTS = 3

        fun address(pubkey: String, kind: Int, dTag: String?): String = "$kind:$pubkey:${dTag.orEmpty()}"

        private fun dTagOf(event: NostrEvent): String =
            event.tags.firstOrNull { it.firstOrNull() == "d" }?.getOrNull(1).orEmpty()
    }
}
