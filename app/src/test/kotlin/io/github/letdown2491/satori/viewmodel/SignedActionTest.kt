package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.Keys
import io.github.letdown2491.satori.nostr.LocalSigner
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.nostr.SignerRejectedException
import io.github.letdown2491.satori.nostr.SignerUnavailableException
import io.github.letdown2491.satori.nostr.toHex
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignedActionTest {
    private val keys = Keys.generate()
    private val local = LocalSigner(keys.privkey, keys.pubkey)
    private var account: String? = keys.pubkey.toHex()
    private val errors = mutableListOf<Int>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun action(signer: NostrSigner?) =
        SignedAction(scope, { signer }, { account }) { synchronized(errors) { errors += it } }

    /** A signer that fails with [error], or waits for [reply] before signing. */
    private class FakeSigner(
        val inner: NostrSigner,
        val error: Exception? = null,
        val reply: CompletableDeferred<Unit>? = null
    ) : NostrSigner by inner {
        override suspend fun signEvent(kind: Int, content: String, tags: List<List<String>>, createdAt: Long): NostrEvent {
            error?.let { throw it }
            reply?.await()
            return inner.signEvent(kind, content, tags, createdAt)
        }
    }

    @Test
    fun `reports a declined signature`() = runBlocking {
        var sent = false
        action(FakeSigner(local, SignerRejectedException("no")))
            .launch { s -> s.signEvent(7, "+"); sent = true }!!.join()
        assertFalse(sent)
        assertEquals(listOf(R.string.action_declined), errors)
    }

    @Test
    fun `reports an unavailable signer`() = runBlocking {
        action(FakeSigner(local, SignerUnavailableException(sent = false)))
            .launch { s -> s.signEvent(7, "+") }!!.join()
        assertEquals(listOf(R.string.action_signer_unavailable), errors)
    }

    @Test
    fun `reports any other failure`() = runBlocking {
        action(local).launch { error("broken") }!!.join()
        assertEquals(listOf(R.string.action_failed), errors)
    }

    @Test
    fun `stops without an error if the account changes while signing`() = runBlocking {
        val reply = CompletableDeferred<Unit>()
        var sent = false
        val job = action(FakeSigner(local, reply = reply)).launch { s -> s.signEvent(7, "+"); sent = true }!!
        yield()
        account = Keys.generate().pubkey.toHex()
        reply.complete(Unit)
        job.join()
        assertFalse(sent)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `cancelling isn't reported, and onFinish still runs`() = runBlocking {
        var finished = false
        val job = action(FakeSigner(local, reply = CompletableDeferred()))
            .launch(onFinish = { finished = true }) { s -> s.signEvent(7, "+") }!!
        job.cancelAndJoin()
        assertTrue(finished)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `onFinish runs when cancelled before the action starts`() = runBlocking {
        // A dispatcher that is busy until released, so the action can't start before it's cancelled.
        val executor = Executors.newSingleThreadExecutor()
        val release = CountDownLatch(1)
        executor.execute { release.await() }
        val busy = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())
        var finished = false
        var ran = false
        val job = SignedAction(busy, { local }, { account }) { synchronized(errors) { errors += it } }
            .launch(onFinish = { finished = true }) { ran = true }!!
        job.cancel()
        release.countDown()
        job.join()
        executor.shutdown()
        assertFalse(ran)
        assertTrue(finished)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `says the account is read-only when it has no signer`() {
        assertNull(action(null).launch { error("ran") })
        assertEquals(listOf(R.string.read_only_account), errors)
    }

    @Test
    fun `stays quiet without a signer when no one is signed in`() {
        account = null
        assertNull(action(null).launch { error("ran") })
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `reports a message that reached no relay`() {
        val a = action(local)
        a.checkSent(3)
        assertTrue(errors.isEmpty())
        a.checkSent(0)
        assertEquals(listOf(R.string.action_no_relays), errors)
    }
}
