package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Blossom
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.relay.RelayReply
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaServerLookupTest {
    private val alice = "a".repeat(64)
    private val list = NostrEvent.createUnsigned(alice, Blossom.KIND_SERVER_LIST, "", listOf(listOf("server", "https://alice.example")), 1)
    private var asked = 0
    private var answer: suspend () -> Map<String, RelayReply> = { emptyMap() }
    private val lookup = MediaServerLookup(RelayListRepository(FakePrefs()), query = { _, _ -> asked++; answer() })

    @Test fun `no answer doesn't mean no servers`() = runBlocking {
        answer = { mapOf("wss://a" to RelayReply(emptyList(), complete = false)) }
        assertTrue(lookup.serversOf(alice).isEmpty())
        answer = { mapOf("wss://a" to RelayReply(listOf(list), complete = true)) }
        assertEquals(1, lookup.serversOf(alice).size)
        lookup.serversOf(alice)
        assertEquals(2, asked)
    }

    @Test fun `a lookup that was cancelled is made again`() = runBlocking {
        answer = { CompletableDeferred<Map<String, RelayReply>>().await() }
        val scrolledPast = async { lookup.serversOf(alice) }
        yield()
        scrolledPast.cancel()
        yield()
        answer = { mapOf("wss://a" to RelayReply(listOf(list), complete = true)) }
        assertEquals(1, lookup.serversOf(alice).size)
    }
}
