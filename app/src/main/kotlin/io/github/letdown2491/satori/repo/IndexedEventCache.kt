package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrEvent
import java.util.concurrent.ConcurrentHashMap

/**
 * The in-memory event cache, with an index of event IDs by author. Spam checks look up an
 * author's recent notes for many incoming events, and scanning the whole cache for each one
 * used a lot of CPU while loading.
 *
 * Safe to use from several threads. A lookup by author can briefly miss an event that's being
 * added, but never returns one that has been removed.
 */
internal class IndexedEventCache : Iterable<Map.Entry<String, NostrEvent>> {
    private val events = ConcurrentHashMap<String, NostrEvent>()
    private val idsByAuthor = ConcurrentHashMap<String, MutableSet<String>>()

    val values: Collection<NostrEvent> get() = events.values
    val size: Int get() = events.size

    operator fun get(id: String): NostrEvent? = events[id]

    fun containsKey(id: String): Boolean = events.containsKey(id)

    operator fun set(id: String, event: NostrEvent) {
        events[id] = event
        idsByAuthor.compute(event.pubkey) { _, ids ->
            (ids ?: ConcurrentHashMap.newKeySet()).also { it.add(id) }
        }
    }

    fun remove(id: String): NostrEvent? {
        val removed = events.remove(id) ?: return null
        idsByAuthor.computeIfPresent(removed.pubkey) { _, ids ->
            ids.remove(id)
            ids.ifEmpty { null }
        }
        return removed
    }

    fun clear() {
        events.clear()
        idsByAuthor.clear()
    }

    override fun iterator(): Iterator<Map.Entry<String, NostrEvent>> = events.entries.iterator()

    /** The author's cached events that match [filter], without scanning the whole cache. */
    fun byAuthor(pubkey: String, filter: (NostrEvent) -> Boolean = { true }): List<NostrEvent> {
        val ids = idsByAuthor[pubkey] ?: return emptyList()
        return ids.mapNotNull { id -> events[id]?.takeIf(filter) }
    }
}
