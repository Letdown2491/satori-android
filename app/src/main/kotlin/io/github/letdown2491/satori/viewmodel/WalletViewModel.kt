package io.github.letdown2491.satori.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.Bolt11
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.LocalSigner
import io.github.letdown2491.satori.nostr.Nip57
import io.github.letdown2491.satori.nostr.Nip78
import io.github.letdown2491.satori.nostr.NipA3
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.nostr.RemoteSigner
import io.github.letdown2491.satori.nostr.toHex
import android.content.ContentResolver
import io.github.letdown2491.satori.relay.RelayConfig
import io.github.letdown2491.satori.relay.RelayEvent
import io.github.letdown2491.satori.repo.AlreadyExistsException
import io.github.letdown2491.satori.repo.EditResult
import io.github.letdown2491.satori.repo.ReplaceableEventEditor
import io.github.letdown2491.satori.nostr.TagEdits
import io.github.letdown2491.satori.repo.PaymentTargetRepository
import io.github.letdown2491.satori.repo.SigningMode
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.KeyRepository
import io.github.letdown2491.satori.repo.BalanceUnit
import io.github.letdown2491.satori.repo.NwcRepository
import io.github.letdown2491.satori.repo.WalletMode
import io.github.letdown2491.satori.repo.WalletModeRepository
import io.github.letdown2491.satori.repo.WalletProvider
import android.util.Log
import io.github.letdown2491.satori.repo.WalletTransaction
import io.github.letdown2491.satori.repo.ZapSender
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.repo.messageRes
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.uiText
import io.github.letdown2491.satori.ui.util.uiTextOr
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.yield

sealed class WalletState {
    object NotConnected : WalletState()
    object Connecting : WalletState()
    data class Connected(val balanceMsats: Long) : WalletState()
    data class Error(val message: UiText) : WalletState()
}

sealed class DeleteBackupStatus {
    object Idle : DeleteBackupStatus()
    object InProgress : DeleteBackupStatus()
    object Success : DeleteBackupStatus()
    data class Error(val message: UiText) : DeleteBackupStatus()
}

sealed class NwcRestoreState {
    object Idle : NwcRestoreState()
    object Searching : NwcRestoreState()
    data class Found(val uri: String, val createdAt: Long) : NwcRestoreState()
    object NotFound : NwcRestoreState()
}

sealed class FeeState {
    object Idle : FeeState()
    object Loading : FeeState()
    data class Estimated(val feeSats: Long) : FeeState()
    object Unavailable : FeeState()
}

sealed class WalletPage {
    object Home : WalletPage()
    object ModeSelection : WalletPage()
    object NwcSetup : WalletPage()
    object SendInput : WalletPage()
    object ScanQR : WalletPage()
    data class SendAmount(val address: String) : WalletPage()
    data class SendConfirm(
        val invoice: String,
        val amountSats: Long?,
        val paymentHash: String?,
        val description: String?
    ) : WalletPage()
    data class Sending(val invoice: String) : WalletPage()
    data class SendResult(val success: Boolean, val message: UiText) : WalletPage()
    object ReceiveAmount : WalletPage()
    data class ReceiveInvoice(val invoice: String, val amountSats: Long) : WalletPage()
    data class ReceiveSuccess(val amountSats: Long) : WalletPage()
    object Transactions : WalletPage()
    object Settings : WalletPage()
    object DeleteWalletConfirm : WalletPage()
}

