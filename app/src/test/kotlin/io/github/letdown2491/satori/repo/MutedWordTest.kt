package io.github.letdown2491.satori.repo

import android.content.ContextWrapper
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.Nip51
import io.github.letdown2491.satori.nostr.NostrEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MutedWordTest {
    private val mutes = MuteRepository(object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = MemoryPreferences()
    })

    private fun muteWords(vararg words: String) = mutes.loadFromEvent(
        NostrEvent(id = "list", pubkey = "me", created_at = 1, kind = Nip51.KIND_MUTE_LIST,
            tags = words.map { listOf("word", it) }, content = "", sig = ""),
        emptyList()
    )

    private fun note(content: String, vararg tags: List<String>) =
        NostrEvent(id = "n", pubkey = "author", created_at = 1, kind = 1, tags = tags.toList(), content = content, sig = "")

    @Test
    fun `words match through lookalike letters`() {
        muteWords("sol")
        assertTrue(mutes.isEventMuted(note("Get free SΟL now")))
        assertTrue(mutes.isEventMuted(note("Get free ᏚOL now")))
    }

    @Test
    fun `a single word matches whole words only`() {
        muteWords("sol")
        assertFalse(mutes.isEventMuted(note("A good solution")))
    }

    @Test
    fun `a phrase matches anywhere`() {
        muteWords("free sol")
        assertTrue(mutes.isEventMuted(note("Claim your frЕe SOL!")))
    }

    @Test
    fun `hashtags match tags and text`() {
        muteWords("#airdrop")
        assertTrue(mutes.isEventMuted(note("hello", listOf("t", "Airdrop"))))
        assertTrue(mutes.isEventMuted(note("big #АIRDROP today")))
        assertFalse(mutes.isEventMuted(note("#airdrops are over")))
    }
}
