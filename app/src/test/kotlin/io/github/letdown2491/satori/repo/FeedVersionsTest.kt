package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedVersionsTest {
    private fun event(id: String, kind: Int, time: Long, d: String? = "post", author: String = "alice") =
        NostrEvent(id, author, time, kind, listOfNotNull(d?.let { listOf("d", it) }), "", "")

    private val first = event("b1", 30023, 100)
    private val feed = listOf(event("n1", 1, 300), first, event("n2", 1, 50))

    @Test fun `an edited article replaces the version on screen, in its place`() {
        assertEquals(Placement.Replace(1), placeVersion(feed, event("b2", 30023, 200)))
    }

    @Test fun `an older version arriving later is dropped`() {
        assertEquals(Placement.Older, placeVersion(feed, event("b0", 30023, 90)))
    }

    @Test fun `on a tie the lower id wins, as NIP-01 says`() {
        assertEquals(Placement.Replace(1), placeVersion(feed, event("a9", 30023, 100)))
        assertEquals(Placement.Older, placeVersion(feed, event("c9", 30023, 100)))
    }

    @Test fun `other articles, authors and kinds are new posts`() {
        assertEquals(Placement.Add, placeVersion(feed, event("x", 30023, 200, d = "other")))
        assertEquals(Placement.Add, placeVersion(feed, event("x", 30023, 200, author = "bob")))
        assertEquals(Placement.Add, placeVersion(feed, event("x", 30024, 200)))
    }

    @Test fun `a missing d tag is the empty address`() {
        val list = listOf(event("e1", 30023, 100, d = null))
        assertEquals(Placement.Replace(0), placeVersion(list, event("e2", 30023, 200, d = "")))
    }

    @Test fun `photos, videos and notes are never replaced`() {
        for (kind in listOf(1, 20, 21, 22)) {
            val list = listOf(event("p1", kind, 100))
            assertEquals(Placement.Add, placeVersion(list, event("p2", kind, 200)))
        }
    }

    @Test fun `replacing swaps the post and its id, and tells the caller what it replaced`() {
        val list = feed.toMutableList()
        val ids = list.map { it.id }.toMutableSet()
        var replaced: NostrEvent? = null
        val edit = event("b2", 30023, 200)
        assertEquals(Placement.Replace(1), replaceVersion(list, ids, edit) { replaced = it })
        assertEquals(listOf("n1", "b2", "n2"), list.map { it.id })
        assertEquals(setOf("n1", "b2", "n2"), ids)
        assertEquals("b1", replaced?.id)
    }

    @Test fun `an older version or a new post leaves the list alone`() {
        val list = feed.toMutableList()
        val ids = list.map { it.id }.toMutableSet()
        assertEquals(Placement.Older, replaceVersion(list, ids, event("b0", 30023, 90)) { error("not replaced") })
        assertEquals(Placement.Add, replaceVersion(list, ids, event("x", 30023, 200, d = "other")) { error("not replaced") })
        assertEquals(feed, list)
        assertEquals(feed.map { it.id }.toSet(), ids)
    }
}
