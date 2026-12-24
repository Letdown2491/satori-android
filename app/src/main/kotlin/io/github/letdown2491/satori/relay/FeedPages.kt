package io.github.letdown2491.satori.relay

import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.NostrEvent

/**
 * Finds out which relays cut their answer short, and what to ask them for next (#28).
 *
 * A relay sends at most a few hundred posts per request, the newest first, and then says it's
 * done, the same as when it has no more. So after a long answer it's asked for what came before,
 * until an answer is short.
 */
class FeedPages {
    private class Page(val filters: List<Filter>, val number: Int) {
        val authors = filters.map { it.authors.orEmpty().toHashSet() }
        val oldest = arrayOfNulls<Long>(filters.size)
        var events = 0
    }

    private val pages = HashMap<String, Page>()

    @Synchronized fun onAsked(relay: String, filters: List<Filter>) { pages[relay] = Page(filters, 1) }

    @Synchronized fun onEvent(relay: String, event: NostrEvent) {
        val page = pages[relay] ?: return
        page.events++
        for (i in page.filters.indices) {
            if (event.pubkey in page.authors[i]) page.oldest[i] = minOf(page.oldest[i] ?: Long.MAX_VALUE, event.created_at)
        }
    }

    /** [relay] finished answering. Returns what to ask it for next, or null once it has sent everything. */
    @Synchronized fun next(relay: String): List<Filter>? {
        val page = pages.remove(relay) ?: return null
        if (page.events < LONG_ANSWER || page.number >= MAX_PAGES) return null
        val older = page.filters.mapIndexed { i, filter ->
            // From the oldest post on, that one included: others can have the same time.
            val oldest = page.oldest[i] ?: return@mapIndexed filter
            filter.copy(until = if (oldest == filter.until) oldest - 1 else oldest)
        }.filter { (it.until ?: Long.MAX_VALUE) >= (it.since ?: 0) }
        if (older.isEmpty()) return null
        pages[relay] = Page(older, page.number + 1)
        return older
    }

    companion object {
        /** An answer this long may have been cut short. Relays' limits are rarely lower. */
        const val LONG_ANSWER = 100
        /** So one relay can't send the whole week again and again. Load more goes further back. */
        const val MAX_PAGES = 5
    }
}
