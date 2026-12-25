package io.github.letdown2491.satori.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.ProfileData
import io.github.letdown2491.satori.repo.EditResult
import io.github.letdown2491.satori.repo.ScrupleException
import io.github.letdown2491.satori.repo.ScrupleProblem
import io.github.letdown2491.satori.repo.ScrupleRecord
import io.github.letdown2491.satori.repo.ScrupleRepository
import io.github.letdown2491.satori.repo.ScrupleState
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.scrupleProblem
import io.github.letdown2491.satori.ui.util.uiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

sealed interface ScruplePage {
    /** The balance, or an invitation to set up a wallet. The only page inside the Wallet screen. */
    data object Home : ScruplePage
    data object Setup : ScruplePage
    data class Words(val isNew: Boolean) : ScruplePage
    /** [restored] is the balance an import found, or null for a new wallet. */
    data class Ready(val restored: Long?) : ScruplePage
    data object Send : ScruplePage
    data object Receive : ScruplePage
    data object History : ScruplePage
    data object Settings : ScruplePage
}

class ScrupleViewModel(
    private val wallet: ScrupleRepository,
    private val zaps: ScrupleZaps,
    private val profileOf: (String) -> ProfileData?,
    private val fetchProfile: (String) -> Unit,
    accountChanges: StateFlow<Long>
) : ViewModel() {
    val state: StateFlow<ScrupleState> = wallet.state
    val receiving: StateFlow<ScrupleZaps.Receiving> = zaps.receiving
    val waiting: StateFlow<ScrupleZaps.Waiting> = zaps.waiting

    var page by mutableStateOf<ScruplePage>(ScruplePage.Home)
        private set
    var isBusy by mutableStateOf(false)
        private set
    var error by mutableStateOf<UiText?>(null)
        private set
    /** Only while the page that shows them is open. */
    var words by mutableStateOf<List<String>>(emptyList())
        private set
    /** The record whose details are open. */
    var openRecord by mutableStateOf<String?>(null)
        private set
    /** Another app set up a different wallet for zaps. Asks whether to replace it. */
    var askToReplace by mutableStateOf(false)
        private set

    /** Turning off zaps failed, so deleting the wallet now could lose some. Asks whether to go on. */
    var askToDeleteAnyway by mutableStateOf(false)
        private set

    private var job: Job? = null

    init {
        viewModelScope.launch {
            // What's on screen belongs to the previous account.
            accountChanges.drop(1).collect {
                job?.cancel()
                isBusy = false
                openRecord = null
                askToReplace = false
                askToDeleteAnyway = false
                show(ScruplePage.Home)
            }
        }
    }

    fun show(next: ScruplePage) {
        page = next
        error = null
        if (next !is ScruplePage.Words) words = emptyList()
    }

    fun back() {
        if (isBusy && page == ScruplePage.Setup) return
        show(ScruplePage.Home)
    }

    /** Whether Wallet is on screen. The words must not appear, or stay, when it isn't. */
    private var isOnScreen = false

    fun entered() { isOnScreen = true }

    fun left() {
        isOnScreen = false
        if (page is ScruplePage.Words) show(ScruplePage.Home)
    }

    private suspend fun openWords(isNew: Boolean) {
        val found = wallet.words()
        // Getting them can take a while, and the user may have left. They'd have to unlock again.
        if (!isOnScreen) return show(ScruplePage.Home)
        words = found
        page = ScruplePage.Words(isNew)
    }

    fun openDetails(record: ScrupleRecord?) { openRecord = record?.id; error = null }
    fun clearError() { error = null }

    fun create() = run {
        wallet.create()
        openWords(isNew = true)
    }

    fun restore(phrase: String, extraMint: String) = run {
        val mints = extraMint.trim().takeIf { it.isNotEmpty() }?.let {
            listOf(io.github.letdown2491.satori.nostr.NipScruple.mintUrl(it) ?: throw ScrupleException(ScrupleProblem.BAD_ADDRESS))
        }.orEmpty()
        page = ScruplePage.Ready(wallet.restore(phrase, mints))
        zaps.refreshReceiving()
    }

    fun showWords() = run { openWords(isNew = false) }

    fun wordsDone(isNew: Boolean, saved: Boolean) = run {
        if (saved) wallet.markWordsSaved()
        words = emptyList()
        page = if (isNew) ScruplePage.Ready(null) else ScruplePage.Home
        if (isNew) zaps.refreshReceiving()
    }

    /** Tries again after the wallet couldn't be opened. */
    fun open() = run { wallet.open() }

    /** For screens that wait for money. Problems aren't shown, since nobody asked for this. */
    suspend fun check() {
        try { wallet.refresh() } catch (_: ScrupleException) {}
    }

    /** [then] runs once it's published. */
    fun setReceiving(on: Boolean, replace: Boolean = false, then: () -> Unit = {}) = run {
        askToReplace = false
        when (val result = zaps.setReceiving(on, replace)) {
            is EditResult.Saved, is EditResult.Unchanged, EditResult.DoesNotExist -> then()
            EditResult.AlreadyExists -> askToReplace = true
            EditResult.Declined -> error = uiText(R.string.save_declined)
            EditResult.CouldNotLoad -> error = uiText(R.string.save_could_not_load)
            EditResult.Unconfirmed -> error = uiText(R.string.save_unconfirmed)
            EditResult.KeptChanging -> error = uiText(R.string.save_kept_changing)
            EditResult.ReadOnly -> error = uiText(R.string.read_only_account)
            is EditResult.Failed ->
                error = (result.error as? ScrupleException)?.let(::scrupleProblem) ?: uiText(R.string.save_failed)
            else -> error = uiText(R.string.save_failed)
        }
    }

    fun keepOther() { askToReplace = false }

    fun addMint(url: String, then: () -> Unit) = run { wallet.joinMint(url); then() }

    fun deleteWallet(anyway: Boolean = false) = run {
        askToDeleteAnyway = false
        // First, while the key is still known. Afterwards nothing could turn zaps off.
        if (!anyway && !zaps.stopReceiving()) {
            askToDeleteAnyway = true
            return@run
        }
        wallet.delete()
        page = ScruplePage.Home
    }

    fun keepWallet() { askToDeleteAnyway = false }

    fun withdraw(address: String, amount: Long, mintId: String) = run {
        val record = wallet.withdraw(address.trim(), amount, mintId)
        page = ScruplePage.Home
        openRecord = record.id
    }

    fun sendToken(amount: Long, mintId: String) = run {
        val record = wallet.sendToken(amount, mintId)
        page = ScruplePage.Home
        openRecord = record.id
    }

    fun markShared(id: String) = run { wallet.markShared(id) }

    fun receiveToken(text: String, then: (Long) -> Unit) = run { then(wallet.receiveToken(text)) }

    fun requestDeposit(amount: Long, mintId: String) = run {
        val record = wallet.requestDeposit(amount, mintId)
        page = ScruplePage.Home
        openRecord = record.id
    }

    fun retryZap(id: String) = run { zaps.retry(id) }

    fun isAddress(text: String) = wallet.isAddress(text.trim())

    fun profile(pubkey: String): ProfileData? = profileOf(pubkey) ?: null.also { fetchProfile(pubkey) }

    private fun run(block: suspend () -> Unit) {
        if (isBusy) return
        isBusy = true
        error = null
        job = viewModelScope.launch {
            try {
                block()
            } catch (e: ScrupleException) {
                error = scrupleProblem(e)
            } finally {
                isBusy = false
            }
        }
    }
}
