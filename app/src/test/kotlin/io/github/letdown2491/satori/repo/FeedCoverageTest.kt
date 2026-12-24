package io.github.letdown2491.satori.repo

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
            save(now = 1_000_000)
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
        FeedCoverage(file).run { load(1_000, "relay" to listOf(alice), answered = listOf("relay")); save(1_000) }
        val again = FeedCoverage(file).apply { clear() }
        assertNull(again.since("relay", alice))
    }
}
