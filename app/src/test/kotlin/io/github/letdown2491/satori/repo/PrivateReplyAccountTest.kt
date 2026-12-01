package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.db.EventPersistence
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.viewmodel.AccountSessionScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateReplyAccountTest {
    private val account = "a".repeat(64)
    private val friend = "b".repeat(64)
    private val note = NostrEvent.createUnsigned(friend, 1, "hi", emptyList(), 1)

    /** Like a signer app that replies after the account has changed. */
    private inner class SlowSigner : NostrSigner {
        val asked = CompletableDeferred<Unit>()
        val reply = CompletableDeferred<Unit>()
        override val pubkeyHex = account

        override suspend fun signEvent(kind: Int, content: String, tags: List<List<String>>, createdAt: Long) =
            NostrEvent.createUnsigned(account, kind, content, tags, createdAt)

        override suspend fun nip44Encrypt(plaintext: String, peerPubkeyHex: String): String {
            asked.complete(Unit)
            withContext(NonCancellable) { reply.await() }
            return "encrypted"
        }

        override suspend fun nip44Decrypt(ciphertext: String, peerPubkeyHex: String) = error("unused")
    }

    @Test fun `switching accounts while a private reply waits for the signer stops it`() = runBlocking {
        val signer = SlowSigner()
        val scope = AccountSessionScope(this)
        val dms = DmRepository(pubkeyHex = account)
        // Skips the relay lookup, so only the account check can stop the reply
        dms.cacheDmRelays(friend, listOf("wss://dm.example"))
        var result: PrivateReplyPublisher.Result? = null
        var failure: Throwable? = null
        scope.launch {
            try {
                result = PrivateReplyPublisher.send(
                    signer, RelayPool(), dms, null, null, note, "secret", emptyList()
                )
            } catch (e: Throwable) {
                failure = e
                throw e
            }
        }
        signer.asked.await()

        val switch = launch { scope.stop() }
        yield()
        assertFalse("The switch didn't wait for the reply", switch.isCompleted)
        signer.reply.complete(Unit)
        switch.join()

        assertNull("The reply was sent after the switch", result)
        assertTrue("Stopped for another reason: $failure", failure is CancellationException)
    }

    @Test fun `decrypted private notes aren't saved where other accounts can see them`() {
        assertFalse(EventPersistence.canShare(note))
        assertTrue(EventPersistence.canShare(note.copy(sig = "f".repeat(128))))
    }
}
