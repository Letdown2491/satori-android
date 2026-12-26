package io.github.letdown2491.satori.repo

import android.content.Context
import android.util.Log
import io.github.letdown2491.satori.nostr.NipScruple
import io.github.letdown2491.satori.nostr.toHex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import money.scruple.ecash.Grains
import money.scruple.ecash.MeltState
import money.scruple.ecash.MintQuoteState
import money.scruple.ecash.NoteState
import money.scruple.ecash.ScrupleAddress
import money.scruple.ecash.ScrupleError
import money.scruple.ecash.ScrupleMnemonic
import money.scruple.ecash.ScrupleNetwork
import money.scruple.ecash.ScrupleToken
import money.scruple.ecash.ScrupleWallet
import money.scruple.ecash.TokenInfo
import money.scruple.ecash.TokenLockInfo
import money.scruple.ecash.WalletSnapshot
import java.io.File
import java.security.SecureRandom

enum class ScrupleProblem {
    TOR, UNREACHABLE, BALANCE, FULL, NO_COMMON_MINT, UNKNOWN_MINT, BAD_TOKEN, NOT_YOURS, SPENT,
    TOO_SMALL, TOO_LARGE, BAD_ADDRESS, BAD_WORDS, NO_WALLET, STORAGE, UNFINISHED, UNDELIVERED,
    NOT_SIGNED, PIECES, NO_ANSWER, SEVERAL_NOTES, OTHER
}

class ScrupleException(val problem: ScrupleProblem, cause: Throwable? = null) : Exception(problem.name, cause)

data class ScrupleMintState(
    val id: String,
    val url: String,
    val balance: Long,
    /** The most one payment can use, with its fee. Less than [balance] when the money is in many pieces. */
    val inOnePayment: Long,
    val fee: Long,
    val operators: Int,
    val threshold: Int,
    val minDeposit: Long,
    val maxDeposit: Long,
    val minWithdrawal: Long,
    val maxWithdrawal: Long,
    /** The most the network can charge for a withdrawal. What isn't used comes back. */
    val withdrawalFee: Long
) {
    val host: String get() = url.substringAfter("://").substringBefore('/')
}

data class ScrupleState(
    val exists: Boolean = false,
    val key: String? = null,
    val balance: Long = 0,
    /** In a withdrawal that isn't finished. */
    val leaving: Long = 0,
    /** Set aside by a payment that was interrupted. [ScrupleRepository.refresh] finishes it. */
    val unfinished: Long = 0,
    val mints: List<ScrupleMintState> = emptyList(),
    val wordsSaved: Boolean = true,
    val records: List<ScrupleRecord> = emptyList(),
    /** Why the wallet couldn't be opened. */
    val problem: ScrupleProblem? = null
) {
    val isOpen: Boolean get() = key != null
    val canZap: Boolean get() = isOpen && mints.isNotEmpty()
}

/**
 * The Scruple eCash wallet, one for each account. The money is held as files in the app's own
 * storage, encrypted with a random password that EncryptedSharedPreferences keeps.
 *
 * The SDK connects by itself and can't use a proxy. So while Tor is on, everything that needs the
 * network throws [ScrupleProblem.TOR] instead of connecting around it.
 *
 * The app must use only one of these, from [shared]. Two would each write the whole wallet file from
 * their own memory, and money the other one just moved would be lost.
 */
