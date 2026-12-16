package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrEvent
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * The in-memory event cache, with an index of event IDs by author so lookups by author don't scan
 * the whole cache.
 *
 * It holds at most [capacity] events (#41). Past that, the events added longest ago go first, but
 * an event read since it was added gets one more turn, and an event [keep] says is still in use
 * (your own, or one a feed shows) is never dropped. If everything is in use, the cache grows
 * rather than dropping any. [onEvict] hears about each event dropped.
 *
 * Safe to use from several threads. A lookup by author can briefly miss an event that's being
 * added, but never returns one that has been removed.
 */
internal class IndexedEventCache(
    private val capacity: Int = Int.MAX_VALUE,
    private val keep: (NostrEvent) -> Boolean = { false },
    private val onEvict: (NostrEvent) -> Unit = {},
) : Iterable<Map.Entry<String, NostrEvent>> {
    private val events = ConcurrentHashMap<String, NostrEvent>()
    private val idsByAuthor = ConcurrentHashMap<String, MutableSet<String>>()

    /** Event IDs in the order they were added. Removed IDs are skipped when they come up. */
    private val order = ConcurrentLinkedQueue<String>()
    private val queued = AtomicInteger() // order.size is a walk of the whole queue

    /** Events read since they were added or last given another turn. */
    private val used = ConcurrentHashMap.newKeySet<String>()

    /** One thread trims at a time; the others carry on, since it catches up with them. */
    private val trimming = AtomicBoolean(false)

    val values: Collection<NostrEvent> get() = events.values
    val size: Int get() = events.size

    operator fun get(id: String): NostrEvent? = events[id]?.also {
        if (capacity != Int.MAX_VALUE) used.add(id)
    }

    fun containsKey(id: String): Boolean = events.containsKey(id)

    operator fun set(id: String, event: NostrEvent) {
        if (events.put(id, event) == null) enqueue(id)
        idsByAuthor.compute(event.pubkey) { _, ids ->
            (ids ?: ConcurrentHashMap.newKeySet()).also { it.add(id) }
        }
        if (events.size > capacity || queued.get() > events.size * 2 + SLACK) trim()
    }

    fun remove(id: String): NostrEvent? {
        val removed = events.remove(id) ?: return null
        used.remove(id)
        unindex(removed)
        return removed
    }

    fun clear() {
        events.clear()
        idsByAuthor.clear()
        order.clear()
        queued.set(0)
        used.clear()
    }

    override fun iterator(): Iterator<Map.Entry<String, NostrEvent>> = events.entries.iterator()

    /** The author's cached events that match [filter], without scanning the whole cache. */
    fun byAuthor(pubkey: String, filter: (NostrEvent) -> Boolean = { true }): List<NostrEvent> {
        val ids = idsByAuthor[pubkey] ?: return emptyList()
        return ids.mapNotNull { id -> events[id]?.takeIf(filter) }
    }

    internal fun queuedForTest(): Int = queued.get()

    private fun enqueue(id: String) {
        order.add(id)
        queued.incrementAndGet()
    }

    private fun dequeue(): String? = order.poll()?.also { queued.decrementAndGet() }

    private fun unindex(event: NostrEvent) {
        idsByAuthor.computeIfPresent(event.pubkey) { _, ids ->
            ids.remove(event.id)
            ids.ifEmpty { null }
        }
    }

    /**
     * Drops events until the cache fits, and forgets removed IDs in the queue. It looks at a
     * limited number of IDs each time, so a cache full of events in use costs little per event
     * added and never loops. Each event read since its last turn goes to the back once.
     */
    private fun trim() {
        if (!trimming.compareAndSet(false, true)) return
        try {
            var budget = minOf(queued.get(), MAX_LOOKS)
            while ((events.size > capacity || queued.get() > events.size * 2 + SLACK) && budget-- > 0) {
                val id = dequeue() ?: break
                val event = events[id] ?: continue // removed already
                if (events.size <= capacity || used.remove(id) || keep(event)) {
                    enqueue(id)
                    continue
                }
                if (events.remove(id, event)) {
                    unindex(event)
                    onEvict(event)
                } else if (events.containsKey(id)) {
                    enqueue(id) // replaced while we looked: keep it in the queue
                }
            }
        } finally {
            trimming.set(false)
        }
    }

    private companion object {
        /** The most queue entries one trim looks at. */
        const val MAX_LOOKS = 1024

        /** Removed IDs the queue may hold before a trim clears them. */
        const val SLACK = 256
    }
}
