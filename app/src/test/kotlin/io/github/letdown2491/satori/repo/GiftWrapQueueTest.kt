package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.SignerCancelledException
import io.github.letdown2491.satori.nostr.SignerRejectedException
import io.github.letdown2491.satori.nostr.SignerUnavailableException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GiftWrapQueueTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val queue = GiftWrapQueue(a)
    private val delivered = mutableListOf<String>()

    private fun add(content: String) =
        queue.add(NostrEvent.createUnsigned(a, 1059, content, emptyList(), 1), "")

    private suspend fun process(
        owner: String,
        userStarted: Boolean = false,
        decrypt: suspend (String) -> String? = { it }
    ) = queue.process(owner, userStarted, { decrypt(it.event.content) }) { _, text -> delivered += text }

    @Test fun `declining pauses until the user opens their DMs`() = runBlocking {
        for (error in listOf(SignerRejectedException("no"), SignerCancelledException("closed"))) {
            delivered.clear()
            add("one")
            process(a, userStarted = true) { throw error }
            process(a)
            assertEquals(emptyList<String>(), delivered)
            assertEquals(1, queue.count.value)

            process(a, userStarted = true)
            assertEquals(listOf("one"), delivered)
        }
    }

    @Test fun `messages are kept if the signer can't be reached`() = runBlocking {
        for (sent in listOf(true, false)) {
            delivered.clear()
            val asked = mutableListOf<String>()
            add("one")
            add("two")
            process(a, userStarted = true) { asked += it; throw SignerUnavailableException(sent) }
            assertEquals(listOf("one"), asked)
            assertEquals(2, queue.count.value)

            process(a, userStarted = true)
            assertEquals(setOf("one", "two"), delivered.toSet())
        }
    }

    @Test fun `a pause does not carry over to the next account`() = runBlocking {
        add("for a")
        process(a) { throw SignerRejectedException("no") }

        queue.switchTo(b)
        assertEquals(0, queue.count.value)
        add("for b")
        process(b)
        assertEquals(listOf("for b"), delivered)
    }

    @Test fun `a reply that arrives after a switch is not delivered`() = runBlocking {
        val reply = CompletableDeferred<Unit>()
        val asked = mutableListOf<String>()
        add("for a")
        val old = launch(start = CoroutineStart.UNDISPATCHED) {
            process(a) { asked += it; reply.await(); it }
        }
        queue.switchTo(b)
        add("for b")
        assertFalse(queue.decrypting.value)

        reply.complete(Unit)
        old.join()
        assertEquals("The old account's signer was given another message", listOf("for a"), asked)
        assertEquals(emptyList<String>(), delivered)
        assertEquals(1, queue.count.value)
    }

    @Test fun `the next account does not wait for the old account's request`() = runBlocking {
        val reply = CompletableDeferred<Unit>()
        add("for a")
        val old = launch(start = CoroutineStart.UNDISPATCHED) { process(a) { reply.await(); it } }
        queue.switchTo(b)
        add("for b")
        process(b)
        assertEquals(listOf("for b"), delivered)
        reply.complete(Unit)
        old.join()
    }

    @Test fun `a request declined or cancelled after a switch does not affect the next account`() = runBlocking {
        for (cancel in listOf(false, true)) {
            delivered.clear()
            queue.switchTo(a)
            val reply = CompletableDeferred<Unit>()
            add("for a")
            val old = launch(start = CoroutineStart.UNDISPATCHED) {
                process(a) { reply.await(); throw SignerRejectedException("no") }
            }
            queue.switchTo(b)
            if (cancel) old.cancelAndJoin() else { reply.complete(Unit); old.join() }

            assertEquals(0, queue.count.value)
            add("for b")
            process(b)
            assertEquals(listOf("for b"), delivered)
            assertFalse(queue.decrypting.value)
        }
    }

    @Test fun `going back to an account does not bring its old request back`() = runBlocking {
        val reply = CompletableDeferred<Unit>()
        add("old")
        val old = launch(start = CoroutineStart.UNDISPATCHED) { process(a) { reply.await(); it } }
        queue.switchTo(b)
        queue.switchTo(a)
        reply.complete(Unit)
        old.join()
        assertEquals(emptyList<String>(), delivered)
    }

    @Test fun `only the current account can use the queue`() = runBlocking {
        add("for a")
        process(b, userStarted = true)
        queue.switchTo(null)
        add("between accounts")
        process(a, userStarted = true)
        assertEquals(emptyList<String>(), delivered)
        assertEquals(1, queue.count.value)
    }

    @Test fun `cancelling puts the message back and unreadable messages are skipped`() = runBlocking {
        add("one")
        val job = launch(start = CoroutineStart.UNDISPATCHED) { process(a) { CompletableDeferred<String>().await() } }
        assertTrue(queue.decrypting.value)
        job.cancelAndJoin()
        assertEquals(1, queue.count.value)
        assertFalse(queue.decrypting.value)

        add("two")
        process(a) { if (it == "one") error("unreadable") else it }
        assertEquals(listOf("two"), delivered)
        assertEquals(0, queue.count.value)
    }
}
