package io.github.letdown2491.satori.relay

import io.github.letdown2491.satori.nostr.NostrEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** One relay's answer. Only a [complete] reply (EOSE) says anything about missing events. */
data class RelayReply(val events: List<NostrEvent>, val complete: Boolean)

/** Collects the answers to a single query, kept separate for each relay. */
internal class RelayQuery(urls: Collection<String>) {
    private val lock = Any()
    private val waiting = urls.toMutableSet()
    private val events = urls.associateWith { mutableListOf<NostrEvent>() }
    private val completed = mutableSetOf<String>()
    private val done = CompletableDeferred<Unit>()

    init {
        if (waiting.isEmpty()) done.complete(Unit)
    }

    fun onEvent(url: String, event: NostrEvent) {
        synchronized(lock) { if (url in waiting) events[url]?.add(event) }
    }

    fun onComplete(url: String) = finish(url, complete = true)

    /** The relay refused the query or could not be asked. */
    fun onFailed(url: String) = finish(url, complete = false)

    private fun finish(url: String, complete: Boolean) {
        synchronized(lock) {
            if (!waiting.remove(url)) return
            if (complete) completed.add(url)
            if (waiting.isEmpty()) done.complete(Unit)
        }
    }

    suspend fun await(timeoutMs: Long): Map<String, RelayReply> {
        withTimeoutOrNull(timeoutMs) { done.await() }
        return synchronized(lock) {
            events.mapValues { (url, found) -> RelayReply(found.toList(), url in completed) }
        }
    }
}
