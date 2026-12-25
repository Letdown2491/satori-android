package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.relay.FeedPages
import io.github.letdown2491.satori.repo.FeedCoverage
import io.github.letdown2491.satori.util.Foreground
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home stops asking in the background and carries on after (#87). */
class FeedLoadTest {
    private val hub = "wss://hub.example"
    private val alice = "a".repeat(64)
    private val foreground = Foreground().apply { entered() }
    private val coverage = FeedCoverage(null)
    private val asked = ArrayDeque<List<Filter>>()
    private val sent = mutableListOf<Long>()
    private var closed = 0
    private var loads = 0

    /** Starts a load at [now], as Home does, and returns it. */
    private fun start(now: Long): FeedLoad {
        val id = "feed-${++loads}"
        asked.clear()
        coverage.startLoad(id, now)
        val filters = coverage.spans(hub, alice, from = 1).map { Filter(authors = listOf(alice), since = it.since, until = it.until) }
        return FeedLoad(id, "rest-$id", coverage, foreground, { _, left -> asked += left }, { closed++ }, {}).also {
            it.onAsked(hub, listOf(alice), filters)
            answer(it, id, filters, now)
        }
    }

    /** The relay has a post every second until [now], and sends the newest [CAP] each filter asks for. */
    private fun answer(load: FeedLoad, subId: String, filters: List<Filter>, now: Long) {
        for (filter in filters) {
            val to = minOf(filter.until ?: now, now)
            for (at in to downTo maxOf(filter.since!!, to - CAP + 1)) {
                sent += at
                load.onEvent(hub, subId, NostrEvent.createUnsigned(alice, 1, "", emptyList(), at))
            }
        }
        load.onAnswered(hub, subId)
    }

    private fun FeedLoad.finish(now: Long) {
        while (asked.isNotEmpty()) answer(this, restSubId, asked.removeFirst(), now)
    }

    @Test fun `nothing more is asked for once the app is in the background`() {
        foreground.left()
        start(now = 10_000)
        assertTrue(asked.isEmpty())
        assertEquals(1, closed)
    }

    @Test fun `a request sent just as the app leaves is closed again`() {
        val load = FeedLoad("feed", "rest", coverage, foreground, { _, _ -> foreground.left() }, { closed++ }, {})
        load.onAsked(hub, listOf(alice), listOf(Filter(authors = listOf(alice), since = 1)))
        for (at in 1L..CAP) load.onEvent(hub, "feed", NostrEvent.createUnsigned(alice, 1, "", emptyList(), at + 500))
        load.onAnswered(hub, "feed")
        assertEquals(1, closed)
    }

    @Test fun `coming back carries on without missing or repeating posts`() {
        val first = start(now = 2_000)
        foreground.left()
        first.finish(now = 2_000)
        val before = sent.size
        foreground.entered()
        start(now = 2_100).finish(now = 2_100)
        assertEquals((1L..2_100L).toList(), sent.distinct().sorted())
        // Only the margin for clocks, and the post each page starts from, come twice.
        val repeated = sent.size - sent.distinct().size
        assertTrue("$repeated repeated", repeated <= FeedCoverage.MARGIN_SECS + 2 * FeedPages.MAX_PAGES)
        assertEquals(2 * CAP.toInt(), before)
    }

    @Test fun `a relay with more than one load takes is carried on by the next, not asked for it all again`() {
        start(now = 5_000).finish(now = 5_000)
        assertEquals(FeedPages.MAX_PAGES * CAP.toInt(), sent.size)
        val oldest = sent.min()
        sent.clear()
        start(now = 5_010).finish(now = 5_010)
        // Everything it sends is new or older, apart from the margin for clocks.
        assertTrue(sent.all { it >= 5_000 - FeedCoverage.MARGIN_SECS || it <= oldest })
        assertTrue(sent.min() < oldest)
        repeat(5) { start(now = 5_010).finish(now = 5_010) }
        assertEquals(1L, sent.min())
        assertTrue((1L..oldest).all(sent.toHashSet()::contains))
    }

    private companion object { const val CAP = 200L }
}
