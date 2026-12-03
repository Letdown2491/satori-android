package io.github.letdown2491.satori.relay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #62: engagement asks few relays, preferring ones already open. */
class EngagementRelaysTest {
    private fun pick(inboxes: Map<String, List<String>>, open: Set<String> = emptySet(), maxNew: Int = 10) =
        OutboxRouter.pickEngagementRelays(inboxes, { it in open }, maxNew)

    @Test fun `open relays are always used`() {
        val (chosen, uncovered) = pick(
            mapOf("alice" to listOf("wss://open", "wss://other")),
            open = setOf("wss://open"),
        )
        assertEquals(mapOf("wss://open" to listOf("alice")), chosen)
        assertTrue(uncovered.isEmpty())
    }

    @Test fun `new relays cover the most authors first`() {
        val (chosen, uncovered) = pick(mapOf(
            "alice" to listOf("wss://a", "wss://shared"),
            "bob" to listOf("wss://b", "wss://shared"),
            "carol" to listOf("wss://shared"),
            "dave" to listOf("wss://d"),
        ))
        assertEquals(listOf("alice", "bob", "carol"), chosen["wss://shared"])
        assertEquals(listOf("dave"), chosen["wss://d"])
        assertEquals(2, chosen.size)
        assertTrue(uncovered.isEmpty())
    }

    @Test fun `hundreds of inboxes open at most the limit`() {
        val inboxes = (1..300).associate { "author$it" to listOf("wss://relay$it", "wss://also$it") }
        val (chosen, uncovered) = pick(inboxes, maxNew = 10)
        assertEquals(10, chosen.size)
        assertEquals(290, uncovered.size)
    }

    @Test fun `authors covered by an open relay open nothing new`() {
        val inboxes = (1..100).associate { "author$it" to listOf("wss://big", "wss://own$it") }
        val (chosen, _) = pick(inboxes, open = setOf("wss://big"))
        assertEquals(setOf("wss://big"), chosen.keys)
        assertEquals(100, chosen.getValue("wss://big").size)
    }
}
