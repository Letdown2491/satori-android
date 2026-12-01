package io.github.letdown2491.satori.viewmodel

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class OneAtATimeTest {
    private val log = mutableListOf<String>()

    private suspend fun settle() = repeat(10) { yield() }

    @Test fun `a second post waits for the first`() = runBlocking {
        val queue = OneAtATime(this)
        val first = CompletableDeferred<Unit>()
        queue.add { log += "first started"; first.await(); log += "first sent" }
        queue.add { log += "second sent" }
        settle()
        assertEquals(listOf("first started"), log)

        first.complete(Unit)
        settle()
        assertEquals(listOf("first started", "first sent", "second sent"), log)
    }

    @Test fun `cancelling stops only the post in progress`() = runBlocking {
        val queue = OneAtATime(this)
        queue.add { awaitCancellation() }
        queue.add { log += "second sent" }
        settle()

        queue.cancelRunning()
        settle()
        assertEquals(listOf("second sent"), log)

        queue.add { log += "third sent" }
        settle()
        assertEquals(listOf("second sent", "third sent"), log)
    }

    @Test fun `switching accounts stops waiting posts too`() = runBlocking {
        val account = AccountSessionScope(this)
        val queue = OneAtATime(account)
        queue.add { awaitCancellation() }
        queue.add { log += "old account's post" }
        settle()

        account.stop()
        account.start()
        queue.add { log += "new account's post" }
        settle()
        assertEquals(listOf("new account's post"), log)
        account.stop()
    }
}
