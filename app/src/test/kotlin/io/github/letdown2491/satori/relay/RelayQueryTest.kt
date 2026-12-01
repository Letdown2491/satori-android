package io.github.letdown2491.satori.relay

import io.github.letdown2491.satori.nostr.NostrEvent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayQueryTest {
    private val event = NostrEvent.createUnsigned("a".repeat(64), 3, "", emptyList(), 1)

    @Test fun `only relays that finished count as answers`() = runBlocking {
        val query = RelayQuery(listOf("done", "refused", "silent"))
        query.onEvent("done", event)
        query.onEvent("silent", event)
        query.onComplete("done")
        query.onFailed("refused")
        query.onComplete("refused")
        query.onComplete("stranger")
        val replies = query.await(20)
        assertEquals(setOf("done", "refused", "silent"), replies.keys)
        assertTrue(replies.getValue("done").complete)
        assertFalse(replies.getValue("refused").complete)
        assertFalse(replies.getValue("silent").complete)
        assertEquals(listOf(event), replies.getValue("done").events)
    }

    @Test fun `the same event from two relays counts for both`() = runBlocking {
        val query = RelayQuery(listOf("a", "b"))
        for (url in listOf("a", "b")) { query.onEvent(url, event); query.onComplete(url) }
        assertTrue(query.await(20).values.all { it.complete && it.events == listOf(event) })
    }
}
