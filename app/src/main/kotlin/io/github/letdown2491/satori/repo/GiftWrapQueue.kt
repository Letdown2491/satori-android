package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.SignerCancelledException
import io.github.letdown2491.satori.nostr.SignerRejectedException
import io.github.letdown2491.satori.nostr.SignerUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A gift wrap waiting to be decrypted by a signer app. */
data class PendingGiftWrap(val event: NostrEvent, val relayUrl: String)

/**
 * Messages waiting for a signer app. Each session has its own messages, pause and worker, so
 * work left over from one account can't affect the next.
 */
class GiftWrapQueue(owner: String?) {
    private class Session(val owner: String?) {
        val waiting = mutableListOf<PendingGiftWrap>()
        val mutex = Mutex()
        /** Set when the user declines a request or the signer can't be reached, until they open their DMs again. */
        var paused = false
        var workers = 0
    }

    /** Guards [session] and everything in it except the mutex. */
    private val lock = Any()
    private var session = Session(owner)

    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count

    private val _decrypting = MutableStateFlow(false)
    val decrypting: StateFlow<Boolean> = _decrypting

    /** Drops everything waiting and starts again for [owner]. */
    fun switchTo(owner: String?) = synchronized(lock) {
        session = Session(owner)
        publish()
    }

    fun add(event: NostrEvent, relayUrl: String) = synchronized(lock) {
        addTo(session, PendingGiftWrap(event, relayUrl))
    }

    /**
     * Decrypts [owner]'s messages one at a time across all screens, and does nothing if [owner]
     * isn't the current account. If the user declines, the message goes back in the queue and
     * nothing else is requested until [userStarted] is true.
     *
     * [decrypt] may wait for the signer. [deliver] isn't called if the account changed meanwhile.
     */
    suspend fun <T : Any> process(
        owner: String,
        userStarted: Boolean,
        decrypt: suspend (PendingGiftWrap) -> T?,
        deliver: (PendingGiftWrap, T) -> Unit
    ) {
        val current = synchronized(lock) { start(owner, userStarted) } ?: return
        try {
            current.mutex.withLock {
                while (true) {
                    val wrap = synchronized(lock) { takeNext(current) } ?: break
                    try {
                        val result = decrypt(wrap) ?: continue
                        if (!isCurrent(current)) break
                        deliver(wrap, result)
                    } catch (e: CancellationException) {
                        putBack(current, wrap, pause = false)
                        throw e
                    } catch (e: SignerRejectedException) {
                        putBack(current, wrap, pause = true)
                    } catch (e: SignerCancelledException) {
                        putBack(current, wrap, pause = true)
                    } catch (e: SignerUnavailableException) {
                        // Every message would fail, so keep them all for later
                        putBack(current, wrap, pause = true)
                    } catch (_: Exception) {
                        // This message can't be read. Continue with the rest.
                    }
                }
            }
        } finally {
            synchronized(lock) {
                current.workers--
                publish()
            }
        }
    }

    private fun start(owner: String, userStarted: Boolean): Session? {
        val current = session
        if (current.owner != owner) return null
        if (userStarted) current.paused = false
        if (current.paused || current.waiting.isEmpty()) return null
        current.workers++
        publish()
        return current
    }

    private fun takeNext(from: Session): PendingGiftWrap? {
        if (from !== session || from.paused) return null
        return from.waiting.removeFirstOrNull().also { publish() }
    }

    private fun isCurrent(other: Session) = synchronized(lock) { other === session }

    private fun putBack(target: Session, wrap: PendingGiftWrap, pause: Boolean) = synchronized(lock) {
        if (pause) target.paused = true
        addTo(target, wrap)
    }

    private fun addTo(target: Session, wrap: PendingGiftWrap) {
        if (target.waiting.none { it.event.id == wrap.event.id }) target.waiting.add(wrap)
        publish()
    }

    private fun publish() {
        _count.value = session.waiting.size
        _decrypting.value = session.workers > 0
    }
}
