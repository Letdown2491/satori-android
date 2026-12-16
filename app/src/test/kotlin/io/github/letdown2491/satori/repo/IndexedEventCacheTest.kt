package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    // The limit (#41)

    private val evicted = mutableListOf<String>()
    private fun limited(capacity: Int, keep: (NostrEvent) -> Boolean = { false }) =
        IndexedEventCache(capacity, keep) { evicted += it.id }

    @Test fun `past the limit the oldest events go first`() {
        val c = limited(3)
        listOf("e1", "e2", "e3", "e4").forEach { c[it] = event(it, "alice") }
        assertEquals(3, c.size)
        assertFalse(c.containsKey("e1"))
        assertEquals(listOf("e1"), evicted)
        assertEquals(setOf("e2", "e3", "e4"), c.byAuthor("alice").map { it.id }.toSet())
    }

    @Test fun `an event read since it was added gets another turn`() {
        val c = limited(3)
        listOf("e1", "e2", "e3").forEach { c[it] = event(it, "alice") }
        c["e1"]
        c["e4"] = event("e4", "alice")
        assertTrue(c.containsKey("e1"))
        assertEquals(listOf("e2"), evicted)
        // Its turn is used up: when it comes round again, it goes.
        listOf("e5", "e6", "e7").forEach { c[it] = event(it, "alice") }
        assertEquals(listOf("e2", "e3", "e4", "e1"), evicted)
    }

    @Test fun `events still in use are never dropped`() {
        val c = limited(2, keep = { it.pubkey == "me" })
        c["m1"] = event("m1", "me")
        c["b1"] = event("b1", "bob")
        c["b2"] = event("b2", "bob")
        assertTrue(c.containsKey("m1"))
        assertEquals(listOf("b1"), evicted)
    }

    @Test fun `when everything is in use the cache grows instead of looping`() {
        val c = limited(2, keep = { true })
        listOf("e1", "e2", "e3", "e4").forEach { c[it] = event(it, "alice") }
        assertEquals(4, c.size)
        assertTrue(evicted.isEmpty())
    }

    @Test fun `removed events don't take up the limit`() {
        val c = limited(2)
        c["e1"] = event("e1", "alice")
        c["e2"] = event("e2", "alice")
        c.remove("e1")
        c["e3"] = event("e3", "alice")
        assertEquals(setOf("e2", "e3"), c.values.map { it.id }.toSet())
        assertTrue(evicted.isEmpty())
        // Adding an event again doesn't count it twice.
        c["e3"] = event("e3", "alice")
        c["e4"] = event("e4", "alice")
        assertEquals(listOf("e2"), evicted)
    }

    @Test fun `removed IDs don't pile up below the limit`() {
        val c = limited(1_000)
        repeat(5_000) { i ->
            c["e$i"] = event("e$i", "alice")
            c.remove("e$i")
        }
        assertTrue(c.queuedForTest() < 1_000)
        assertTrue(evicted.isEmpty())
    }
}
