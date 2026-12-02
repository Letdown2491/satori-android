package io.github.letdown2491.satori.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Nip18EmbeddedEventTest {

    private val author = Keys.generate()
    private val reposter = Keys.generate()
    private val impostor = Keys.generate()

    private fun signed(keys: Keys.Keypair, kind: Int, content: String, tags: List<List<String>> = emptyList(), createdAt: Long = 1_800_000_000L): NostrEvent {
        val id = NostrEvent.computeId(keys.pubkey.toHex(), createdAt, kind, tags, content)
        val sig = Keys.sign(keys.privkey, id.hexToByteArray()).toHex()
        return NostrEvent(id, keys.pubkey.toHex(), createdAt, kind, tags, content, sig)
    }

    private fun repost(inner: String, eTag: String) =
        signed(reposter, 6, inner, listOf(listOf("e", eTag), listOf("p", author.pubkey.toHex())))

    private val post = signed(author, 1, "hello")

    @Test
    fun `returns a correctly signed post`() {
        assertEquals(post, Nip18.embeddedEvent(repost(post.toJson(), post.id)))
    }

    @Test
    fun `rejects a post with a fake author`() {
        // Signed by the impostor, but claims to be from the author.
        val forged = signed(impostor, 1, "fake").copy(pubkey = author.pubkey.toHex())
        assertNull(Nip18.embeddedEvent(repost(forged.toJson(), forged.id)))
    }

    @Test
    fun `rejects changed text`() {
        val changed = post.copy(content = "changed")
        assertNull(Nip18.embeddedEvent(repost(changed.toJson(), changed.id)))
    }

    @Test
    fun `rejects a reused ID with different content`() {
        val reused = signed(impostor, 1, "fake").copy(id = post.id)
        assertNull(Nip18.embeddedEvent(repost(reused.toJson(), post.id)))
    }

    @Test
    fun `rejects a mismatched e tag`() {
        val other = signed(author, 1, "other")
        assertNull(Nip18.embeddedEvent(repost(post.toJson(), other.id)))
    }

    @Test
    fun `rejects a missing e tag`() {
        val noTag = signed(reposter, 6, post.toJson())
        assertNull(Nip18.embeddedEvent(noTag))
    }

    @Test
    fun `rejects a post that is not kind 1`() {
        val metadata = signed(author, 0, "{}")
        assertNull(Nip18.embeddedEvent(repost(metadata.toJson(), metadata.id)))
    }

    @Test
    fun `rejects invalid JSON and empty content`() {
        assertNull(Nip18.embeddedEvent(repost("not json", post.id)))
        assertNull(Nip18.embeddedEvent(repost("", post.id)))
    }
}
