package io.github.letdown2491.satori.repo

import android.content.ContextWrapper
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.Nip51
import io.github.letdown2491.satori.nostr.NostrEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

/** Relay feeds hide posts with muted words, like the main feed (#80). */
class RelayFeedMutedWordTest {
    private val now = System.currentTimeMillis() / 1000
    private val mutes = MuteRepository(object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = MemoryPreferences()
    })
    private val repo = EventRepository(muteRepo = mutes)

    private fun muteWords(vararg words: String) = mutes.loadFromEvent(
        NostrEvent("list", "me", 1, Nip51.KIND_MUTE_LIST, words.map { listOf("word", it) }, "", ""),
        emptyList()
    )

    private fun post(id: String, content: String, kind: Int = 1, tags: List<List<String>> = emptyList()) =
        NostrEvent(id, "alice", now - 10, kind, tags, content, "")

    private fun ids() = repo.relayFeed.value.map { it.id }

    @Test fun `posts with a muted word don't reach the relay feed`() = runBlocking {
        muteWords("scam")
        repo.addRelayFeedEvent(post("bad", "a scam here"))
        repo.addRelayFeedEvent(post("article", "scam inside", kind = 30023, tags = listOf(listOf("d", "a"))))
        repo.addRelayFeedEvent(post("ok", "hello"))
        withTimeout(2_000) { repo.relayFeed.first { "ok" in it.map { e -> e.id } } }
        assertEquals(listOf("ok"), ids())
    }

    @Test fun `muting a word clears it from an open relay feed`() = runBlocking {
        repo.addRelayFeedEvent(post("bad", "a scam here"))
        repo.addRelayFeedEvent(post("ok", "hello"))
        withTimeout(2_000) { repo.relayFeed.first { it.size == 2 } }

        muteWords("scam")
        repo.purgeMutedWords()
        withTimeout(2_000) { repo.relayFeed.first { it.size == 1 } }
        delay(100)
        assertEquals(listOf("ok"), ids())
    }
}
