package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.ui.util.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

/** One post being written. It keeps its draft even if another post is started. */
internal class Post {
    @Volatile var draftId: String? = null
    @Volatile var published = false

    /** Keeps a late draft save from bringing back a draft that was already deleted. */
    val draftLock = Mutex()
}

/**
 * Handles publishing and the undo countdown for the post on screen. A post that's still
 * publishing after another is started can finish, but can't change the new one.
 * Call this from the main thread.
 */
internal class PostPublisher(private val secondMs: Long = 1000) {
    private class Attempt {
        val skipCountdown = CompletableDeferred<Unit>()
        var job: Job? = null
    }

    @Volatile private var attempt: Attempt? = null

    @Volatile var current = Post()
        private set

    private val _publishing = MutableStateFlow(false)
    val publishing: StateFlow<Boolean> = _publishing

    private val _countdown = MutableStateFlow<Int?>(null)
    val countdown: StateFlow<Int?> = _countdown

    private val _error = MutableStateFlow<UiText?>(null)
    val error: StateFlow<UiText?> = _error

    /** Every failure, including for a post that's no longer on screen. */
    private val _failures = MutableSharedFlow<Failure>(extraBufferCapacity = 8)
    val failures: SharedFlow<Failure> = _failures

    data class Failure(val message: UiText, val isCurrent: Boolean)

    fun showError(message: UiText?) {
        _error.value = message
    }

    /** Starts a new post. A countdown is cancelled, but a post that's already being sent isn't. */
    fun startNew() {
        undo()
        attempt = null
        current = Post()
        _publishing.value = false
        _error.value = null
    }

    /**
     * Waits [seconds], then runs [send], which returns an error message or null if it worked.
     * [onPublished] only runs if this is still the post on screen.
     */
    fun publish(
        scope: CoroutineScope,
        seconds: Int,
        onPublished: () -> Unit,
        failureText: (Exception) -> UiText,
        send: suspend (Post) -> UiText?
    ) {
        if (_publishing.value) return
        val mine = Attempt()
        val post = current
        attempt = mine
        _publishing.value = true
        _error.value = null
        _countdown.value = seconds.takeIf { it > 0 }
        val job = scope.launch {
            for (left in seconds downTo 1) {
                _countdown.value = left
                if (withTimeoutOrNull(secondMs) { mine.skipCountdown.await() } != null) break
            }
            _countdown.value = null
            val error = try {
                send(post)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failureText(e)
            }
            if (error != null) {
                if (attempt === mine) _error.value = error
                _failures.emit(Failure(error, attempt === mine))
            } else if (attempt === mine) {
                onPublished()
            }
        }
        mine.job = job
        // Also runs if the account changed before the job could start
        job.invokeOnCompletion {
            if (attempt === mine) {
                attempt = null
                _countdown.value = null
                _publishing.value = false
            }
        }
    }

    /** Cancels the countdown. Does nothing once the post is being sent. */
    fun undo() {
        if (_countdown.value == null) return
        val job = attempt?.job
        attempt = null
        _countdown.value = null
        _publishing.value = false
        job?.cancel()
    }

    fun publishNow() {
        attempt?.skipCountdown?.complete(Unit)
    }
}
