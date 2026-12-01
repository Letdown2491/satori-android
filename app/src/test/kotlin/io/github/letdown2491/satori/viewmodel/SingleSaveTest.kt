package io.github.letdown2491.satori.viewmodel

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SingleSaveTest {
    private val saves = SingleSave()

    @Test fun `extra taps do not start another save`() = runBlocking {
        val finish = CompletableDeferred<Boolean>()
        var calls = 0
        val first = async(start = CoroutineStart.UNDISPATCHED) { saves.run { calls++; finish.await() } }

        assertTrue(saves.running.value)
        assertFalse(saves.run { calls++; true })
        assertTrue("An ignored tap ended the first save's progress", saves.running.value)

        finish.complete(true)
        assertTrue(first.await())
        assertEquals(1, calls)
        assertFalse(saves.running.value)
    }

    @Test fun `can try again after a save fails`() = runBlocking {
        assertFalse(saves.run { false })
        assertFalse(saves.running.value)
        assertTrue(runCatching { saves.run { error("failed") } }.isFailure)
        assertFalse(saves.running.value)
        assertTrue(saves.run { true })
    }

    @Test fun `can try again after a save is cancelled`() = runBlocking {
        val job = launch(start = CoroutineStart.UNDISPATCHED) { saves.run { awaitCancellation() } }
        assertTrue(saves.running.value)
        job.cancelAndJoin()
        assertFalse(saves.running.value)
        assertTrue(saves.run { true })
    }
}
