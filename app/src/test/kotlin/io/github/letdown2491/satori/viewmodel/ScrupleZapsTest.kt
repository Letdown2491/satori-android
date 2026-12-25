package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.nostr.NostrEvent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrupleZapsTest {
    private val now = 1_000_000L
    private val queue = ZapQueue { now }

    private fun zap(name: String, at: Long) = NostrEvent.createUnsigned("a".repeat(64), 9322, name, emptyList(), at)
    private fun waiting() = queue.newestFirst().map { it.content }

    @Test fun `the newest zap is claimed first`() {
        listOf("old" to 1L, "new" to 3L, "middle" to 2L).forEach { (name, at) -> queue.add(zap(name, at)) }
        assertEquals(listOf("new", "middle", "old"), waiting())
        queue.removeUpTo(2)
        assertEquals(listOf("new"), waiting())
    }

    @Test fun `a full queue lets go of the oldest, whatever order they came in`() {
        for (i in ZapQueue.MAX + 5L downTo 1) queue.add(zap("$i", i))
        assertEquals(ZapQueue.MAX, queue.size)
        assertEquals("${ZapQueue.MAX + 5}", waiting().first())
        assertEquals("6", waiting().last())
    }

    @Test fun `one that failed makes room before one that was never tried`() {
        val bad = zap("bad", 999)
        queue.add(bad)
        queue.failed(bad.id)
        for (i in 1..ZapQueue.MAX.toLong()) queue.add(zap("$i", i))
        assertFalse("bad" in waiting())
        assertTrue("1" in waiting())
    }

    @Test fun `a zap gets two tries and isn't added again`() {
        val bad = zap("bad", 1)
        queue.add(bad)
        queue.failed(bad.id)
        assertEquals(1, queue.size)
        queue.failed(bad.id)
        queue.add(bad)
        assertEquals(0, queue.size)
    }

    @Test fun `a date far ahead doesn't put a zap in front`() {
        queue.add(zap("clock a bit off", now + 60))
        queue.add(zap("next year", now + 365 * 86_400))
        assertEquals(listOf("clock a bit off"), waiting())
    }

    private fun reach(theirs: List<String>, others: List<String>, up: Set<String>): Pair<Reached, List<String>> = runBlocking {
        val asked = mutableListOf<String>()
        ScrupleZaps.reach(theirs, others) { relays -> asked += relays; relays.any { it in up } } to asked
    }

    @Test fun `other relays are only tried when none of theirs took the zap`() {
        assertEquals(Reached.RECIPIENT to listOf("a", "b"), reach(listOf("a", "b"), listOf("c"), setOf("b", "c")))
        assertEquals(Reached.ELSEWHERE to listOf("a", "b", "c"), reach(listOf("a", "b"), listOf("b", "c"), setOf("c")))
        assertEquals(Reached.NOBODY to listOf("a", "c"), reach(listOf("a"), listOf("c"), emptySet()))
        assertEquals(Reached.NOBODY to listOf("a"), reach(listOf("a"), emptyList(), emptySet()))
    }

    @Test fun `without relays of theirs, public ones count as theirs`() {
        assertEquals(Reached.RECIPIENT to listOf("c"), reach(emptyList(), listOf("c"), setOf("c")))
    }
}
