package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.nostr.SignerCancelledException
import io.github.letdown2491.satori.nostr.SignerRejectedException
import io.github.letdown2491.satori.relay.RelayReply
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplaceableEventEditorTest {
    private val me = "a".repeat(64)
    private val writes = listOf("w1", "w2", "w3")
    private val mute = listOf("p", "b".repeat(64))

    private fun event(kind: Int, at: Long, tags: List<List<String>>, content: String = "") =
        NostrEvent.createUnsigned(me, kind, content, tags, at)

    private inner class Relays : ReplaceableEventRelays {
        override val indexers = listOf("i1", "i2", "i3")
        val stored = (writes + indexers).associateWith { mutableListOf<NostrEvent>() }
        val offline = mutableSetOf<String>()
        val published = mutableListOf<NostrEvent>()
        var publishedTo = emptyList<String>()
        var accepts = true

        override fun configuredWriteRelays() = writes
        override fun writeRelaysIn(relayList: NostrEvent) = relayList.tags.map { it[1] }
        override suspend fun query(urls: Collection<String>, filter: Filter) = urls.associateWith { url ->
            if (url in offline) RelayReply(emptyList(), false)
            else RelayReply(stored[url].orEmpty().filter { it.kind in filter.kinds.orEmpty() }, true)
        }
        override suspend fun publish(event: NostrEvent, urls: Collection<String>): Boolean {
            published += event
            publishedTo = urls.toList()
            return accepts
        }
        fun store(event: NostrEvent, vararg urls: String) = urls.forEach { stored.getValue(it) += event }
    }

    private inner class Signer : NostrSigner {
        override val pubkeyHex = me
        var onSign: () -> Unit = {}
        var onDecrypt: () -> Unit = {}
        var decryptCalls = 0
        override suspend fun signEvent(kind: Int, content: String, tags: List<List<String>>, createdAt: Long): NostrEvent {
            onSign()
            return event(kind, createdAt, tags, content)
        }
        override suspend fun nip44Encrypt(plaintext: String, peerPubkeyHex: String) = "enc:$plaintext"
        override suspend fun nip44Decrypt(ciphertext: String, peerPubkeyHex: String): String {
            decryptCalls++
            onDecrypt()
            return ciphertext.removePrefix("enc:")
        }
    }

    private class Revisions : RevisionStore {
        val map = mutableMapOf<String, Long>()
        override fun newest(address: String) = map[address]
        override fun forget(address: String) { map.remove(address) }
        override fun record(address: String, createdAt: Long) {
            map[address] = maxOf(createdAt, map[address] ?: createdAt)
        }
    }

    private val relays = Relays()
    private val signer = Signer()
    private val revisions = Revisions()
    private val editor = ReplaceableEventEditor(relays, revisions, now = { 100 })

    private fun addPublic(kind: Int = 10000, create: Boolean = false) = runBlocking {
        editor.edit(signer, kind, create = create) { Replacement(it.tags + listOf(mute)) }
    }

    private fun addPrivate() = runBlocking {
        editor.edit(signer, 10000) { Replacement(it.tags, NewContent.Private(it.privateTags() + listOf(mute))) }
    }

    @Test fun `public edit keeps unknown tags and encrypted content without decrypting`() {
        relays.store(event(10000, 50, listOf(listOf("e", "thread", "hint")), "secret"), "w1")
        assertTrue(addPublic() is EditResult.Saved)
        val saved = relays.published.single()
        assertEquals(listOf(listOf("e", "thread", "hint"), mute), saved.tags)
        assertEquals("secret", saved.content)
        assertEquals(0, signer.decryptCalls)
    }

    @Test fun `private edit keeps every other private tag`() {
        relays.store(event(10000, 50, listOf(listOf("t", "public")), """enc:[["t","x"],["e","y","z"]]"""), "w1")
        assertTrue(addPrivate() is EditResult.Saved)
        val saved = relays.published.single()
        assertEquals(listOf(listOf("t", "public")), saved.tags)
        assertEquals("""enc:[["t","x"],["e","y","z"],["p","${mute[1]}"]]""", saved.content)
    }

    @Test fun `unreadable private tags are never treated as empty`() {
        relays.store(event(10000, 50, emptyList(), "enc:not json"), "w1")
        assertEquals(EditResult.CouldNotDecrypt, addPrivate())
        signer.onDecrypt = { throw IllegalStateException("failed") }
        assertEquals(EditResult.CouldNotDecrypt, addPrivate())
        signer.onDecrypt = { throw SignerRejectedException("no") }
        assertEquals(EditResult.Declined, addPrivate())
        assertTrue(relays.published.isEmpty())
    }

    @Test fun `cancelling a signature publishes nothing`() {
        relays.store(event(3, 50, emptyList()), "w1")
        signer.onSign = { throw SignerCancelledException("no") }
        assertEquals(EditResult.Declined, addPublic(kind = 3))
        assertTrue(relays.published.isEmpty())
    }

    @Test fun `too few answers is not an empty list`() {
        relays.offline += listOf("w1", "w2")
        assertEquals(EditResult.CouldNotLoad, addPublic(create = true))
        relays.offline.clear()
        relays.offline += listOf("i1", "i2")
        assertEquals(EditResult.CouldNotLoad, addPublic(create = true))
        assertTrue(relays.published.isEmpty())
    }

    @Test fun `a missing list is only created on request`() {
        assertEquals(EditResult.DoesNotExist, addPublic())
        assertTrue(addPublic(create = true) is EditResult.Saved)
    }

    @Test fun `an older or missing version than one already seen is refused`() {
        revisions.map[ReplaceableEventEditor.address(me, 10000, null)] = 60
        assertEquals(EditResult.CouldNotLoad, addPublic(create = true))
        relays.store(event(10000, 50, emptyList()), "w1")
        assertEquals(EditResult.CouldNotLoad, addPublic())
        assertTrue(relays.published.isEmpty())
    }

    @Test fun `a change made while the signer is open is included`() {
        relays.store(event(10000, 50, listOf(listOf("t", "old"))), "w1")
        var changed = false
        signer.onSign = {
            if (!changed) relays.store(event(10000, 150, listOf(listOf("t", "new"))), "w2")
            changed = true
        }
        assertTrue(addPublic() is EditResult.Saved)
        val saved = relays.published.single()
        assertEquals(listOf(listOf("t", "new"), mute), saved.tags)
        assertEquals(151, saved.created_at)
    }

    @Test fun `an unconfirmed save is not recorded as saved`() {
        relays.store(event(10000, 50, emptyList()), "w1")
        relays.accepts = false
        assertEquals(EditResult.Unconfirmed, addPublic())
        assertEquals(50L, revisions.newest(ReplaceableEventEditor.address(me, 10000, null)))
    }

    @Test fun `uses the published relay list and only sends to relays that answered`() {
        relays.store(event(10002, 40, listOf(listOf("r", "w3"))), "i1")
        relays.store(event(10000, 50, listOf(listOf("t", "x"))), "w3")
        relays.offline += listOf("w1", "w2", "i3")
        assertTrue(addPublic() is EditResult.Saved)
        assertEquals(setOf("w3", "i1", "i2"), relays.publishedTo.toSet())
    }

    @Test fun `an edit another app already made updates the screen without publishing`() = runBlocking {
        // Another app already added the same entry
        val newer = event(10000, 80, listOf(mute))
        relays.store(newer, "w1", "w2", "w3")
        val scope = kotlinx.coroutines.CoroutineScope(coroutineContext)
        val saver = ReplaceableEventSaver(editor, scope) { signer }
        val shown = kotlinx.coroutines.CompletableDeferred<EditResult.Saved>()
        saver.save(10000, onSaved = { shown.complete(it) }) {
            if (mute in it.tags) null else Replacement(it.tags + listOf(mute))
        }
        assertEquals(newer, shown.await().event)
        assertTrue(relays.published.isEmpty())
    }

    @Test fun `an unchanged private edit keeps the decrypted entries`() {
        relays.store(event(10000, 50, emptyList(), "enc:[[\"p\",\"${"b".repeat(64)}\"]]"), "w1")
        val result = runBlocking {
            editor.edit(signer, 10000) { current ->
                if (mute in current.privateTags()) null
                else Replacement(current.tags, NewContent.Private(current.privateTags() + listOf(mute)))
            }
        }
        assertEquals(listOf(mute), (result as EditResult.Unchanged).privateTags)
        assertTrue(relays.published.isEmpty())
    }
}
