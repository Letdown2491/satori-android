package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.nostr.SignerCancelledException
import io.github.letdown2491.satori.nostr.SignerRejectedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

/** Runs edits for the signed-in account, and reports every save that didn't succeed. */
class ReplaceableEventSaver(
    private val editor: ReplaceableEventEditor,
    private val scope: CoroutineScope,
    private val getSigner: () -> NostrSigner?
) {
    private val _errors = MutableSharedFlow<EditResult>(extraBufferCapacity = 8)
    val errors: SharedFlow<EditResult> = _errors

    suspend fun report(result: EditResult) {
        if (result !is EditResult.Saved && result !is EditResult.Unchanged) _errors.emit(result)
    }

    /** Nothing can be signed: the account is read-only. */
    private fun readOnly() {
        _errors.tryEmit(EditResult.ReadOnly)
    }

    fun onDeleted(pubkey: String, kind: Int, dTag: String) = editor.onDeleted(pubkey, kind, dTag)

    /** Runs account work that stops when the account changes. It won't start during a switch. */
    fun launch(work: suspend CoroutineScope.() -> Unit) = scope.launch(block = work)

    /**
     * Runs another signed action, such as a deletion, and reports it if signing fails. [onDone] runs
     * last, whatever happened.
     */
    fun withSigner(onDone: () -> Unit = {}, action: suspend (NostrSigner) -> Unit) {
        val signer = getSigner() ?: return readOnly().also { onDone() }
        scope.launch {
            try {
                action(signer)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignerRejectedException) {
                report(EditResult.Declined)
            } catch (e: SignerCancelledException) {
                report(EditResult.Declined)
            } catch (e: Exception) {
                report(EditResult.Failed(e))
            }
        }.invokeOnCompletion { onDone() }
    }

    /**
     * [onMissing] handles a list that doesn't exist. Without it, that is reported as an error.
     * [onDone] runs last, whatever happened, even if the save never started.
     */
    fun save(
        kind: Int,
        dTag: String? = null,
        create: Boolean = false,
        onMissing: (() -> Unit)? = null,
        onDone: () -> Unit = {},
        onSaved: (EditResult.Saved) -> Unit,
        transform: suspend (CurrentRevision) -> Replacement?
    ) {
        val signer = getSigner() ?: return run { readOnly(); onDone() }
        scope.launch {
            val result = editor.edit(signer, kind, dTag, create, transform)
            when {
                result is EditResult.Saved -> onSaved(result)
                // The published version already has this change, maybe from another app. Show it,
                // because this phone may still have an older one. Nothing new is published.
                result is EditResult.Unchanged && result.event != null ->
                    onSaved(EditResult.Saved(result.event, result.privateTags))
                result == EditResult.DoesNotExist && onMissing != null -> onMissing()
                else -> report(result)
            }
        }.invokeOnCompletion { onDone() }
    }
}
