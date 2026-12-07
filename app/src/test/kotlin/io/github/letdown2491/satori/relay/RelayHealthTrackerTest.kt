package io.github.letdown2491.satori.relay

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import io.github.letdown2491.satori.repo.FakePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class RelayHealthTrackerTest {
    private val prefs = FakePrefs()
    private val context: Context = object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    }

    /**
     * The callback rebuilds the relay pool, which needs the pool's sign-in lock. Another thread
     * can hold that lock while it waits to record sent bytes here, so holding this tracker's
     * lock during the callback can freeze the app.
     */
    @Test fun `other threads can use the tracker while relays are rebuilt`() {
        val tracker = RelayHealthTracker(context, "account")
        var calls = 0
        var otherThreadFinished = false
        tracker.onBadRelaysChanged = {
            calls++
            val finished = CountDownLatch(1)
            thread(isDaemon = true) {
                tracker.onBytesSent("wss://other.example", 10)
                finished.countDown()
            }
            otherThreadFinished = finished.await(2, TimeUnit.SECONDS)
        }

        // android.util.Log isn't available in unit tests, so the log line at the end throws
        try { tracker.onServerError("wss://broken.example", 503) } catch (_: RuntimeException) {}

        assertEquals(1, calls)
        assertTrue("The tracker was locked during the callback", otherThreadFinished)
    }
}
