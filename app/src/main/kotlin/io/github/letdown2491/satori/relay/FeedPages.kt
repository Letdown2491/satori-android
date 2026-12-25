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
    /** What to do after an answer. */
    sealed interface Next {
        /** What the relay hasn't sent yet. */
        val left: List<Filter>
        /** It was cut short: ask for [left]. */
        class Ask(override val left: List<Filter>) : Next
        /** The relay has sent everything. */
        data object Done : Next { override val left = emptyList<Filter>() }
        /** There may be more, but this is enough for one load. */
        class GiveUp(override val left: List<Filter>) : Next
    }

    /** [subId]: the request this page answers. A repeated or older one doesn't count. */
    private class Page(val subId: String, val filters: List<Filter>, val number: Int) {
        val authors = filters.map { it.authors.orEmpty().toHashSet() }
        val oldest = arrayOfNulls<Long>(filters.size)
        var events = 0
    }

    private val pages = HashMap<String, Page>()

    @Synchronized fun onAsked(relay: String, subId: String, filters: List<Filter>) { pages[relay] = Page(subId, filters, 1) }

    @Synchronized fun onEvent(relay: String, subId: String, event: NostrEvent) {
        val page = pages[relay]?.takeIf { it.subId == subId } ?: return
        var asked = false
        for ((i, filter) in page.filters.withIndex()) {
            // Some relays ignore the times, and those posts say nothing about how far this goes.
            if (event.pubkey !in page.authors[i] || event.created_at < (filter.since ?: 0) ||
                event.created_at > (filter.until ?: Long.MAX_VALUE)) continue
            asked = true
            page.oldest[i] = minOf(page.oldest[i] ?: Long.MAX_VALUE, event.created_at)
        }
        if (asked) page.events++
    }

    /** [relay] finished answering [subId]. What comes next is asked as [nextSubId]. Null if this wasn't awaited. */
    @Synchronized fun next(relay: String, subId: String, nextSubId: String): Next? {
        val page = pages[relay]?.takeIf { it.subId == subId } ?: return null
        pages.remove(relay)
        if (page.events < LONG_ANSWER) return Next.Done
        val older = page.filters.mapIndexed { i, filter ->
            // From the oldest post on, that one included: others can have the same time.
            val oldest = page.oldest[i] ?: return@mapIndexed filter
            filter.copy(until = if (oldest == filter.until) oldest - 1 else oldest)
        }.filter { (it.until ?: Long.MAX_VALUE) >= (it.since ?: 0) }
        if (older.isEmpty()) return Next.Done
        if (page.number >= MAX_PAGES) return Next.GiveUp(older)
        pages[relay] = Page(nextSubId, older, page.number + 1)
        return Next.Ask(older)
    }

    companion object {
        /** An answer this long may have been cut short. Relays' limits are rarely lower. */
        const val LONG_ANSWER = 100
        /** So one relay can't send the whole week again and again. */
        const val MAX_PAGES = 10
    }
}
