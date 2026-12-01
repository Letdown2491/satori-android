package io.github.letdown2491.satori.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Runs work in the order it was added, one at a time. */
internal class OneAtATime(private val scope: CoroutineScope) {
    private val lock = Mutex()

    @Volatile private var running: Job? = null

    fun add(work: suspend () -> Unit) {
        scope.launch {
            lock.withLock {
                val job = scope.launch { work() }
                running = job
                try {
                    job.join()
                } finally {
                    running = null
                }
            }
        }
    }

    /** Cancels only the work that's running. Anything waiting still runs. */
    fun cancelRunning() {
        running?.cancel()
    }
}
