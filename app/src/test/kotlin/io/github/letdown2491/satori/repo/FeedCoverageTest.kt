package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.repo.FeedCoverage.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FeedCoverageTest {
    @get:Rule val folder = TemporaryFolder()
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)
    private val file by lazy { folder.root.resolve("coverage") }

    private fun FeedCoverage.load(at: Long, vararg asked: Pair<String, List<String>>, answered: List<String>) {
        startLoad("feed-$at", at)
        asked.forEach { (relay, authors) -> onAsked(relay, authors) }
        answered.forEach { onAnswered(it, "feed-$at") }
    }

    /** The one time to ask from, or null for all the way back. */
    private fun FeedCoverage.since(relay: String, author: String): Long? = spans(relay, author, from = 0).single().since.takeIf { it != 0L }

    @Test fun `a slow relay is asked again for what it never sent`() {
        val coverage = FeedCoverage(null)
        coverage.load(1_000, "fast" to listOf(alice), "slow" to listOf(alice), answered = listOf("fast"))
        assertEquals(1_000L - FeedCoverage.MARGIN_SECS, coverage.since("fast", alice))
        assertNull(coverage.since("slow", alice))
        // It answered once, then missed a load: only what it sent counts.
        coverage.load(2_000, "slow" to listOf(alice), answered = listOf("slow"))
        coverage.load(3_000, "slow" to listOf(alice), answered = emptyList())
        assertEquals(2_000L - FeedCoverage.MARGIN_SECS, coverage.since("slow", alice))
    }

    @Test fun `someone just followed is asked about from the start`() {
        val coverage = FeedCoverage(null)
        coverage.load(1_000, "relay" to listOf(alice), answered = listOf("relay"))
        assertNull(coverage.since("relay", bob))
    }

    @Test fun `an answer to an earlier load doesn't count`() {
        val coverage = FeedCoverage(null)
        coverage.startLoad("feed-1", 1_000)
        coverage.onAsked("relay", listOf(alice))
        coverage.startLoad("feed-2", 2_000)
        coverage.onAsked("relay", listOf(alice, bob))
        assertFalse(coverage.onAnswered("relay", "feed-1"))
        assertNull(coverage.since("relay", alice))
        assertFalse(coverage.onAnswered("stranger", "feed-2"))
        assertTrue(coverage.onAnswered("relay", "feed-2"))
    }

    @Test fun `times survive a restart, old ones are dropped, and a damaged file starts again`() {
        FeedCoverage(file).run {
            load(1_000, "old" to listOf(alice), answered = listOf("old"))
            load(1_000_000, "new" to listOf(alice, bob), answered = listOf("new"))
            save(copy(now = 1_000_000))
        }
        val again = FeedCoverage(file)
        assertEquals(1_000_000L - FeedCoverage.MARGIN_SECS, again.since("new", bob))
        assertNull(again.since("old", alice))

        file.writeBytes(file.readBytes().copyOf(20))
        assertNull(FeedCoverage(file).since("new", alice))
    }

    @Test fun `a time from when the clock was ahead isn't believed`() {
        val coverage = FeedCoverage(null)
        coverage.load(90_000, "relay" to listOf(alice), answered = listOf("relay"))
        coverage.startLoad("feed-2", 2_000)
        assertNull(coverage.since("relay", alice))
    }

    @Test fun `forgetting asks for everything again, whatever was saved`() {
        FeedCoverage(file).run { load(1_000, "relay" to listOf(alice), answered = listOf("relay")); save(copy(1_000)) }
        val again = FeedCoverage(file).apply { clear() }
        assertNull(again.since("relay", alice))
    }

    @Test fun `what a relay still owes is asked for next time, also after a restart`() {
        val margin = FeedCoverage.MARGIN_SECS
        FeedCoverage(file).run {
            startLoad("feed-1", 10_000)
            onAsked("relay", listOf(alice, bob))
            assertTrue(onAnswered("relay", "feed-1", listOf(Filter(authors = listOf(alice), since = 100, until = 6_000))))
            save(copy(10_000))
        }
        val again = FeedCoverage(file)
        assertEquals(listOf(Span(10_000 - margin), Span(100, 6_000)), again.spans("relay", alice, from = 0))
        assertEquals(listOf(Span(10_000 - margin)), again.spans("relay", bob, from = 0))
        // Home never goes further back than its own window.
        assertEquals(listOf(Span(10_000 - margin), Span(5_000, 6_000)), again.spans("relay", alice, from = 5_000))
        assertEquals(listOf(Span(10_000 - margin)), again.spans("relay", alice, from = 7_000))

        again.startLoad("feed-2", 11_000)
        again.onAsked("relay", listOf(alice, bob))
        again.onAnswered("relay", "feed-2")
        assertEquals(listOf(Span(11_000 - margin)), again.spans("relay", alice, from = 0))
    }

    @Test fun `many gaps are asked for as one, that covers them all`() {
        val coverage = FeedCoverage(null)
        coverage.startLoad("feed-1", 10_000)
        coverage.onAsked("relay", listOf(alice))
        coverage.onAnswered("relay", "feed-1", (1L..4L).map { Filter(authors = listOf(alice), since = it * 1_000, until = it * 1_000 + 10) })
        assertEquals(listOf(Span(10_000 - FeedCoverage.MARGIN_SECS), Span(1_000, 4_010)), coverage.spans("relay", alice, from = 0))
    }

    @Test fun `times saved by 1_10_0 still count`() {
        java.io.DataOutputStream(file.outputStream()).use { out ->
            out.writeInt(1); out.writeInt(1); out.writeUTF("relay"); out.writeLong(5_000); out.writeInt(1); out.writeInt("aaaaaaaa".toLong(16).toInt())
        }
        assertEquals(5_000 - FeedCoverage.MARGIN_SECS, FeedCoverage(file).since("relay", alice))
    }
}
