package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndexedEventCacheTest {
    private val cache = IndexedEventCache()

    private fun event(id: String, pubkey: String, kind: Int = 1, at: Long = 0) =
        NostrEvent(id, pubkey, at, kind, emptyList(), "", "")

    private fun put(vararg events: NostrEvent) = events.forEach { cache[it.id] = it }

    @Test fun `finds an author's events by kind`() {
        put(event("a1", "alice"), event("a2", "alice", kind = 7), event("b1", "bob"))
        assertEquals(setOf("a1"), cache.byAuthor("alice") { it.kind == 1 }.map { it.id }.toSet())
        assertEquals(setOf("a1", "a2"), cache.byAuthor("alice").map { it.id }.toSet())
        assertTrue(cache.byAuthor("carol").isEmpty())
    }

    @Test fun `removed and cleared events aren't returned`() {
        put(event("a1", "alice"), event("a2", "alice"), event("b1", "bob"))
        assertEquals("a1", cache.remove("a1")?.id)
        assertNull(cache.remove("a1"))
        assertEquals(listOf("a2"), cache.byAuthor("alice").map { it.id })
        assertEquals(2, cache.size)

        cache.clear()
        assertTrue(cache.byAuthor("alice").isEmpty())
        assertTrue(cache.byAuthor("bob").isEmpty())
        assertEquals(0, cache.size)
    }

    @Test fun `adding the same event twice keeps one copy`() {
        put(event("a1", "alice"), event("a1", "alice"))
        assertEquals(1, cache.byAuthor("alice").size)
        assertEquals(1, cache.size)
    }

    @Test fun `an author can be added again after all their events were removed`() {
        put(event("a1", "alice"))
        cache.remove("a1")
        put(event("a2", "alice"))
        assertEquals(listOf("a2"), cache.byAuthor("alice").map { it.id })
    }

    @Test fun `iterating gives every cached event`() {
        put(event("a1", "alice"), event("b1", "bob"))
        assertEquals(setOf("a1", "b1"), cache.map { (id, _) -> id }.toSet())
    }
}
