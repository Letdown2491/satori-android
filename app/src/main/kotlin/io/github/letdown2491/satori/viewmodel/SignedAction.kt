package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.nostr.SignerCancelledException
import io.github.letdown2491.satori.nostr.SignerRejectedException
import io.github.letdown2491.satori.nostr.SignerUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Runs a signed action such as a reaction, repost or deletion, and reports why it failed through
 * [report] as a string resource. Cancellation isn't an error.
 *
 * The signer passed to [action] stops the action if the account changed while it was signing,
 * because a signer can take a while to reply. Nothing is then sent or saved for the old account.
 */
internal class SignedAction(
    private val scope: CoroutineScope,
    private val getSigner: () -> NostrSigner?,
    private val getUserPubkey: () -> String?,
    private val report: (Int) -> Unit
) {
    /**
     * Returns null without doing anything if there's no signer. [onFinish] runs once the job ends,
     * however it ends, on whichever thread ends it.
     */
    fun launch(onFinish: () -> Unit = {}, action: suspend CoroutineScope.(NostrSigner) -> Unit): Job? {
        val signer = getSigner() ?: run {
            // Signed in without a key or signer: say so rather than doing nothing.
            if (getUserPubkey() != null) report(R.string.read_only_account)
            return null
        }
        val account = getUserPubkey()
        val checked = CheckedSigner(signer) {
            currentCoroutineContext().ensureActive()
            if (getUserPubkey() != account) throw CancellationException("The account changed")
        }
        val job = scope.launch {
            try {
                action(checked)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(errorMessage(e))
            }
        }
        // Runs even when the job is cancelled before it starts, which a finally block would miss.
        job.invokeOnCompletion { onFinish() }
        return job
    }

    /** Call after publishing. A message that reached no relay is queued until one connects. */
    fun checkSent(sentCount: Int) {
        if (sentCount == 0) report(R.string.action_no_relays)
    }

    companion object {
        fun errorMessage(e: Exception): Int = when (e) {
            is SignerRejectedException, is SignerCancelledException -> R.string.action_declined
            is SignerUnavailableException -> R.string.action_signer_unavailable
            else -> R.string.action_failed
        }
    }
}

private class CheckedSigner(
    private val signer: NostrSigner,
    private val stillCurrent: suspend () -> Unit
) : NostrSigner {
    override val pubkeyHex: String get() = signer.pubkeyHex

    override suspend fun signEvent(kind: Int, content: String, tags: List<List<String>>, createdAt: Long): NostrEvent =
        signer.signEvent(kind, content, tags, createdAt).also { stillCurrent() }

    override suspend fun nip44Encrypt(plaintext: String, peerPubkeyHex: String): String =
        signer.nip44Encrypt(plaintext, peerPubkeyHex).also { stillCurrent() }

    override suspend fun nip44Decrypt(ciphertext: String, peerPubkeyHex: String): String =
        signer.nip44Decrypt(ciphertext, peerPubkeyHex).also { stillCurrent() }
}