class ScrupleRepository(
    private val folder: (pubkey: String) -> File,
    private val secrets: (pubkey: String) -> SecretStore,
    private val isTorOn: () -> Boolean,
    private val network: ScrupleNetwork = ScrupleNetwork.MAINNET,
    private val defaultMint: String = DEFAULT_MINT,
    private val now: () -> Long = { System.currentTimeMillis() / 1000 }
) {
    // Not the account's scope: an account switch must not stop a payment halfway.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val accounts = java.util.concurrent.ConcurrentHashMap<String, Account>()

    @Volatile private var current: Account? = null

    private val _state = MutableStateFlow(ScrupleState())
    val state: StateFlow<ScrupleState> = _state

    @Volatile private var owner: Any? = null

    /** Shows [pubkey]'s wallet for [by], a screen that may still be up while the next one starts. */
    fun attach(by: Any, pubkey: String?) {
        owner = by
        reload(pubkey)
    }

    /** Puts the wallet away, unless something else is using it by now. */
    fun detach(by: Any) {
        if (owner !== by) return
        owner = null
        reload(null)
    }

    /** Shows [pubkey]'s wallet, or none. The previous one is closed once it has finished its work. */
    fun reload(pubkey: String?) {
        val next = pubkey?.let { accounts.getOrPut(it) { Account(it) } }
        val previous = current
        current = next
        if (previous !== next) previous?.close()
        _state.value = ScrupleState(exists = next?.exists() == true)
    }

    /** Opens the wallet if there is one. Works offline. */
    suspend fun open() {
        // It may be open already, from the previous screen.
        work { opened(); publish() }
    }

    /** Makes a new wallet. Joining the mint can fail without a connection; [refresh] tries again. */
    suspend fun create() {
        work(online = true) {
            if (exists()) throw ScrupleException(ScrupleProblem.STORAGE)
            // Before there's a wallet, so stopping in between can't lose the reminder.
            if (!secretStore.put(WORDS_SAVED, "no")) throw ScrupleException(ScrupleProblem.STORAGE)
            wallet = ScrupleWallet.create(dir, network, newPassword()).wallet
            publish()
        }
        try { refresh() } catch (e: ScrupleException) { warn("Couldn't join the mint yet", e) }
    }

    /**
     * Brings back a wallet from its 24 words and returns its balance. [extraMints] are looked at
     * besides the default one. Nothing is kept unless every mint answered, because money at a mint
     * that didn't would silently be missing.
     */
    suspend fun restore(words: String, extraMints: List<String>): Long {
        val phrase = words(words).joinToString(" ")
        if (!ScrupleMnemonic.validate(phrase)) throw ScrupleException(ScrupleProblem.BAD_WORDS)
        return work(online = true) {
            if (exists()) throw ScrupleException(ScrupleProblem.STORAGE)
            // Built beside the real folder, so stopping halfway leaves no half wallet behind.
            val unfinished = File(dir.parentFile, dir.name + ".new")
            unfinished.deleteRecursively()
            try {
                val password = newPassword()
                ScrupleWallet.restore(
                    unfinished, network, phrase, (listOf(defaultMint) + extraMints).distinct(), password, RESTORE_GAP
                ).wallet.close()
                if (!unfinished.renameTo(dir)) throw ScrupleException(ScrupleProblem.STORAGE)
                secretStore.put(WORDS_SAVED, "yes")
                opened().state.value.totalUnspent.value
            } finally {
                unfinished.deleteRecursively()
            }
        }
    }

    /** Joins the default mint if needed, finishes what was interrupted, and checks deposits and withdrawals. */
    suspend fun refresh() {
        work(online = true) { catchUp(opened()) }
    }

    suspend fun words(): List<String> = work { words(opened().mnemonic()) }

    suspend fun markWordsSaved() = work { secretStore.put(WORDS_SAVED, "yes"); publish() }

    /** Deletes the wallet from this phone. Without the 24 words, the money in it is gone. */
    suspend fun delete() = work {
        wallet?.close()
        wallet = null
        dir.deleteRecursively()
        book = null
        if (current === this) _state.value = ScrupleState(exists = exists())
        secretStore.clear()
    }

    suspend fun joinMint(url: String) {
        val address = NipScruple.mintUrl(url) ?: throw ScrupleException(ScrupleProblem.BAD_ADDRESS)
        work(online = true) { opened().joinFederation(address); publish() }
    }

    /**
     * Takes the money for a zap out of the wallet and locks it to the recipient. The returned record
     * has the token. It stays open until [markDelivered], and is saved before any money moves.
     */
    suspend fun lockZap(
        target: NipScruple.Target,
        config: NipScruple.Config,
        amount: Long,
        message: String,
        sender: String,
        anonymousKey: String?,
        relayHint: String?
    ): ScrupleRecord {
        return work(online = true) {
            val wallet = opened()
            val mint = pickMint(mintsOf(wallet.state.value), config, amount)
            val salt = ByteArray(32).also { SecureRandom().nextBytes(it) }.toHex()
            val record = ScrupleRecord(
                id = "zap:$salt",
                kind = ScrupleRecord.Kind.ZAP_SENT,
                amount = amount,
                fee = mint.fee,
                createdAt = now(),
                person = target.recipient,
                message = message,
                zap = OutgoingZap(target, NipScruple.Mint(mint.id, mint.url), sender, salt, config.relays, relayHint, anonymousKey)
            )
            spend(wallet, record) {
                wallet.sendP2pkWithContext(
                    amount = Grains.of(amount),
                    receiverPubkeyHex = config.pubkey,
                    contextHashHex = NipScruple.contextHash(sender, target),
                    saltHex = salt,
                    federationId = mint.id
                ).token
            }
        }
    }

    suspend fun keepSigned(id: String, event: String) = work {
        // Unsaved, the next try would sign another event.
        val record = records()[id] ?: throw ScrupleException(ScrupleProblem.STORAGE)
        records().put(record.copy(zap = record.zap?.copy(signed = event)))
        publish()
    }

    suspend fun markDelivered(id: String) = work {
        records()[id]?.let { record ->
            records().put(
                record.copy(
                    status = ScrupleRecord.Status.DONE, token = null,
                    zap = record.zap?.copy(anonymousKey = null, signed = null)
                )
            )
            publish()
        }
    }

    /** Other relays took the zap. The token stays, because the recipient may never look there. */
    suspend fun markElsewhere(id: String) = work {
        records()[id]?.let { records().put(it.copy(zap = it.zap?.copy(isElsewhere = true))); publish() }
    }

    /** eCash anyone can redeem, to hand over outside Nostr. It stays in the records until then. */
    suspend fun sendToken(amount: Long, mintId: String): ScrupleRecord {
        return work(online = true) {
            val wallet = opened()
            val mint = mintsOf(wallet.state.value).firstOrNull { it.id == mintId } ?: throw ScrupleException(ScrupleProblem.UNKNOWN_MINT)
            checkAmount(amount, mint)
            val id = ByteArray(16).also { SecureRandom().nextBytes(it) }.toHex()
            val record = ScrupleRecord("token:$id", ScrupleRecord.Kind.TOKEN_SENT, amount, now(), fee = mint.fee)
            spend(wallet, record) { wallet.send(Grains.of(amount), federationId = mint.id).token }
        }
    }

    /** The user handed the token over, so it no longer needs attention. The token is kept. */
    suspend fun markShared(id: String) = work {
        records()[id]?.let { records().put(it.copy(status = ScrupleRecord.Status.DONE)); publish() }
    }

    /** Swaps a pasted token for money of our own, and returns the grains received. */
    suspend fun receiveToken(text: String): Long {
        val token = ScrupleToken.extractFromText(text) ?: throw ScrupleException(ScrupleProblem.BAD_TOKEN)
        return work(online = true) {
            val wallet = opened()
            val info = ScrupleToken.inspect(token)
            val mint = joinedMint(wallet, info)
            // See NipScruple.claimable: with more than one, the SDK can mix up two tokens.
            if (info.notes.size != 1) throw ScrupleException(ScrupleProblem.SEVERAL_NOTES)
            val mine = info.notes.all { note ->
                when (val lock = note.lock) {
                    is TokenLockInfo.Bearer -> true
                    is TokenLockInfo.P2pk -> lock.receiverPubkeyHex.equals(wallet.sqisignPubkeyHex, ignoreCase = true)
                    is TokenLockInfo.Htlc -> false
                }
            }
            if (!mine) throw ScrupleException(ScrupleProblem.NOT_YOURS)
            val received = wallet.receive(token).note.amount.value
            val id = "token:" + info.notes.first().nullifierHex.ifEmpty { info.notes.first().commitmentHex }
            note(ScrupleRecord(id, ScrupleRecord.Kind.TOKEN_RECEIVED, received, now(), ScrupleRecord.Status.DONE, fee = mint.fee))
            // One of our own tokens, taken back.
            records().all.firstOrNull { it.kind == ScrupleRecord.Kind.TOKEN_SENT && it.token == token }
                ?.let { note(it.copy(status = ScrupleRecord.Status.FAILED, token = null)) }
            publish()
            received
        }
    }

    /**
     * Claims a zap sent to this wallet. Returns its record, also when it was claimed before, or null
     * if there's nothing here for this wallet. Throws [ScrupleProblem.SPENT] if someone took it first.
     * Checks everything it can before asking the mint.
     */
    suspend fun claim(zap: NipScruple.Zap): ScrupleRecord? = work {
        val id = "zap:${zap.id}"
        records()[id]?.let { return@work it.takeIf { it.status == ScrupleRecord.Status.DONE } }
        requireNetwork()
        val wallet = opened()
        val info = ScrupleToken.inspectOrNull(zap.token) ?: return@work null
        if (!info.federationId.equals(zap.mintId, ignoreCase = true)) return@work null
        val mint = mintsOf(wallet.state.value).firstOrNull { it.id.equals(info.federationId, ignoreCase = true) } ?: return@work null
        val worth = NipScruple.claimable(notesIn(info), wallet.sqisignPubkeyHex) ?: return@work null
        // Nobody can hold this much, so the token is made up. And one that only covers the fee is
        // worth nothing.
        if (worth > MOST_HELD || worth <= mint.fee) return@work null
        // Without a salt nothing shows who made the token, so anyone could have put their name on it.
        val target = NipScruple.Target(zap.recipient, zap.eventId, zap.aTag)
        val isSenders = zap.salt != null &&
            ScrupleToken.verifyContext(zap.token, NipScruple.contextHash(zap.sender, target), zap.salt)
        if (zap.salt != null && !isSenders) return@work null

        val note = info.notes.first().nullifierHex.ifEmpty { info.notes.first().commitmentHex }
        // Anyone can put their own words and date on someone else's money.
        val record = ScrupleRecord(
            id = id, kind = ScrupleRecord.Kind.ZAP_RECEIVED, amount = 0,
            createdAt = if (isSenders) zap.createdAt else now(),
            person = zap.sender.takeIf { isSenders }, message = if (isSenders) zap.message else "", note = note
        )
        records().replaceCopy(record)?.let { publish(); return@work it }
        if (records().hasNote(note)) return@work null
        // Known without asking the mint, so made-up zaps that don't fit cost nothing.
        if (mint.balance + worth - mint.fee > MOST_HELD) throw ScrupleException(ScrupleProblem.FULL)
        try {
            val received = wallet.receive(zap.token).note.amount.value
            record.copy(amount = received, status = ScrupleRecord.Status.DONE).also { note(it); publish() }
        } catch (e: ScrupleError.ApiError) {
            // Taken before, maybe by another app with the same words. Don't ask the mint again.
            if (e.code == ALREADY_SPENT) records().put(record.copy(status = ScrupleRecord.Status.FAILED))
            throw e
        }
    }

    /** An address to send XSL to. The money arrives on its own once it's confirmed. */
    suspend fun requestDeposit(amount: Long, mintId: String): ScrupleRecord {
        return work(online = true) {
            val wallet = opened()
            val mint = mintsOf(wallet.state.value).firstOrNull { it.id == mintId } ?: throw ScrupleException(ScrupleProblem.UNKNOWN_MINT)
            if (amount < mint.minDeposit) throw ScrupleException(ScrupleProblem.TOO_SMALL)
            if (amount > mint.maxDeposit) throw ScrupleException(ScrupleProblem.TOO_LARGE)
            val quote = wallet.requestMintQuote(Grains.of(amount), mint.id)
            ScrupleRecord(
                "deposit:${quote.quoteId}", ScrupleRecord.Kind.DEPOSIT, amount, now(),
                quoteId = quote.quoteId, address = quote.address, mintId = mint.id
            ).also { records().put(it); publish() }
        }
    }

    suspend fun withdraw(address: String, amount: Long, mintId: String): ScrupleRecord {
        if (!isAddress(address)) throw ScrupleException(ScrupleProblem.BAD_ADDRESS)
        return work(online = true) {
            val wallet = opened()
            val mint = mintsOf(wallet.state.value).firstOrNull { it.id == mintId } ?: throw ScrupleException(ScrupleProblem.UNKNOWN_MINT)
            if (amount < mint.minWithdrawal) throw ScrupleException(ScrupleProblem.TOO_SMALL)
            if (amount > mint.maxWithdrawal) throw ScrupleException(ScrupleProblem.TOO_LARGE)
            if (amount + mint.withdrawalFee > mint.balance) throw ScrupleException(ScrupleProblem.BALANCE)
            if (amount + mint.withdrawalFee > mint.inOnePayment) throw ScrupleException(ScrupleProblem.PIECES)
            val known = wallet.state.value.pendingMelts.map { it.quoteId }.toSet()
            fun record(quoteId: String, fee: Long) = ScrupleRecord(
                "withdrawal:$quoteId", ScrupleRecord.Kind.WITHDRAWAL, amount, now(),
                fee = fee, quoteId = quoteId, address = address.trim(), mintId = mint.id
            )
            try {
                val sent = wallet.melt(address, Grains.of(amount), federationId = mint.id)
                record(sent.quote.quoteId, sent.feeReserve.value).also { note(it); publish() }
            } catch (e: ScrupleError) {
                // It may have reached the mint before the connection was lost.
                val started = after(e).state.value.pendingMelts.firstOrNull { it.quoteId !in known }
                started?.let { note(record(it.quoteId, it.feeReserve.value)) }
                publish()
                if (started == null) throw asProblem(e)
                throw ScrupleException(ScrupleProblem.UNFINISHED, e)
            }
        }
    }

    fun isAddress(address: String): Boolean = ScrupleAddress.isValid(address, network)

    // ── One account's wallet ─────────────────────────────────────────────────

    private inner class Account(pubkey: String) {
        val dir: File = folder(pubkey)
        val secretStore: SecretStore by lazy { secrets(pubkey) }
        val mutex = Mutex()
        var wallet: ScrupleWallet? = null
        var book: ScrupleRecordBook? = null

        /** Records with a token the phone couldn't save, by ID. The SDK no longer has these tokens. */
        val unsaved = mutableMapOf<String, ScrupleRecord>()

        fun exists(): Boolean = File(dir, WALLET_FILE).exists()

        fun records(): ScrupleRecordBook = book ?: ScrupleRecordBook(secretStore).also { book = it }

        fun password(): String = secretStore.get(PASSWORD) ?: throw ScrupleException(ScrupleProblem.STORAGE)

        /** Only for a wallet that's about to be made. A new one could never open an old wallet. */
        fun newPassword(): String = secretStore.get(PASSWORD)
            ?: ByteArray(32).also { SecureRandom().nextBytes(it) }.toHex().also {
                if (!secretStore.put(PASSWORD, it)) throw ScrupleException(ScrupleProblem.STORAGE)
            }

        suspend fun opened(): ScrupleWallet {
            wallet?.let { return it }
            if (!exists()) throw ScrupleException(ScrupleProblem.NO_WALLET)
            // Without autoRecover this reads the files only, so it works offline and with Tor on.
            return try {
                ScrupleWallet.open(dir, network, password(), autoRecover = false).also { wallet = it; publish() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val problem = (e as? ScrupleException)?.problem ?: ScrupleProblem.STORAGE
                if (current === this) _state.value = ScrupleState(exists = true, problem = problem)
                throw ScrupleException(problem, e)
            }
        }

        /**
         * When the SDK can't save, its memory is ahead of its file. Carrying on from it could pay for
         * something the file has never heard of, so the wallet is read again before the next use.
         */
        fun forgetUnsaved() {
            wallet?.close()
            wallet = null
        }

        /**
         * The wallet to look in after [e], to see whether a payment began. If it can't be opened nobody
         * knows, so nothing may say that no money left.
         */
        suspend fun after(e: Exception): ScrupleWallet = try {
            if (e is ScrupleError.StorageError) forgetUnsaved()
            opened().also { it.refresh() }
        } catch (unknown: ScrupleException) {
            throw ScrupleException(ScrupleProblem.UNFINISHED, unknown)
        } catch (unknown: ScrupleError) {
            throw ScrupleException(ScrupleProblem.UNFINISHED, unknown)
        }

        fun publish() {
            if (current !== this) return
            // Put away by [forgetUnsaved]. The next use opens it again, so the rest stays as it was.
            if (wallet == null && exists()) {
                _state.value = _state.value.copy(
                    exists = true, wordsSaved = secretStore.get(WORDS_SAVED) != "no", records = records().all
                )
                return
            }
            val snapshot = wallet?.state?.value
            _state.value = ScrupleState(
                exists = exists(),
                key = wallet?.sqisignPubkeyHex,
                balance = snapshot?.totalUnspent?.value ?: 0,
                leaving = snapshot?.totalPendingMelt?.value ?: 0,
                unfinished = snapshot?.totalPendingSend?.value ?: 0,
                mints = snapshot?.let(::mintsOf).orEmpty(),
                wordsSaved = secretStore.get(WORDS_SAVED) != "no",
                records = records().all
            )
        }

        fun close() {
            scope.launch {
                mutex.withLock {
                    if (current !== this@Account) { wallet?.close(); wallet = null }
                }
            }
        }
    }

    /** Runs [block] on the current wallet, one at a time. It carries on if the caller goes away. */
    private suspend fun <T> work(online: Boolean = false, block: suspend Account.() -> T): T {
        if (online) requireNetwork()
        val account = current ?: throw ScrupleException(ScrupleProblem.NO_WALLET)
        return scope.async {
            account.mutex.withLock {
                // Tor may have been turned on while this waited its turn.
                if (online) requireNetwork()
                translate {
                    try {
                        account.block()
                    } catch (e: ScrupleError.StorageError) {
                        account.forgetUnsaved()
                        throw e
                    }
                }
            }
        }.await()
    }

    private inline fun <T> translate(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ScrupleException) {
        throw e
    } catch (e: ScrupleError) {
        throw asProblem(e)
    } catch (e: LinkageError) {
        throw ScrupleException(ScrupleProblem.OTHER, e)
    } catch (e: Exception) {
        throw ScrupleException(ScrupleProblem.OTHER, e)
    }

    private fun asProblem(e: Exception): Exception = if (e is ScrupleError) ScrupleException(problemOf(e), e) else e

    private fun requireNetwork() {
        if (isTorOn()) throw ScrupleException(ScrupleProblem.TOR)
    }

    /**
     * Saves [record], runs [send], and saves the token it returns. If sending fails, the record only
     * goes away when it's certain that no money left the wallet.
     */
    private suspend fun Account.spend(wallet: ScrupleWallet, record: ScrupleRecord, send: suspend () -> String): ScrupleRecord {
        val known = wallet.state.value.pendingSends.map { it.requestId }.toSet()
        records().put(record)
        val token = try {
            send()
        } catch (e: Exception) {
            val started = after(e).state.value.pendingSends.any { it.requestId !in known }
            if (!started) records().remove(record.id)
            publish()
            throw if (started) ScrupleException(ScrupleProblem.UNFINISHED, e) else asProblem(e)
        }
        return record.copy(token = token).also { keep(it); publish() }
    }

    /** Saves a record with a new token, or holds on to it until that works. */
    private fun Account.keep(record: ScrupleRecord) {
        unsaved[record.id] = record
        try {
            records().put(record)
            unsaved.remove(record.id)
        } catch (e: ScrupleException) {
            throw ScrupleException(ScrupleProblem.UNFINISHED, e)
        }
    }

    /** Saves a record of money that already moved. If that fails now, [catchUp] tries again. */
    private fun Account.note(record: ScrupleRecord) {
        try { keep(record) } catch (e: ScrupleException) { warn("Couldn't save a record yet", e) }
    }

    private suspend fun Account.catchUp(wallet: ScrupleWallet) {
        if (wallet.state.value.federations.isEmpty()) wallet.joinFederation(defaultMint)
        unsaved.values.toList().forEach { keep(it) }
        finishSends(wallet)

        // A withdrawal that started just before the app was closed. The mint has it, but the records don't.
        // The SDK also keeps finished ones. Once the records are full, those were dropped on purpose.
        val isFull = records().all.count { it.status != ScrupleRecord.Status.PENDING } >= ScrupleRecordBook.MAX_FINISHED
        wallet.state.value.pendingMelts.filter { records()["withdrawal:${it.quoteId}"] == null && !(isFull && it.state in ENDED) }.forEach {
            records().put(
                ScrupleRecord(
                    "withdrawal:${it.quoteId}", ScrupleRecord.Kind.WITHDRAWAL, it.amount.value, now(),
                    fee = it.feeReserve.value, quoteId = it.quoteId, address = it.targetAddress, mintId = it.federationId
                )
            )
        }
        checkDeposits(wallet)
        requireNetwork()
        val before = wallet.refresh().notes.map { it.id }.toSet()
        val summary = wallet.recoverPending()
        summary.recoveredSends.forEach { found(it.token) }
        // It says so only here. Its memory may have let go of a payment that did go out.
        if (summary.errors.any { it.contains("storage error", ignoreCase = true) }) {
            forgetUnsaved()
            throw ScrupleException(ScrupleProblem.STORAGE)
        }
        // Deposits this app has no record of, such as a second payment to the same address.
        if (summary.recoveredMints.isNotEmpty() && summary.recoveredReceives.isEmpty() && summary.recoveredSends.isEmpty()) {
            val arrived = wallet.state.value.notes.filter { it.id !in before }.sumOf { it.amount.value }
            if (arrived > 0) records().put(
                ScrupleRecord("deposit:${summary.recoveredMints.first()}", ScrupleRecord.Kind.DEPOSIT, arrived, now(), ScrupleRecord.Status.DONE)
            )
        }
        // The SDK has nothing left to finish, so a zap without a token never took any money.
        if (wallet.state.value.pendingSends.isEmpty()) {
            records().all.filter { it.status == ScrupleRecord.Status.PENDING && it.token == null }
                .filter { it.kind == ScrupleRecord.Kind.ZAP_SENT || it.kind == ScrupleRecord.Kind.TOKEN_SENT }
                .forEach { records().put(it.copy(status = ScrupleRecord.Status.FAILED)) }
        }
        checkWithdrawals(wallet)
        requireNetwork()
        wallet.syncAllFederations()
        publish()
    }

    /**
     * Finishes payments that were interrupted, and saves each token before doing anything else. The
     * SDK forgets a token once it has returned it, and [ScrupleWallet.recoverPending] returns them
     * only after a lot of other work that could be cut off.
     */
    private suspend fun Account.finishSends(wallet: ScrupleWallet) {
        for (pending in wallet.state.value.pendingSends) {
            requireNetwork()
            try {
                found(wallet.resumePendingSend(pending.requestId).token)
            } catch (e: ScrupleError) {
                if (e is ScrupleError.StorageError) throw e
                warn("Couldn't finish a payment", e)
            }
        }
    }

    /** Puts a token the SDK finished after a crash back with the record it belongs to. */
    private fun Account.found(token: String) {
        val info = ScrupleToken.inspect(token)
        val known = records().all.firstOrNull { record ->
            record.zap?.let { ScrupleToken.verifyContext(token, NipScruple.contextHash(it.sender, it.target), it.salt) }
                ?: (record.token == token)
        }
        // It has the token or is done with it, so only the SDK's own note of that was missing.
        if (known != null && (known.token != null || known.status == ScrupleRecord.Status.DONE)) return
        val record = known?.copy(status = ScrupleRecord.Status.PENDING) ?: records().all.firstOrNull {
            it.kind == ScrupleRecord.Kind.TOKEN_SENT && it.isWaitingForMint && info.isBearerOnly && it.amount == info.totalAmount.value
        } ?: ScrupleRecord(
            "token:" + info.notes.first().commitmentHex, ScrupleRecord.Kind.TOKEN_SENT, info.totalAmount.value, now()
        )
        keep(record.copy(token = token))
    }

    private suspend fun Account.checkDeposits(wallet: ScrupleWallet) {
        for (record in records().all.filter { it.kind == ScrupleRecord.Kind.DEPOSIT && it.status == ScrupleRecord.Status.PENDING }) {
            val quoteId = record.quoteId ?: continue
            requireNetwork()
            val mintId = record.mintId ?: wallet.state.value.pendingMints.firstOrNull { it.quoteId == quoteId }?.federationId
                ?: wallet.state.value.federations.singleOrNull()?.federationId ?: continue
            try {
                val quote = wallet.pollMintQuote(quoteId, mintId)
                when (quote.state) {
                    MintQuoteState.PAID -> {
                        val received = wallet.mint(quoteId, mintId).note.amount.value
                        records().put(record.copy(amount = received, createdAt = now(), status = ScrupleRecord.Status.DONE))
                    }
                    MintQuoteState.ISSUED -> records().put(record.copy(status = ScrupleRecord.Status.DONE))
                    // The mint watches an old address for a while longer, in case money still comes.
                    MintQuoteState.EXPIRED -> if (now() > quote.monitorUntilUnix) records().remove(record.id)
                    MintQuoteState.DOUBLE_SPEND_DETECTED -> records().put(record.copy(status = ScrupleRecord.Status.FAILED))
                    MintQuoteState.UNPAID, MintQuoteState.SEEN_MEMPOOL -> Unit
                }
            } catch (e: ScrupleError) {
                if (e is ScrupleError.StorageError) throw e
                warn("Couldn't check a deposit", e)
            }
        }
    }

    private suspend fun Account.checkWithdrawals(wallet: ScrupleWallet) {
        for (record in records().all.filter { it.kind == ScrupleRecord.Kind.WITHDRAWAL && it.status == ScrupleRecord.Status.PENDING }) {
            val quoteId = record.quoteId ?: continue
            requireNetwork()
            val mintId = record.mintId ?: wallet.state.value.pendingMelts.firstOrNull { it.quoteId == quoteId }?.federationId
                ?: wallet.state.value.federations.singleOrNull()?.federationId ?: continue
            try {
                when (wallet.pollMelt(quoteId, mintId).state) {
                    MeltState.CONFIRMED -> records().put(record.copy(status = ScrupleRecord.Status.DONE))
                    MeltState.REFUNDED, MeltState.EXPIRED -> records().put(record.copy(status = ScrupleRecord.Status.FAILED))
                    MeltState.UNPAID, MeltState.PENDING, MeltState.AWAITING_REFILL, MeltState.BROADCAST -> Unit
                }
            } catch (e: ScrupleError) {
                if (e is ScrupleError.StorageError) throw e
                warn("Couldn't check a withdrawal", e)
            }
        }
    }

    /** The SDK would join a mint it doesn't know, whoever runs it. Only the user may add one. */
    private fun joinedMint(wallet: ScrupleWallet, info: TokenInfo): ScrupleMintState =
        mintsOf(wallet.state.value).firstOrNull { it.id.equals(info.federationId, ignoreCase = true) }
            ?: throw ScrupleException(ScrupleProblem.UNKNOWN_MINT)

    private fun notesIn(info: TokenInfo) = info.notes.map { note ->
        val lock = note.lock as? TokenLockInfo.P2pk
        NipScruple.Note(note.amount.value, lock?.receiverPubkeyHex, lock?.locktime ?: 0)
    }

    private fun mintsOf(snapshot: WalletSnapshot): List<ScrupleMintState> = snapshot.federations.map { joined ->
        val info = joined.info
        ScrupleMintState(
            id = joined.federationId.lowercase(),
            url = joined.guardianUrls.firstOrNull().orEmpty().trimEnd('/'),
            balance = snapshot.balanceFor(joined.federationId)?.unspent?.value ?: 0,
            inOnePayment = snapshot.notes.filter { it.federationId.equals(joined.federationId, ignoreCase = true) && it.state == NoteState.Unspent }
                .groupBy { it.treeId }.values.maxOfOrNull { tree -> mostInOnePayment(tree.map { it.amount.value }) } ?: 0,
            fee = info.swapFee.value,
            operators = info.guardiansTotal,
            threshold = info.threshold,
            minDeposit = info.minMint.value,
            maxDeposit = info.maxMint.value,
            minWithdrawal = info.minMelt.value,
            maxWithdrawal = info.maxMelt.value,
            withdrawalFee = info.minMeltFeeReserve.value
        )
    }

    private fun warn(what: String, e: Exception) {
        // Log isn't available in unit tests.
        try { Log.w("Scruple", "$what: ${e.message}") } catch (_: RuntimeException) {}
    }

    companion object {
        const val DEFAULT_MINT = "https://scruple.grownostr.org"
        internal const val WALLET_FILE = "wallet.json"
        private const val PASSWORD = "password"
        private const val WORDS_SAVED = "words_saved"
        private const val ALREADY_SPENT = 4002

        /** 100 XSL, the most the SDK lets a wallet hold at one mint. */
        const val MOST_HELD = 10_000_000_000L

        /**
         * How many unused counters in a row end the search for money. The SDK's own 200 is too few:
         * each zap that was claimed before the restore uses one up when it's tried again.
         */
        private const val RESTORE_GAP = 600
        private const val MAX_PIECES = 4
        private val ENDED = setOf(MeltState.CONFIRMED, MeltState.REFUNDED, MeltState.EXPIRED)

        @Volatile private var instance: ScrupleRepository? = null

        /** The app's only one. It outlives the screens, so a payment can finish after they're closed. */
        fun shared(context: Context): ScrupleRepository = instance ?: synchronized(this) {
            val app = context.applicationContext
            instance ?: ScrupleRepository(
                folder = { File(app.filesDir, "scruple/$it") },
                secrets = { PrefsSecretStore.forAccount(app, it) },
                isTorOn = TorPreferences::isEnabled
            ).also { instance = it }
        }

        /** A payment can put at most [MAX_PIECES] pieces of money together. */
        internal fun mostInOnePayment(pieces: List<Long>): Long = pieces.sortedDescending().take(MAX_PIECES).sum()

        /** The words in [text], whatever separates them. Numbers of a numbered list are left out. */
        fun words(text: String): List<String> =
            text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }

        /**
         * The mint to pay from: one the recipient takes and this wallet has joined. It never joins one
         * because someone's profile names it, since whoever runs a mint can keep the money.
         */
        fun pickMint(joined: List<ScrupleMintState>, config: NipScruple.Config, amount: Long): ScrupleMintState {
            val accepted = config.mints.map { it.id }.toSet()
            val best = joined.filter { it.id in accepted }.maxByOrNull { it.inOnePayment - it.fee }
                ?: throw ScrupleException(ScrupleProblem.NO_COMMON_MINT)
            checkAmount(amount, best)
            return best
        }

        /** The recipient pays the mint's fee too, so a zap no larger than the fee would be worth nothing. */
        private fun checkAmount(amount: Long, mint: ScrupleMintState) {
            if (amount <= mint.fee) throw ScrupleException(ScrupleProblem.TOO_SMALL)
            if (amount > mint.balance - mint.fee) throw ScrupleException(ScrupleProblem.BALANCE)
            if (amount > mint.inOnePayment - mint.fee) throw ScrupleException(ScrupleProblem.PIECES)
        }

        private fun problemOf(e: ScrupleError): ScrupleProblem = when (e) {
            is ScrupleError.InsufficientBalance -> ScrupleProblem.BALANCE
            is ScrupleError.SoftBalanceCapExceeded -> ScrupleProblem.FULL
            is ScrupleError.TransportError, is ScrupleError.Timeout -> ScrupleProblem.UNREACHABLE
            is ScrupleError.UnknownFederation, is ScrupleError.NoFederationJoined -> ScrupleProblem.UNKNOWN_MINT
            is ScrupleError.StorageError, is ScrupleError.CryptoError -> ScrupleProblem.STORAGE
            is ScrupleError.ApiError -> when {
                e.code == ALREADY_SPENT -> ScrupleProblem.SPENT
                // The mint is busy or broken, not saying no.
                e.httpStatus == 429 || e.httpStatus >= 500 -> ScrupleProblem.UNREACHABLE
                else -> ScrupleProblem.OTHER
            }
            else -> ScrupleProblem.OTHER
        }
    }
}
