package io.github.letdown2491.satori.util

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * Whether Satori is in front of the user (#43). [app] is set from MainActivity's own lifecycle,
 * from the moment it is created, so a pause that comes before startup has finished, as when the
 * app is started while the phone is locked, isn't lost.
 *
 * It starts out not in front: nothing counts as seen, and nothing plays a sound, until the
 * activity is actually resumed.
 */
class Foreground(private val now: () -> Long = System::currentTimeMillis) {
    private val _inFront = MutableStateFlow(false)
    val inFront: StateFlow<Boolean> = _inFront.asStateFlow()

    /** When the app last went to the background, or 0 if it hasn't yet. */
    @Volatile var leftAtMs: Long = 0L
        private set

    fun entered() {
        _inFront.value = true
    }

    fun left() {
        leftAtMs = now()
        _inFront.value = false
    }

    /** How long ago the app last went to the background: forever if it never has. */
    fun awayMs(): Long = if (leftAtMs == 0L) Long.MAX_VALUE else now() - leftAtMs

    /**
     * Where to catch up from after a return, in seconds: [newest], or when the app last left if
     * that was earlier. Notifications that arrive in the background move [newest] on, but replies
     * and counts aren't asked for there, so starting from [newest] alone would miss some.
     */
    fun catchUpSince(newest: Long): Long = if (leftAtMs == 0L) newest else minOf(newest, leftAtMs / 1000)

    /** Returns once the app is in front. */
    suspend fun awaitInFront() {
        inFront.first { it }
    }

    /**
     * Runs [block] every [periodMs] while the app is in front, and never in the background. Time
     * spent in the background doesn't count: the next run is [periodMs] after coming back, so it
     * doesn't land on top of the catch-up a return already does.
     */
    suspend fun everyWhileInFront(periodMs: Long, block: suspend () -> Unit): Nothing {
        while (true) {
            delay(periodMs)
            if (!inFront.value) {
                awaitInFront()
                continue
            }
            block()
        }
    }

    companion object {
        /** The app's own, set by MainActivity. */
        val app = Foreground()
    }
}
