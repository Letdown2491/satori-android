package io.github.letdown2491.satori.repo

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** Used in anonymous mode, so the account's wallet can't be used for anonymous payments. */
object NoWallet : WalletProvider {
    override val balance = MutableStateFlow<Long?>(null)
    override val isConnected = MutableStateFlow(false)
    override val statusLog = MutableSharedFlow<String>()
    override val paymentReceived = MutableSharedFlow<Long>()
    override val transactionsChanged = MutableSharedFlow<Unit>()

    override fun hasConnection() = false
    override fun connect() {}
    override fun disconnect() {}
    override suspend fun fetchBalance() = unavailable<Long>()
    override suspend fun payInvoice(bolt11: String) = unavailable<WalletPayment>()
    override suspend fun makeInvoice(amountMsats: Long, description: String, expirySecs: Int) =
        unavailable<String>()
    override suspend fun listTransactions(limit: Int, offset: Int) =
        unavailable<List<WalletTransaction>>()

    private fun <T> unavailable(): Result<T> =
        Result.failure(IllegalStateException("The wallet can't be used in anonymous mode"))
}
