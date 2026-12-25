package io.github.letdown2491.satori.relay

import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.relay.FeedPages.Next
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Asking on when a relay cuts its answer short (#28). */
class FeedPagesTest {
    private val hub = "wss://hub.example"
    private val pages = FeedPages()
    private var sub = "feed-1"
    private var last: Next? = null
    private fun by(author: String, at: Long) = NostrEvent.createUnsigned(author, 1, "", emptyList(), at)

    /** A relay with a post every second that sends the newest [cap]. Returns the times it sent. */
    private fun load(first: Filter, cap: Int, posts: LongRange): List<Long> {
        val got = mutableListOf<Long>()
        pages.onAsked(hub, "feed-1", listOf(first))
        var filter: Filter? = first
        sub = "feed-1"
        while (filter != null) {
            val f = filter
            val answer = posts.filter { it >= (f.since ?: 0) && it <= (f.until ?: Long.MAX_VALUE) }.sortedDescending().take(cap)
            answer.forEach { got += it; pages.onEvent(hub, sub, by("alice", it)) }
            last = pages.next(hub, sub, "more")
            sub = "more"
            filter = (last as? Next.Ask)?.left?.single()
        }
        return got
    }

    @Test fun `everything a relay cut off is asked for, back to where Home was loaded`() {
        val got = load(Filter(authors = listOf("alice"), since = 1_000), cap = 150, posts = 0L..1_400L)
        assertEquals((1_000L..1_400L).toList(), got.distinct().sorted())
    }

    @Test fun `a short answer is the whole answer`() {
        assertEquals(20, load(Filter(authors = listOf("alice")), cap = 500, posts = 1L..20L).size)
        assertEquals(Next.Done, last)
        assertNull(pages.next(hub, "more", "more"))
    }

    @Test fun `one relay can't send without end, even when every post has the same time`() {
        assertEquals(FeedPages.MAX_PAGES * 100, load(Filter(authors = listOf("alice")), cap = 100, posts = 1L..100_000L).size)
        // The rest is known, so the next load can go on from there. Each page repeats one post.
        assertEquals(100_000L - FeedPages.MAX_PAGES * 99, (last as Next.GiveUp).left.single().until)
        sub = "feed-1"
        pages.onAsked(hub, "feed-1", listOf(Filter(authors = listOf("alice"), until = 7)))
        repeat(100) { pages.onEvent(hub, sub, by("alice", 7)) }
        assertEquals(6L, (pages.next(hub, sub, "more") as Next.Ask).left.single().until)
    }

    @Test fun `each group of people goes back from its own oldest post`() {
        pages.onAsked(hub, "feed-1", listOf(Filter(authors = listOf("alice")), Filter(authors = listOf("bob")), Filter(authors = listOf("carol"))))
        for (at in 501L..600L) pages.onEvent(hub, sub, by("alice", at))
        pages.onEvent(hub, sub, by("bob", 5))
        assertEquals(listOf(501L, 5L, null), (pages.next(hub, sub, "more") as Next.Ask).left.map { it.until })
    }

    @Test fun `only the answer it waits for counts`() {
        val first = Filter(authors = listOf("alice"), since = 100)
        pages.onAsked(hub, "feed-2", listOf(first))
        // Left over from the load before
        repeat(100) { pages.onEvent(hub, "feed-backfill-feed-1", by("alice", 150)) }
        assertNull(pages.next(hub, "feed-backfill-feed-1", "more"))
        repeat(100) { pages.onEvent(hub, "feed-2", by("alice", 200)) }
        assertEquals(200L, (pages.next(hub, "feed-2", "more") as Next.Ask).left.single().until)
        // A reconnect repeats the first request while the rest is awaited.
        assertNull(pages.next(hub, "feed-2", "more"))
        assertEquals(Next.Done, pages.next(hub, "more", "more"))
    }

    @Test fun `a post from before the time asked for doesn't end it`() {
        pages.onAsked(hub, "feed-1", listOf(Filter(authors = listOf("alice"), since = 100)))
        for (at in 201L..300L) pages.onEvent(hub, "feed-1", by("alice", at))
        pages.onEvent(hub, "feed-1", by("alice", 3))
        assertEquals(201L, (pages.next(hub, "feed-1", "more") as Next.Ask).left.single().until)
    }
}
