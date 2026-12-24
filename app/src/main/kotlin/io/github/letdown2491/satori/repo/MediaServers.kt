package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Blossom
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.relay.RelayConfig
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.relay.RelayReply

/**
 * What the image loader needs to find a picture elsewhere (#82): who posted each picture on
 * screen, and where their media servers are. The image loader belongs to the app and the relays
 * to the signed-in session, so the session sets [lookup].
 */
object MediaServers {
    private const val AUTHORS_KEPT = 2000
    private val authors = lru<String>(AUTHORS_KEPT)

    /** The session's way to read someone's media servers, or null with no session. */
    @Volatile var lookup: (suspend (pubkey: String) -> List<String>)? = null

    fun noteAuthor(url: String, pubkey: String) {
        synchronized(authors) { authors[url] = pubkey }
    }

    fun authorOf(url: String): String? = synchronized(authors) { authors[url] }

    suspend fun of(pubkey: String): List<String> = lookup?.invoke(pubkey) ?: emptyList()
}

/**
 * Someone's media servers, from their newest kind 10063 list on their own relays and the
 * indexers, as desktop reads them. Kept ten minutes for at most [KEPT] people.
 */
class MediaServerLookup(
    private val relayListRepo: RelayListRepository,
    private val now: () -> Long = System::currentTimeMillis,
    private val query: suspend (relays: List<String>, filter: Filter) -> Map<String, RelayReply>,
) {
    constructor(relayPool: RelayPool, relayListRepo: RelayListRepository) : this(
        relayListRepo, query = { relays, filter -> relayPool.query(relays, filter, timeoutMs = QUERY_TIMEOUT_MS) }
    )

    private val kept = lru<Pair<List<String>, Long>>(KEPT)

    suspend fun serversOf(pubkey: String): List<String> {
        synchronized(kept) { kept[pubkey] }?.let { (servers, at) -> if (now() - at < KEPT_FOR_MS) return servers }
        val relays = (relayListRepo.getWriteRelays(pubkey).orEmpty().take(OWN_RELAYS) + RelayConfig.DEFAULT_INDEXER_RELAYS).distinct()
        val filter = Filter(kinds = listOf(Blossom.KIND_SERVER_LIST), authors = listOf(pubkey), limit = 1)
        val replies = query(relays, filter).values
        val newest = replies.flatMap { it.events }
            .filter { it.pubkey == pubkey && it.kind == Blossom.KIND_SERVER_LIST }
            .maxByOrNull { it.created_at }
        val servers = newest?.let(Blossom::parseServerList).orEmpty()
        // With no answer at all, as when offline, it isn't known that they have none.
        if (newest != null || replies.any { it.complete }) synchronized(kept) { kept[pubkey] = servers to now() }
        return servers
    }

    private companion object {
        const val KEPT = 500
        const val KEPT_FOR_MS = 10 * 60 * 1000L
        const val OWN_RELAYS = 4
        const val QUERY_TIMEOUT_MS = 5_000L
    }
}
