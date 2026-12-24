package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.Nip13
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.relay.OutboxRouter
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.PowPreferences
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.uiText
import io.github.letdown2491.satori.ui.util.uiTextOr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class PowStatus {
    data object Idle : PowStatus()
    data class Mining(val kind: Int, val attempts: Long, val difficulty: Int) : PowStatus()
    data class Done(val relays: Int) : PowStatus()
    data class Failed(val message: UiText) : PowStatus()
}

class PowManager(
    private val powPrefs: PowPreferences,
    private val relayPool: RelayPool,
    private val outboxRouter: OutboxRouter,
    private val eventRepo: EventRepository,
    private val scope: CoroutineScope
) {
    private val _status = MutableStateFlow<PowStatus>(PowStatus.Idle)
    val status: StateFlow<PowStatus> = _status

    private val posts = OneAtATime(scope)

    val isBusy: Boolean get() = _status.value is PowStatus.Mining

    fun submitNote(
        signer: NostrSigner,
        content: String,
        tags: List<List<String>>,
        kind: Int = 1,
        replyToPubkey: String? = null,
        inboxPubkeys: Collection<String> = replyToPubkey?.let { listOf(it) } ?: emptyList(),
        onPublished: ((NostrEvent) -> Unit)? = null,
        /** Runs last, whether or not it went out. */
        onFinished: (sent: Boolean) -> Unit = {}
    ) {
        val difficulty = powPrefs.getNoteDifficulty()
        val createdAt = System.currentTimeMillis() / 1000

        posts.add {
            var sent = false
            try {
                _status.value = PowStatus.Mining(kind, 0, difficulty)

                val result = withContext(Dispatchers.Default) {
                    Nip13.mine(
                        pubkeyHex = signer.pubkeyHex,
                        kind = kind,
                        content = content,
                        tags = tags,
                        targetDifficulty = difficulty,
                        createdAt = createdAt,
                        onProgress = { attempts ->
                            _status.value = PowStatus.Mining(kind, attempts, difficulty)
                        }
                    )
                }

                val event = signer.signEvent(
                    kind = kind,
                    content = content,
                    tags = result.tags,
                    createdAt = result.createdAt
                )

                currentCoroutineContext().ensureActive()
                val msg = ClientMessage.event(event)
                // Without this it would wait in a queue, and go out on its own after the user was told it failed.
                if (relayPool.getWriteRelayUrls().isNotEmpty() && relayPool.ensureWriteRelaysConnected() == 0) {
                    showBriefly(PowStatus.Failed(uiText(R.string.pow_no_relays)))
                    return@add
                }
                val sentCount = if (inboxPubkeys.isNotEmpty()) {
                    outboxRouter.publishToInbox(msg, inboxPubkeys)
                } else {
                    relayPool.sendToWriteRelays(msg)
                }

                if (sentCount == 0) {
                    showBriefly(PowStatus.Failed(uiText(R.string.pow_no_relays)))
                    return@add
                }

                sent = true
                relayPool.trackPublish(event.id, sentCount)
                eventRepo.addEvent(event)
                onPublished?.invoke(event)

                showBriefly(PowStatus.Done(sentCount))
            } catch (e: kotlinx.coroutines.CancellationException) {
                _status.value = PowStatus.Idle
                throw e
            } catch (e: Exception) {
                showBriefly(PowStatus.Failed(uiTextOr(e.message, R.string.pow_failed)))
            } finally {
                onFinished(sent)
            }
        }
    }

    /** Shows a result for a few seconds, unless the next post starts first. */
    private fun showBriefly(result: PowStatus) {
        _status.value = result
        scope.launch {
            try {
                delay(3000)
            } finally {
                _status.compareAndSet(result, PowStatus.Idle)
            }
        }
    }

    /** Cancels the post in progress. Any others waiting are still sent. */
    fun cancel() = posts.cancelRunning()
}
