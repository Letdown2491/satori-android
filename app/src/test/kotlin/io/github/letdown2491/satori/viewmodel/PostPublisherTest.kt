package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.ui.util.UiText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PostPublisherTest {
    private val publisher = PostPublisher(secondMs = 60_000)
    private val closed = mutableListOf<String>()

    private fun CoroutineScope.publish(name: String, seconds: Int = 0, send: suspend () -> String?) =
        publisher.publish(this, seconds, { closed += name }, { UiText.Raw(it.message.orEmpty()) }) { send()?.let(UiText::Raw) }

    private suspend fun settle() = repeat(10) { yield() }

    @Test fun `starting another post during the countdown stops the first`() = runBlocking {
        val sent = mutableListOf<String>()
        publish("first", seconds = 5) { sent += "first"; null }
        settle()
        assertEquals(5, publisher.countdown.value)

        publisher.startNew()
        assertNull(publisher.countdown.value)
        publish("second") { sent += "second"; null }
        settle()
        assertEquals(listOf("second"), sent)
        assertEquals(listOf("second"), closed)
    }

    @Test fun `a post still being sent can't change the next one`() = runBlocking {
        val first = CompletableDeferred<String?>()
        val second = CompletableDeferred<String?>()
        publish("first") { first.await() }
        settle()
        val firstPost = publisher.current

        publisher.startNew()
        assertNotSame(firstPost, publisher.current)
        assertFalse(publisher.publishing.value)
        publish("second") { second.await() }
        settle()

        first.complete(null)
        settle()
        assertTrue("The first post ended the second one's progress", publisher.publishing.value)
        assertEquals("The first post closed the second", emptyList<String>(), closed)

        second.complete(null)
        settle()
        assertEquals(listOf("second"), closed)
        assertFalse(publisher.publishing.value)
    }

    @Test fun `a failure only shows on its own post`() = runBlocking {
        val failures = mutableListOf<PostPublisher.Failure>()
        val collector = launch { publisher.failures.collect { failures += it } }
        val first = CompletableDeferred<String?>()
        publish("first") { first.await() }
        settle()
        publisher.startNew()
        first.complete("no relays")
        settle()
        assertNull(publisher.error.value)
        assertEquals(listOf(PostPublisher.Failure(UiText.Raw("no relays"), isCurrent = false)), failures)

        publish("second") { error("signer failed") }
        settle()
        assertEquals(UiText.Raw("signer failed"), publisher.error.value)
        assertFalse("Can't try again", publisher.publishing.value)
        collector.cancel()
    }

    @Test fun `undo then publish again works`() = runBlocking {
        val sent = mutableListOf<String>()
        publish("old", seconds = 5) { sent += "old"; null }
        settle()
        publisher.undo()
        assertFalse(publisher.publishing.value)
        publish("edited", seconds = 5) { sent += "edited"; null }
        settle()
        assertTrue("The cancelled attempt ended the new one", publisher.publishing.value)

        publisher.publishNow()
        settle()
        assertEquals(listOf("edited"), sent)
    }

    @Test fun `switching accounts stops the countdown and lets the next account post`() = runBlocking {
        val account = AccountSessionScope(this)
        val sent = mutableListOf<String>()
        account.publish("first", seconds = 5) { sent += "first"; null }
        settle()
        account.stop()
        assertFalse(publisher.publishing.value)
        assertNull(publisher.countdown.value)

        // Nothing can start until the next account is ready
        account.publish("too early") { sent += "too early"; null }
        settle()
        assertFalse(publisher.publishing.value)

        account.start()
        account.publish("second") { sent += "second"; null }
        settle()
        assertEquals(listOf("second"), sent)
        account.stop()
    }
}