class WalletViewModel(
    val nwcRepo: NwcRepository,
    val walletModeRepo: WalletModeRepository,
    val eventRepo: EventRepository,
    val relayPool: RelayPool,
    val keyRepo: KeyRepository,
    private val contentResolver: ContentResolver? = null,
    private val editor: ReplaceableEventEditor,
    private val paymentTargetRepo: PaymentTargetRepository? = null,
    private val getSigner: () -> NostrSigner? = { null }
) : ViewModel() {
    private val accountScope = AccountSessionScope(viewModelScope)
    private var accountSuspended = false

    private val _walletMode = MutableStateFlow(walletModeRepo.getMode())
    val walletMode: StateFlow<WalletMode> = _walletMode

    private val _balanceUnit = MutableStateFlow(walletModeRepo.getBalanceUnit())
    val balanceUnit: StateFlow<BalanceUnit> = _balanceUnit

    fun setBalanceUnit(unit: BalanceUnit) {
        walletModeRepo.setBalanceUnit(unit)
        _balanceUnit.value = unit
    }

    private val activeProvider: WalletProvider
        get() = nwcRepo

    private val _walletState = MutableStateFlow<WalletState>(
        if (activeProvider.hasConnection()) WalletState.Connecting else WalletState.NotConnected
    )
    val walletState: StateFlow<WalletState> = _walletState

    private val _connectionString = MutableStateFlow("")
    val connectionString: StateFlow<String> = _connectionString

    /** Live status lines emitted during connection */
    private val _statusLines = MutableStateFlow<List<UiText>>(emptyList())
    val statusLines: StateFlow<List<UiText>> = _statusLines

    // Page navigation
    private val pageStack = mutableListOf<WalletPage>(WalletPage.Home)
    private val _currentPage = MutableStateFlow<WalletPage>(WalletPage.Home)
    val currentPage: StateFlow<WalletPage> = _currentPage

    // Send flow
    private val _sendInput = MutableStateFlow("")
    val sendInput: StateFlow<String> = _sendInput

    private val _sendAmount = MutableStateFlow("")
    val sendAmount: StateFlow<String> = _sendAmount

    private val _sendError = MutableStateFlow<UiText?>(null)
    val sendError: StateFlow<UiText?> = _sendError

    // Receive flow
    private val _receiveAmount = MutableStateFlow("")
    val receiveAmount: StateFlow<String> = _receiveAmount

    // Transactions
    private val _transactions = MutableStateFlow<List<WalletTransaction>>(emptyList())
    val transactions: StateFlow<List<WalletTransaction>> = _transactions

    private val _transactionsError = MutableStateFlow<UiText?>(null)
    val transactionsError: StateFlow<UiText?> = _transactionsError

    /** Incremented when new profiles arrive for transaction counterparties, to trigger UI refresh. */
    private val _profileRefreshKey = MutableStateFlow(0)
    val profileRefreshKey: StateFlow<Int> = _profileRefreshKey

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading

    // Fee estimation
    private val _feeState = MutableStateFlow<FeeState>(FeeState.Idle)
    val feeState: StateFlow<FeeState> = _feeState

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore

    private val _hasMoreTransactions = MutableStateFlow(true)
    val hasMoreTransactions: StateFlow<Boolean> = _hasMoreTransactions

    // Lightning address
    private val _lightningAddress = MutableStateFlow<String?>(null)
    val lightningAddress: StateFlow<String?> = _lightningAddress

    // NWC node info (alias + supported methods) — fetched once post-connect.
    val nwcNodeAlias: StateFlow<String?> = nwcRepo.nodeAlias
    val nwcSupportedMethods: StateFlow<List<String>> = nwcRepo.supportedMethods

    // NWC connection metadata for the Wallet Info expandable in settings.
    val nwcConnectionInfo: StateFlow<NwcRepository.ConnectionInfo?> = nwcRepo.connectionInfo

    // NWC connection-string restore from NIP-78 backup (per NWC_BACKUP_PARITY.md)
    private val _nwcRestoreState = MutableStateFlow<NwcRestoreState>(NwcRestoreState.Idle)
    val nwcRestoreState: StateFlow<NwcRestoreState> = _nwcRestoreState
    private var nwcRestoreJob: Job? = null

    // Delete relay backup
    private val _deleteBackupStatus = MutableStateFlow<DeleteBackupStatus>(DeleteBackupStatus.Idle)
    val deleteBackupStatus: StateFlow<DeleteBackupStatus> = _deleteBackupStatus

    /**
     * Wipe per-wallet display state so swapping wallets doesn't carry the
     * previous wallet's transactions, pagination or lightning address over.
     */
    private fun clearWalletDisplayState() {
        _transactions.value = emptyList()
        _transactionsError.value = null
        _hasMoreTransactions.value = true
        _lightningAddress.value = null
    }

    private var connectJob: Job? = null
    private var statusCollectJob: Job? = null
    private var connectionMonitorJob: Job? = null
    private val httpClient get() = io.github.letdown2491.satori.relay.HttpClientFactory.getLightningClient()

    init {
        // Backup queries must bypass event dedup so events already seen
        // earlier in the session are still returned.
        relayPool.registerDedupBypass("nwc-restore-")

        val mode = walletModeRepo.getMode()
        when (mode) {
            WalletMode.NWC -> {
                if (nwcRepo.hasConnection()) {
                    _connectionString.value = nwcRepo.getConnectionString() ?: ""
                    connectNwcWallet(nwcRepo.getConnectionString() ?: "")
                }
            }
            WalletMode.NONE -> {}
        }

        // Auto-navigate to success screen when an incoming payment is received
        viewModelScope.launch {
            nwcRepo.paymentReceived.collect { amountMsats ->
                if (!accountSuspended && _walletMode.value == WalletMode.NWC && _currentPage.value is WalletPage.ReceiveInvoice) {
                    val amountSats = amountMsats / 1000
                    pageStack.removeAt(pageStack.lastIndex)
                    val successPage = WalletPage.ReceiveSuccess(amountSats)
                    pageStack.add(successPage)
                    _currentPage.value = successPage
                    refreshBalance()
                }
            }
        }
    }

    // --- NIP-A3 payment targets ---

    private val _paymentTargets = MutableStateFlow<List<NipA3.PaymentTarget>>(emptyList())
    val paymentTargets: StateFlow<List<NipA3.PaymentTarget>> = _paymentTargets

    private val _paymentTargetsLoading = MutableStateFlow(false)
    val paymentTargetsLoading: StateFlow<Boolean> = _paymentTargetsLoading

    private val _paymentTargetsError = MutableStateFlow<UiText?>(null)
    val paymentTargetsError: StateFlow<UiText?> = _paymentTargetsError

    private val _paymentTargetsDirty = MutableStateFlow(false)
    val paymentTargetsDirty: StateFlow<Boolean> = _paymentTargetsDirty

    /**
     * Seed from the local cache, then read back the newest kind 10133 from the
     * network before editing — it's a replaceable event, so saving on top of a
     * stale copy would clobber targets added from another client.
     */
    fun loadPaymentTargets() {
        val repo = paymentTargetRepo ?: return
        // These belong to the account, so an anonymous session can't see or change them
        if (keyRepo.identity.isAnonymous) return
        val me = keyRepo.getPubkeyHex() ?: return
        _paymentTargetsError.value = null
        _paymentTargetsDirty.value = false
        _paymentTargets.value = repo.getTargets(me) ?: emptyList()
        _paymentTargetsLoading.value = true
        accountScope.launch {
            try {
                val subId = "own-paytgt"
                val filter = Filter(kinds = listOf(NipA3.KIND), authors = listOf(me), limit = 1)
                val reqMsg = ClientMessage.req(subId, filter)
                for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
                    relayPool.sendToRelayOrEphemeral(url, reqMsg, skipBadCheck = true)
                }
                relayPool.sendToAll(reqMsg)

                val result = withTimeoutOrNull(4000L) {
                    relayPool.relayEvents.first {
                        it.subscriptionId == subId && it.event.kind == NipA3.KIND && it.event.pubkey == me
                    }
                }

                val closeMsg = ClientMessage.close(subId)
                for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
                    relayPool.sendToRelay(url, closeMsg)
                }
                relayPool.sendToAll(closeMsg)

                if (result != null) {
                    repo.updateFromEvent(result.event)
                    if (!_paymentTargetsDirty.value) {
                        _paymentTargets.value = repo.getTargets(me) ?: emptyList()
                    }
                }
            } finally {
                _paymentTargetsLoading.value = false
            }
        }
    }

    fun addPaymentTarget(typeRaw: String, authority: String): Boolean {
        val type = NipA3.normalizeType(typeRaw)
        if (type == null) {
            _paymentTargetsError.value = uiText(R.string.pt_err_type)
            return false
        }
        val trimmedAuthority = authority.trim()
        if (!NipA3.isValidAuthority(trimmedAuthority)) {
            _paymentTargetsError.value = uiText(R.string.pt_err_address)
            return false
        }
        if (type == "lightning" && !NipA3.isReusableLightningTarget(trimmedAuthority)) {
            _paymentTargetsError.value =
                uiText(R.string.pt_err_lightning)
            return false
        }
        if ((type == "bitcoin" || type == "bip352") && NipA3.isBitcoinTestnetAddress(trimmedAuthority)) {
            _paymentTargetsError.value =
                uiText(R.string.pt_err_btc_testnet)
            return false
        }
        if (type == "scruple") {
            when (NipA3.scrupleNetwork(trimmedAuthority)) {
                NipA3.ScrupleNetwork.MAINNET -> Unit
                NipA3.ScrupleNetwork.TESTNET, NipA3.ScrupleNetwork.DEVNET -> {
                    _paymentTargetsError.value =
                        uiText(R.string.pt_err_xsl_testnet)
                    return false
                }
                null -> {
                    _paymentTargetsError.value =
                        uiText(R.string.pt_err_xsl_invalid)
                    return false
                }
            }
        }
        // One address per type: replacing an address means removing the existing
        // entry first, so a stale address can never linger alongside its successor.
        if (_paymentTargets.value.any { it.type == type }) {
            _paymentTargetsError.value =
                uiText(R.string.pt_err_duplicate, NipA3.displayName(type))
            return false
        }
        val target = NipA3.PaymentTarget(type, trimmedAuthority)
        _paymentTargetsError.value = null
        beginPaymentTargetsDraft()
        _paymentTargets.value = _paymentTargets.value + target
        return true
    }

    fun removePaymentTarget(target: NipA3.PaymentTarget) {
        beginPaymentTargetsDraft()
        _paymentTargets.value = _paymentTargets.value - target
    }

    /** What was shown before the first unpublished change. */
    private var paymentTargetsShown: List<NipA3.PaymentTarget> = emptyList()

    private fun beginPaymentTargetsDraft() {
        if (!_paymentTargetsDirty.value) paymentTargetsShown = _paymentTargets.value
        _paymentTargetsDirty.value = true
    }

    /** Publishes only the user's changes. Returns true once a relay accepts them. */
    suspend fun publishPaymentTargets(): Boolean {
        val signer = getSigner() ?: return false
        if (!keyRepo.identity.ownsAccountSettings(signer.pubkeyHex)) return false
        val chosen = _paymentTargets.value
        val before = if (_paymentTargetsDirty.value) paymentTargetsShown else chosen
        val addedTypes = (chosen - before.toSet()).map { it.type }.toSet()
        val result = editor.edit(signer, NipA3.KIND, create = true) { current ->
            val published = current.event?.let(NipA3::parse).orEmpty()
            // One address per type: don't add next to one the user hasn't seen.
            if (published.any { it.type in addedTypes && it !in before && it !in chosen }) {
                throw AlreadyExistsException()
            }
            TagEdits.applyChanges(current, NipA3.buildTags(before), NipA3.buildTags(chosen))
        }
        val event = when (result) {
            is EditResult.Saved -> result.event
            is EditResult.Unchanged -> result.event
            else -> {
                _paymentTargetsError.value = if (result == EditResult.AlreadyExists) {
                    uiText(R.string.pt_err_added_elsewhere)
                } else uiText(R.string.pt_err_save)
                return false
            }
        }
        if (event != null) paymentTargetRepo?.updateFromEvent(event)
        if (_paymentTargets.value == chosen && keyRepo.getPubkeyHex() == signer.pubkeyHex) {
            if (event != null) _paymentTargets.value = NipA3.parse(event)
            _paymentTargetsDirty.value = false
        }
        _paymentTargetsError.value = null
        return true
    }

    // --- Navigation ---

    fun navigateTo(page: WalletPage) {
        pageStack.add(page)
        _currentPage.value = page
    }

    fun navigateBack(): Boolean {
        if (pageStack.size <= 1) return false
        val leaving = pageStack.removeAt(pageStack.lastIndex)
        if (leaving is WalletPage.SendConfirm) clearFeeState()
        _currentPage.value = pageStack.last()
        return true
    }

    fun navigateHome() {
        pageStack.clear()
        pageStack.add(WalletPage.Home)
        _currentPage.value = WalletPage.Home
        _sendInput.value = ""
        _sendAmount.value = ""
        _sendError.value = null
        _receiveAmount.value = ""
    }

    val isOnHome: Boolean get() = pageStack.size <= 1

    // --- Wallet Mode Selection ---

    fun selectNwcMode() {
        navigateTo(WalletPage.NwcSetup)
        searchNwcBackup()
    }

    // --- NWC backup (NIP-78 kind 30078, d=nwc-wallet-backup) ---
    //
    // Cross-platform with iOS per `NWC_BACKUP_PARITY.md`. Publish on every
    // successful connect (best-effort); search on NWC setup screen open and
    // surface a "Restore previous wallet" affordance when found.

    private fun searchNwcBackup() {
        val signer = buildSigner() ?: run {
            _nwcRestoreState.value = NwcRestoreState.NotFound
            return
        }
        // Don't re-search while one is in flight or already has a result the
        // user hasn't dismissed yet.
        if (_nwcRestoreState.value is NwcRestoreState.Searching) return
        nwcRestoreJob?.cancel()
        _nwcRestoreState.value = NwcRestoreState.Searching
        nwcRestoreJob = accountScope.launch {
            try {
                relayPool.ensureWriteRelaysConnected()
                val pubkey = signer.pubkeyHex
                val subId = "nwc-restore-${System.currentTimeMillis()}"
                val filter = Nip78.nwcBackupFilter(pubkey)
                val seenIds = mutableSetOf<String>()
                val events = mutableListOf<NostrEvent>()
                var eoseCount = 0
                val collectJob = launch {
                    relayPool.relayEvents.collect { relayEvent: RelayEvent ->
                        if (relayEvent.subscriptionId == subId && seenIds.add(relayEvent.event.id)) {
                            events.add(relayEvent.event)
                        }
                    }
                }
                val eoseJob = launch {
                    relayPool.eoseSignals.collect { id ->
                        if (id == subId) eoseCount++
                    }
                }
                yield()
                val allCount = relayPool.getRelayUrls().size
                val minEose = (allCount * 2 + 2) / 3
                relayPool.sendToAll(ClientMessage.req(subId, filter))
                withTimeoutOrNull(10_000) {
                    while (eoseCount < allCount) {
                        delay(200)
                        if (eoseCount >= minEose && events.isNotEmpty()) break
                    }
                }
                collectJob.cancel()
                eoseJob.cancel()
                relayPool.closeOnAllRelays(subId)

                val newest = events
                    .filter { !it.content.isBlank() }
                    .maxByOrNull { it.created_at }
                if (newest == null) {
                    _nwcRestoreState.value = NwcRestoreState.NotFound
                    return@launch
                }
                val uri = withContext(Dispatchers.Default) {
                    Nip78.decryptNwcBackup(signer, newest)
                }
                if (uri.isNullOrBlank()) {
                    _nwcRestoreState.value = NwcRestoreState.NotFound
                } else {
                    // Don't offer to restore if it's already the active connection.
                    val active = nwcRepo.getConnectionString()
                    if (active != null && active.trim() == uri.trim()) {
                        _nwcRestoreState.value = NwcRestoreState.NotFound
                    } else {
                        _nwcRestoreState.value = NwcRestoreState.Found(uri, newest.created_at)
                    }
                }
            } catch (_: Exception) {
                _nwcRestoreState.value = NwcRestoreState.NotFound
            }
        }
    }

    fun restoreFromNwcBackup() {
        val state = _nwcRestoreState.value
        if (state is NwcRestoreState.Found) {
            _nwcRestoreState.value = NwcRestoreState.Idle
            _connectionString.value = state.uri
            connectNwcWallet(state.uri)
        }
    }

    fun dismissNwcRestore() {
        nwcRestoreJob?.cancel()
        _nwcRestoreState.value = NwcRestoreState.Idle
    }

    private suspend fun publishNwcBackup(uri: String) {
        val signer = buildSigner() ?: return
        val trimmed = uri.trim()
        if (trimmed.isEmpty()) return
        try {
            relayPool.ensureWriteRelaysConnected()
            val event = withContext(Dispatchers.Default) {
                Nip78.createNwcBackupEvent(signer, trimmed)
            }
            val sent = relayPool.sendToWriteRelays(ClientMessage.event(event))
            Log.d("NwcBackup", "publish: sent to $sent relays")
        } catch (e: Exception) {
            Log.d("NwcBackup", "publish failed (non-fatal): ${e.message}")
        }
    }

    // --- NWC Connection ---

    fun updateConnectionString(value: String) {
        _connectionString.value = value
    }

    fun connectNwcWallet(uri: String = _connectionString.value, silent: Boolean = false) {
        val trimmed = uri.trim()
        if (trimmed.isEmpty()) return

        val parsed = io.github.letdown2491.satori.nostr.Nip47.parseConnectionString(trimmed)
        if (parsed == null) {
            _walletState.value = WalletState.Error(uiText(R.string.wallet_err_invalid_connection))
            return
        }

        walletModeRepo.setMode(WalletMode.NWC)
        _walletMode.value = WalletMode.NWC
        _statusLines.value = emptyList()
        if (!silent) _walletState.value = WalletState.Connecting
        nwcRepo.saveConnectionString(trimmed)
        _connectionString.value = trimmed

        // Extract lud16 from NWC URI if present
        if (parsed.lud16 != null) {
            _lightningAddress.value = parsed.lud16
        }

        startStatusCollection(nwcRepo)
        nwcRepo.connect()
        startConnectionMonitor(nwcRepo)
    }

    // --- Shared connection helpers ---

    private fun startStatusCollection(provider: WalletProvider) {
        statusCollectJob?.cancel()
        statusCollectJob = accountScope.launch {
            provider.statusLog.collect { line ->
                _statusLines.value = _statusLines.value + UiText.Raw(line)
            }
        }
    }

    private fun startConnectionMonitor(provider: WalletProvider) {
        connectJob?.cancel()
        val timeoutMs = 20_000L
        connectJob = accountScope.launch {
            val connected = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                provider.isConnected.first { it }
            }
            if (connected == null && _walletState.value !is WalletState.Connected) {
                _statusLines.value = _statusLines.value + uiText(R.string.wallet_err_timeout)
                _walletState.value = WalletState.Error(uiText(R.string.wallet_err_timeout))
            }
        }

        connectionMonitorJob?.cancel()
        connectionMonitorJob = accountScope.launch {
            provider.isConnected.collect { connected ->
                if (connected) {
                    val result = provider.fetchBalance()
                    result.fold(
                        onSuccess = { balanceMsats ->
                            _walletState.value = WalletState.Connected(balanceMsats)
                        },
                        onFailure = { e ->
                            _walletState.value = WalletState.Error(uiTextOr(e.message, R.string.wallet_err_balance))
                        }
                    )
                    // Fetch NWC node info (alias / methods) so the dashboard top
                    // bar and Wallet Info expandable can render it.
                    if (provider === nwcRepo) {
                        launch { nwcRepo.fetchNodeInfo() }
                        // Best-effort cross-device backup of the URI per
                        // NWC_BACKUP_PARITY.md. Publish each connect so a
                        // reconnect / wallet swap replaces the prior backup.
                        val uri = nwcRepo.getConnectionString()
                        if (!uri.isNullOrBlank()) {
                            launch { publishNwcBackup(uri) }
                        }
                    }
                    // Once the wallet finishes connecting, leave the setup
                    // screen and land on Home — otherwise currentPage stays
                    // at NwcSetup and the Scaffold's "Wallet"
                    // TopAppBar keeps showing over the dashboard. Guarded
                    // to the setup pages so a connect-during-navigation
                    // doesn't pop the user out of an unrelated sub-page.
                    val page = _currentPage.value
                    if (page is WalletPage.NwcSetup) {
                        pageStack.clear()
                        pageStack.add(WalletPage.Home)
                        _currentPage.value = WalletPage.Home
                    }
                }
            }
        }
    }

    fun refreshBalance() {
        accountScope.launch {
            val result = activeProvider.fetchBalance()
            result.fold(
                onSuccess = { balanceMsats ->
                    _walletState.value = WalletState.Connected(balanceMsats)
                },
                onFailure = { e ->
                    _walletState.value = WalletState.Error(uiTextOr(e.message, R.string.wallet_err_balance))
                }
            )
        }
    }

    fun deleteWallet() {
        connectJob?.cancel()
        statusCollectJob?.cancel()
        connectionMonitorJob?.cancel()

        when (_walletMode.value) {
            WalletMode.NWC -> {
                nwcRepo.disconnect()
                nwcRepo.clearConnection()
            }
            WalletMode.NONE -> {}
        }

        walletModeRepo.setMode(WalletMode.NONE)
        _walletMode.value = WalletMode.NONE
        _walletState.value = WalletState.NotConnected
        _connectionString.value = ""
        _statusLines.value = emptyList()
        clearWalletDisplayState()

        pageStack.clear()
        pageStack.add(WalletPage.Home)
        _currentPage.value = WalletPage.Home
    }

    fun disconnectWallet() {
        connectJob?.cancel()
        statusCollectJob?.cancel()
        connectionMonitorJob?.cancel()

        when (_walletMode.value) {
            WalletMode.NWC -> {
                nwcRepo.disconnect()
                nwcRepo.clearConnection()
            }
            WalletMode.NONE -> {}
        }

        walletModeRepo.setMode(WalletMode.NONE)
        _walletMode.value = WalletMode.NONE
        _walletState.value = WalletState.NotConnected
        _connectionString.value = ""
        _statusLines.value = emptyList()
        clearWalletDisplayState()
        navigateHome()
    }

    /**
     * Suspend the active wallet connection for an account switch without clearing
     * stored credentials. The new account's wallet will be loaded by refreshState()
     * after the repo reload completes.
     */
    suspend fun suspendForAccountSwitch() {
        accountSuspended = true
        navigateHome()
        accountScope.stop()
        nwcRepo.disconnectAndJoin()

        _walletMode.value = WalletMode.NONE
        _walletState.value = WalletState.NotConnected
        _connectionString.value = ""
        _statusLines.value = emptyList()
        clearWalletDisplayState()
        navigateHome()
        clearFeeState()
        _isLoading.value = false
        _isLoadingMore.value = false
        _nwcRestoreState.value = NwcRestoreState.Idle
        _deleteBackupStatus.value = DeleteBackupStatus.Idle
    }

    fun refreshState() {
        accountScope.start()
        accountSuspended = false
        _balanceUnit.value = walletModeRepo.getBalanceUnit()
        _walletMode.value = walletModeRepo.getMode()
        val mode = _walletMode.value
        val provider = activeProvider

        if (!provider.hasConnection()) {
            _walletState.value = WalletState.NotConnected
            return
        }

        if (provider.isConnected.value) {
            refreshBalance()
        } else if (_walletState.value is WalletState.Connected) {
            // Was previously connected — reconnect silently
            when (mode) {
                WalletMode.NWC -> connectNwcWallet(nwcRepo.getConnectionString() ?: "", silent = true)
                WalletMode.NONE -> {}
            }
        } else {
            when (mode) {
                WalletMode.NWC -> connectNwcWallet(nwcRepo.getConnectionString() ?: "")
                WalletMode.NONE -> {}
            }
        }
    }

    // --- Send flow ---

    fun updateSendInput(value: String) {
        _sendInput.value = value
        _sendError.value = null
    }

    fun setSendAmount(value: String) {
        _sendAmount.value = value
    }

    fun updateSendAmount(digit: Char) {
        val current = _sendAmount.value
        if (current.length < 10) {
            _sendAmount.value = current + digit
        }
    }

    fun sendAmountBackspace() {
        val current = _sendAmount.value
        if (current.isNotEmpty()) {
            _sendAmount.value = current.dropLast(1)
        }
    }

    fun processInput(input: String = _sendInput.value) {
        val trimmed = input.trim()
            .removePrefix("lightning:").removePrefix("LIGHTNING:")
            .let { it.removePrefix("bitcoin:").removePrefix("BITCOIN:") }
        _sendError.value = null

        when {
            trimmed.lowercase().startsWith("lnbc") -> {
                val decoded = Bolt11.decode(trimmed)
                if (decoded == null) {
                    _sendError.value = uiText(R.string.wallet_err_bolt11)
                    return
                }
                if (decoded.isExpired()) {
                    _sendError.value = uiText(R.string.wallet_err_invoice_expired)
                    return
                }
                navigateTo(WalletPage.SendConfirm(
                    invoice = trimmed,
                    amountSats = decoded.amountSats,
                    paymentHash = decoded.paymentHash,
                    description = decoded.description
                ))
            }
            trimmed.contains("@") && trimmed.contains(".") -> {
                _sendAmount.value = ""
                navigateTo(WalletPage.SendAmount(trimmed))
            }
            else -> {
                _sendError.value = uiText(R.string.wallet_err_send_input)
            }
        }
    }

    fun resolveLightningAddress(address: String, amountSats: Long) {
        _isLoading.value = true
        accountScope.launch {
            try {
                val payInfo = Nip57.resolveLud16(address, httpClient)
                if (payInfo == null) {
                    _sendError.value = uiText(R.string.wallet_err_resolve)
                    _isLoading.value = false
                    return@launch
                }

                val amountMsats = amountSats * 1000
                if (amountMsats < payInfo.minSendable || amountMsats > payInfo.maxSendable) {
                    _sendError.value = uiText(R.string.wallet_err_amount_range, "%,d".format(payInfo.minSendable / 1000), "%,d".format(payInfo.maxSendable / 1000))
                    _isLoading.value = false
                    return@launch
                }

                val invoice = Nip57.fetchSimpleInvoice(payInfo.callback, amountMsats, httpClient)
                if (invoice == null) {
                    _sendError.value = uiText(R.string.wallet_err_fetch_invoice)
                    _isLoading.value = false
                    return@launch
                }

                // The server chooses the invoice, so make sure it asks for what the user entered.
                Bolt11.checkPayable(invoice, amountMsats)?.let {
                    _sendError.value = uiText(it.messageRes())
                    return@launch
                }
                val decoded = Bolt11.decode(invoice) ?: return@launch
                navigateTo(WalletPage.SendConfirm(
                    invoice = invoice,
                    amountSats = decoded.amountSats,
                    paymentHash = decoded.paymentHash,
                    description = decoded.description ?: address
                ))
            } catch (e: Exception) {
                _sendError.value = uiTextOr(e.message, R.string.wallet_err_resolve_address)
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun prepareFee() {
        // NWC has no fee quote; the wallet service sets the fee when it pays.
        _feeState.value = FeeState.Unavailable
    }

    private fun clearFeeState() {
        _feeState.value = FeeState.Idle
    }

    fun payInvoice(invoice: String) {
        navigateTo(WalletPage.Sending(invoice))
        accountScope.launch {
            clearFeeState()

            val result = activeProvider.payInvoice(invoice)

            result.fold(
                onSuccess = {
                    pageStack.removeAt(pageStack.lastIndex)
                    val resultPage = WalletPage.SendResult(true, uiText(R.string.wallet_payment_sent))
                    pageStack.add(resultPage)
                    _currentPage.value = resultPage
                    refreshBalance()
                },
                onFailure = { e ->
                    pageStack.removeAt(pageStack.lastIndex)
                    val resultPage = WalletPage.SendResult(false, uiTextOr(e.message, R.string.wallet_payment_failed))
                    pageStack.add(resultPage)
                    _currentPage.value = resultPage
                }
            )
        }
    }

    // --- Receive flow ---

    fun updateReceiveAmount(digit: Char) {
        val current = _receiveAmount.value
        if (current.length >= 12) return
        if (digit == '.') {
            if (current.contains('.')) return
            _receiveAmount.value = if (current.isEmpty()) "0." else "$current."
            return
        }
        _receiveAmount.value = current + digit
    }

    fun receiveAmountBackspace() {
        val current = _receiveAmount.value
        if (current.isNotEmpty()) {
            _receiveAmount.value = current.dropLast(1)
        }
    }

    fun setReceiveAmount(value: String) {
        _receiveAmount.value = value
    }

    fun generateInvoice(amountSats: Long, description: String = "", expirySecs: Int = 3600) {
        _isLoading.value = true
        accountScope.launch {
            val result = activeProvider.makeInvoice(amountSats * 1000, description, expirySecs)
            result.fold(
                onSuccess = { invoice ->
                    navigateTo(WalletPage.ReceiveInvoice(invoice, amountSats))
                },
                onFailure = { e ->
                    _sendError.value = uiTextOr(e.message, R.string.wallet_err_create_invoice)
                }
            )
            _isLoading.value = false
        }
    }

    // --- Transactions ---

    fun loadTransactions() {
        _isLoading.value = true
        _transactionsError.value = null
        _hasMoreTransactions.value = true
        accountScope.launch {
            // Fetch zap receipts in the background (don't block)
            val zapJob = launch { fetchUserZapReceipts() }

            // Show transactions immediately using whatever zap data we already have cached
            val mapped = withContext(Dispatchers.IO) {
                val zapMaps = eventRepo.getZapReceiptCounterparties()
                val result = activeProvider.listTransactions()
                result.map { txs -> enrichTransactions(txs, zapMaps) }
            }
            mapped.fold(
                onSuccess = { txs ->
                    _transactions.value = dedupTransactions(txs)
                    _hasMoreTransactions.value = txs.size >= 50
                    requestMissingProfiles(txs)
                },
                onFailure = { e -> _transactionsError.value = uiTextOr(e.message, R.string.wallet_err_transactions) }
            )
            _isLoading.value = false

            // After zap receipts arrive, re-enrich to pick up newly fetched counterparties
            zapJob.join()
            val current = _transactions.value
            if (current.isNotEmpty()) {
                val reEnriched = withContext(Dispatchers.IO) {
                    val zapMaps = eventRepo.getZapReceiptCounterparties()
                    enrichTransactions(current, zapMaps)
                }
                if (reEnriched != current) {
                    _transactions.value = dedupTransactions(reEnriched)
                    requestMissingProfiles(reEnriched)
                }
            }
        }
    }

    /**
     * Collapse exact backend duplicates and order transactions deterministically.
     *
     * A self-send surfaces as two records sharing one payment hash — one
     * outgoing, one incoming. Both legs must survive (we only drop repeats of
     * the same (paymentHash, type)), and on a timestamp tie the incoming
     * "received" leg sorts above its outgoing "sent" leg so the conclusion of
     * the payment reads on top. Mirrors iOS WalletStore.dedupTransactions.
     */
    private fun dedupTransactions(txs: List<WalletTransaction>): List<WalletTransaction> =
        txs.distinctBy { it.paymentHash to it.type }
            .sortedWith(
                compareByDescending<WalletTransaction> { it.settledAt ?: it.createdAt }
                    .thenBy { if (it.type == "incoming") 0 else 1 }
            )

    private fun enrichTransactions(
        txs: List<WalletTransaction>,
        zapMaps: EventRepository.ZapCounterpartyMaps
    ): List<WalletTransaction> {
        return txs.map { tx ->
            if (tx.counterpartyPubkey != null) tx
            else {
                val pubkey = extractCounterpartyPubkey(tx, zapMaps)
                if (pubkey != null && tx.type == "outgoing") {
                    ZapSender.persistRecipient(tx.paymentHash, pubkey)
                }
                tx.copy(counterpartyPubkey = pubkey)
            }
        }
    }

    private fun requestMissingProfiles(txs: List<WalletTransaction>) {
        val missing = txs.mapNotNull { it.counterpartyPubkey }
            .distinct()
            .filter { eventRepo.getProfileData(it) == null }
        missing.forEach { eventRepo.requestProfileIfMissing(it) }
        if (missing.isNotEmpty()) {
            accountScope.launch {
                delay(3_000)
                _profileRefreshKey.value++
            }
        }
    }

    fun loadMoreTransactions() {
        if (_isLoadingMore.value) return
        _isLoadingMore.value = true
        accountScope.launch {
            val currentSize = _transactions.value.size
            val mapped = withContext(Dispatchers.IO) {
                val zapMaps = eventRepo.getZapReceiptCounterparties()
                val result = activeProvider.listTransactions(limit = 50, offset = currentSize)
                result.map { txs ->
                    txs.map { tx ->
                        if (tx.counterpartyPubkey != null) tx
                        else {
                            val pubkey = extractCounterpartyPubkey(tx, zapMaps)
                            if (pubkey != null && tx.type == "outgoing") {
                                ZapSender.persistRecipient(tx.paymentHash, pubkey)
                            }
                            tx.copy(counterpartyPubkey = pubkey)
                        }
                    }
                }
            }
            mapped.fold(
                onSuccess = { txs ->
                    _transactions.value = dedupTransactions(_transactions.value + txs)
                    _hasMoreTransactions.value = txs.size >= 50
                    val missing = txs.mapNotNull { it.counterpartyPubkey }
                        .distinct()
                        .filter { eventRepo.getProfileData(it) == null }
                    missing.forEach { eventRepo.requestProfileIfMissing(it) }
                    if (missing.isNotEmpty()) {
                        accountScope.launch {
                            delay(3_000)
                            _profileRefreshKey.value++
                        }
                    }
                },
                onFailure = { /* silently ignore pagination errors */ }
            )
            _isLoadingMore.value = false
        }
    }

    /**
     * One-shot relay queries for kind 9735 zap receipts involving the current user.
     * Fetches both incoming (p tag = us) and outgoing (P tag = us) receipts.
     * Events auto-persist to ObjectBox via the normal relay event pipeline.
     */
    private suspend fun fetchUserZapReceipts() {
        // This would ask relays for the real account during an anonymous session
        if (keyRepo.identity.isAnonymous) return
        val pubkey = keyRepo.getPubkeyHex() ?: run {
            Log.d("WalletBackup", "fetchUserZapReceipts: no pubkey")
            return
        }
        val ts = System.currentTimeMillis()

        // Incoming: receipts where we're the recipient (lowercase p tag)
        val inSubId = "zap-rcpt-in-$ts"
        val inFilter = Filter(kinds = listOf(9735), pTags = listOf(pubkey), limit = 1000)
        relayPool.sendToReadRelays(ClientMessage.req(inSubId, inFilter))

        // Outgoing: receipts where we're the sender (uppercase P tag)
        // Not all relays index #P, but those that do will return our outgoing zap receipts.
        val outSubId = "zap-rcpt-out-$ts"
        val outFilter = Filter(kinds = listOf(9735), bigPTags = listOf(pubkey), limit = 1000)
        relayPool.sendToReadRelays(ClientMessage.req(outSubId, outFilter))

        // Wait for EOSE from both in parallel
        coroutineScope {
            launch { withTimeoutOrNull(5_000) { relayPool.eoseSignals.first { it == inSubId } } }
            launch { withTimeoutOrNull(5_000) { relayPool.eoseSignals.first { it == outSubId } } }
        }
        relayPool.closeOnAllRelays(inSubId)
        relayPool.closeOnAllRelays(outSubId)
    }

    /**
     * Extract the counterparty pubkey from a transaction.
     * Uses persisted zap receipts (kind 9735) from ObjectBox — survives app restarts.
     * Falls back to ZapSender in-memory map and description parsing.
     */
    private fun extractCounterpartyPubkey(
        tx: WalletTransaction,
        zapMaps: EventRepository.ZapCounterpartyMaps
    ): String? {
        if (tx.type == "outgoing") {
            zapMaps.recipients[tx.paymentHash]?.let { return it }
            ZapSender.getZapRecipient(tx.paymentHash)?.let { return it }
        } else {
            zapMaps.senders[tx.paymentHash]?.let { return it }
        }

        // Fuzzy match by amount + timestamp (handles wrapped invoices)
        val bucket = tx.createdAt / 60
        for (off in -5L..5L) {
            val key = "${tx.amountMsats}:${bucket + off}"
            zapMaps.byAmountTime[key]?.let { (sender, recipient) ->
                if (tx.type == "outgoing" && recipient != null) return recipient
                if (tx.type == "incoming" && sender != null) return sender
            }
        }

        // Fallback: try parsing description as kind 9734 zap request
        val desc = tx.description ?: return null
        return try {
            val event = NostrEvent.fromJson(desc)
            if (event.kind != 9734) return null
            if (tx.type == "outgoing") {
                event.tags.firstOrNull { it.size >= 2 && it[0] == "p" }?.get(1)
            } else {
                event.pubkey
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getProfileData(pubkey: String) = eventRepo.getProfileData(pubkey)

    // --- Relay Backup / Restore ---

    /** Signs wallet backups, so it isn't available during an anonymous session. */
    private fun buildSigner(): NostrSigner? {
        if (keyRepo.identity.isAnonymous) return null
        return when (keyRepo.getSigningMode()) {
            SigningMode.LOCAL -> {
                val keypair = keyRepo.getKeypair() ?: return null
                LocalSigner(keypair.privkey, keypair.pubkey)
            }
            SigningMode.REMOTE -> {
                val pubkey = keyRepo.getPubkeyHex() ?: return null
                val pkg = keyRepo.getSignerPackage() ?: return null
                val cr = contentResolver ?: return null
                RemoteSigner(pubkey, cr, pkg)
            }
            // Shares the account's connection
            SigningMode.BUNKER -> getSigner()?.takeIf { it.pubkeyHex == keyRepo.getPubkeyHex() }
            SigningMode.READ_ONLY -> null
        }
    }

    // --- Relay Backup Status & Delete ---

    fun resetDeleteBackupStatus() {
        _deleteBackupStatus.value = DeleteBackupStatus.Idle
    }

    /**
     * Tombstone only the NWC connection backup (kind 30078, d-tag
     * `nwc-wallet-backup`) on relays, and nothing else. Shares [_deleteBackupStatus] for UI feedback.
     */
    fun deleteNwcRelayBackup() = tombstoneRelayBackup(Nip78.NWC_BACKUP_D_TAG)

    /**
     * Publish an empty kind 30078 tombstone (replaceable by d-tag) for [dTag]
     * so relays replace the stored backup with a deleted marker. Never widen
     * this to every kind 30078 event: other apps keep their data there.
     */
    private fun tombstoneRelayBackup(dTag: String) {
        val signer = buildSigner() ?: run {
            _deleteBackupStatus.value = DeleteBackupStatus.Error(uiText(R.string.wallet_err_no_key))
            return
        }
        _deleteBackupStatus.value = DeleteBackupStatus.InProgress
        accountScope.launch {
            try {
                relayPool.ensureWriteRelaysConnected()
                val tombstone = withContext(Dispatchers.Default) {
                    Nip78.createDeleteEventForDTag(signer, dTag)
                }
                val totalSent = relayPool.sendToAllRelays(ClientMessage.event(tombstone))
                Log.d("WalletBackup", "delete: tombstone dTag=$dTag sent to $totalSent relay slots")
                _deleteBackupStatus.value = if (totalSent > 0) {
                    DeleteBackupStatus.Success
                } else {
                    DeleteBackupStatus.Error(uiText(R.string.wallet_err_delete_rejected))
                }
            } catch (e: Exception) {
                _deleteBackupStatus.value = DeleteBackupStatus.Error(uiTextOr(e.message, R.string.wallet_err_delete))
            }
        }
    }
}
