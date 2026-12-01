package io.github.letdown2491.satori.nostr

import io.github.letdown2491.satori.repo.CurrentRevision
import io.github.letdown2491.satori.repo.NewContent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TagEditsTest {
    private val me = "a".repeat(64)
    private val signer = object : NostrSigner {
        override val pubkeyHex = me
        override suspend fun signEvent(kind: Int, content: String, tags: List<List<String>>, createdAt: Long) =
            error("not used")
        override suspend fun nip44Encrypt(plaintext: String, peerPubkeyHex: String) = error("not used")
        override suspend fun nip44Decrypt(ciphertext: String, peerPubkeyHex: String) = ciphertext
    }

    private fun current(tags: List<List<String>>, content: String = "") =
        CurrentRevision(NostrEvent.createUnsigned(me, 30000, content, tags, 1), signer)

    private fun r(url: String, vararg more: String) = listOf("r", url, *more)

    @Test fun `new entries stay private in a list with private entries`() = runBlocking {
        val public = listOf(listOf("d", "x"), listOf("p", "1", "hint", "name"))
        val result = TagEdits.add(current(public, """[["p","2"]]"""), listOf(listOf("p", "3")))!!
        assertEquals(public, result.tags)
        assertEquals(NewContent.Private(listOf(listOf("p", "2"), listOf("p", "3"))), result.content)
    }

    @Test fun `removing an entry covers both parts and keeps the rest`() = runBlocking {
        val result = TagEdits.remove(
            current(listOf(listOf("p", "1"), listOf("e", "1")), """[["p","1"],["t","1"]]"""), "p", setOf("1")
        )!!
        assertEquals(listOf(listOf("e", "1")), result.tags)
        assertEquals(NewContent.Private(listOf(listOf("t", "1"))), result.content)
    }

    @Test fun `emptying a private list keeps it private`() = runBlocking {
        val result = TagEdits.remove(current(emptyList(), """[["p","1"]]"""), "p", setOf("1"))!!
        assertEquals(NewContent.Private(emptyList()), result.content)
    }

    @Test fun `defaults on screen are never published over the real list`() {
        val defaults = listOf(r("default1"), r("default2"))
        val real = listOf(r("real"), listOf("alt", "kept"))
        assertNull(TagEdits.applyChanges(current(real), defaults, defaults))
        assertEquals(
            real + listOf(r("new")),
            TagEdits.applyChanges(current(real), defaults, defaults + listOf(r("new")))!!.tags
        )
    }

    @Test fun `removals apply and entries added elsewhere are kept`() {
        val result = TagEdits.applyChanges(
            current(listOf(r("a"), r("b"), r("elsewhere"))), listOf(r("a"), r("b")), listOf(r("b"))
        )!!
        assertEquals(listOf(r("b"), r("elsewhere")), result.tags)
    }

    @Test fun `changing a relay from both to read replaces its entry`() {
        val result = TagEdits.applyChanges(
            current(listOf(r("a"), r("b"))), listOf(r("a"), r("b")), listOf(r("a", "read"), r("b"))
        )!!
        assertEquals(listOf(r("b"), r("a", "read")), result.tags)
    }

    @Test fun `changing a relay from read to both replaces its entry`() {
        val result = TagEdits.applyChanges(
            current(listOf(r("a", "read"))), listOf(r("a", "read")), listOf(r("a"))
        )!!
        assertEquals(listOf(r("a")), result.tags)
    }

    @Test fun `order changes keep entries added elsewhere`() {
        val a = listOf("server", "a"); val b = listOf("server", "b"); val c = listOf("server", "c")
        val result = TagEdits.applyOrderedChanges(current(listOf(a, c, b)), listOf(a, b), listOf(b, a))!!
        assertEquals(listOf(b, c, a), result.tags)
    }

    @Test fun `a published URL with a final slash can be removed`() {
        val result = TagEdits.applyChanges(
            current(listOf(r("wss://a/"), r("wss://b/"))), listOf(r("wss://a"), r("wss://b")), listOf(r("wss://b"))
        )!!
        assertEquals(listOf(r("wss://b/")), result.tags)
    }
}
