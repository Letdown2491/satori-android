package io.github.letdown2491.satori.relay

import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.NostrEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Asking on when a relay cuts its answer short (#28). */
class FeedPagesTest {
    private val hub = "wss://hub.example"
    private val pages = FeedPages()
    private fun by(author: String, at: Long) = NostrEvent.createUnsigned(author, 1, "", emptyList(), at)

    /** A relay with a post every second that sends the newest [cap]. Returns the times it sent. */
    private fun load(first: Filter, cap: Int, posts: LongRange): List<Long> {
        val got = mutableListOf<Long>()
        pages.onAsked(hub, listOf(first))
        var filter: Filter? = first
        while (filter != null) {
            val f = filter
            val answer = posts.filter { it >= (f.since ?: 0) && it <= (f.until ?: Long.MAX_VALUE) }.sortedDescending().take(cap)
            answer.forEach { got += it; pages.onEvent(hub, by("alice", it)) }
            filter = pages.next(hub)?.single()
        }
        return got
    }

    @Test fun `everything a relay cut off is asked for, back to where Home was loaded`() {
        val got = load(Filter(authors = listOf("alice"), since = 1_000), cap = 150, posts = 0L..1_400L)
        assertEquals((1_000L..1_400L).toList(), got.distinct().sorted())
    }

    @Test fun `a short answer is the whole answer`() {
        assertEquals(20, load(Filter(authors = listOf("alice")), cap = 500, posts = 1L..20L).size)
        assertNull(pages.next(hub))
    }

    @Test fun `one relay can't send without end, even when every post has the same time`() {
        assertEquals(FeedPages.MAX_PAGES * 100, load(Filter(authors = listOf("alice")), cap = 100, posts = 1L..100_000L).size)
        pages.onAsked(hub, listOf(Filter(authors = listOf("alice"), until = 7)))
        repeat(100) { pages.onEvent(hub, by("alice", 7)) }
        assertEquals(6L, pages.next(hub)!!.single().until)
    }

    @Test fun `each group of people goes back from its own oldest post`() {
        pages.onAsked(hub, listOf(Filter(authors = listOf("alice")), Filter(authors = listOf("bob")), Filter(authors = listOf("carol"))))
        for (at in 501L..600L) pages.onEvent(hub, by("alice", at))
        pages.onEvent(hub, by("bob", 5))
        assertEquals(listOf(501L, 5L, null), pages.next(hub)!!.map { it.until })
    }
}
