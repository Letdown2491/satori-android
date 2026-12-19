package io.github.letdown2491.satori.util

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Work that only matters on screen waits while the app is in the background (#43). */
class ForegroundTest {
    @Test fun `the app isn't in front until it is resumed`() {
        val fg = Foreground(now = { 1_000L })
        assertFalse(fg.inFront.value)
        fg.entered()
        assertTrue(fg.inFront.value)
        fg.left()
        assertFalse(fg.inFront.value)
        assertEquals(1_000L, fg.leftAtMs)
    }

    @Test fun `catching up starts from when the app left, unless the newest is older`() {
        val fg = Foreground(now = { 500_000L })
        assertEquals(900L, fg.catchUpSince(900L)) // never left
        fg.entered()
        fg.left()
        assertEquals(500L, fg.catchUpSince(900L))
        assertEquals(400L, fg.catchUpSince(400L))
    }

    @Test fun `timed work runs only while in front`() = runBlocking {
        val fg = Foreground().apply { entered() }
        var runs = 0
        val job = launch { fg.everyWhileInFront(20) { runs++ } }
        delay(110)
        val inFront = runs
        assertTrue("ran $inFront times in front", inFront >= 2)

        fg.left()
        delay(110)
        assertTrue("ran ${runs - inFront} times in the background", runs - inFront <= 1)
        job.cancel()
    }

    @Test fun `coming back doesn't set off a run straight away`() = runBlocking {
        val fg = Foreground()
        var runs = 0
        val job = launch { fg.everyWhileInFront(200) { runs++ } }
        delay(300) // overdue while away
        fg.entered()
        delay(50)
        assertEquals(0, runs)
        delay(250)
        assertEquals(1, runs)
        job.cancel()
    }
}
