package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrEvent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

/** An edited article shows once, in the first version's place, in the feed and relay feed (#74). */
class EditedArticleFeedTest {
    private val now = System.currentTimeMillis() / 1000

    private fun article(id: String, time: Long, d: String = "post") =
        NostrEvent(id, "alice", time, 30023, listOf(listOf("d", d)), "", "")

    private fun ids(events: List<NostrEvent>) = events.map { it.id }

    @Test fun `the feed shows the newest version in the old one's place`() = runBlocking {
        val repo = EventRepository()
        repo.addEvent(article("newer-post", now - 10, d = "other"))
        repo.addEvent(article("v1", now - 100))
        repo.addEvent(article("oldest-post", now - 200, d = "third"))
        repo.addEvent(article("v2", now - 5))

        val feed = withTimeout(2_000) { repo.feed.first { "v2" in ids(it) } }
        assertEquals(listOf("newer-post", "v2", "oldest-post"), ids(feed))
    }

    @Test fun `an older version arriving later doesn't replace the newer one`() = runBlocking {
        val repo = EventRepository()
        repo.addEvent(article("v2", now - 5))
        repo.addEvent(article("v1", now - 100))
        repo.addEvent(article("marker", now - 1, d = "other"))

        val feed = withTimeout(2_000) { repo.feed.first { "marker" in ids(it) } }
        assertEquals(listOf("marker", "v2"), ids(feed))
    }

    @Test fun `the relay feed shows one version too`() = runBlocking {
        val repo = EventRepository()
        repo.addRelayFeedEvent(article("v1", now - 100))
        repo.addRelayFeedEvent(article("other", now - 50, d = "other"))
        repo.addRelayFeedEvent(article("v2", now - 5))

        val feed = withTimeout(2_000) { repo.relayFeed.first { "v2" in ids(it) } }
        assertEquals(listOf("other", "v2"), ids(feed))
    }
}
