package io.github.letdown2491.satori.relay

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Response
import java.io.IOException

/**
 * Makes the call and [read]s its answer. Cancelling closes the connection at once: the read blocks
 * its thread, so it wouldn't notice by itself.
 */
internal suspend fun <R> Call.answer(read: (Response) -> R): R = withContext(Dispatchers.IO) {
    val watcher = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { cancel() } }
    try {
        execute().use(read)
    } catch (e: IOException) {
        ensureActive() // closing the connection fails the read, but that isn't the server's fault
        throw e
    } finally {
        watcher.cancel()
    }
}
