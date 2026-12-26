package io.github.letdown2491.satori.viewmodel

import android.util.Log
import android.util.LruCache
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.Keys
import io.github.letdown2491.satori.nostr.LocalSigner
import io.github.letdown2491.satori.nostr.NipScruple
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.nostr.hexToByteArray
import io.github.letdown2491.satori.nostr.toHex
import io.github.letdown2491.satori.relay.OutboxRouter
import io.github.letdown2491.satori.relay.RelayConfig
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.relay.RelayReply
import io.github.letdown2491.satori.repo.AlreadyExistsException
import io.github.letdown2491.satori.repo.EditResult
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.NotificationRepository
import io.github.letdown2491.satori.repo.RelayListRepository
import io.github.letdown2491.satori.repo.Replacement
import io.github.letdown2491.satori.repo.ReplaceableEventEditor
import io.github.letdown2491.satori.repo.ScrupleException
import io.github.letdown2491.satori.repo.ScrupleProblem
import io.github.letdown2491.satori.repo.ScrupleRecord
import io.github.letdown2491.satori.repo.ScrupleRepository
import io.github.letdown2491.satori.repo.ScrupleState
import io.github.letdown2491.satori.util.Foreground
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/** What a zap sheet needs to offer Scruple. */
interface ScrupleZapper {
    val wallet: StateFlow<ScrupleState>
    /** How someone takes Scruple zaps, or null if they don't. */
    suspend fun configOf(pubkey: String): NipScruple.Config?
    /** False for a private post: everyone can read a Scruple zap, and it would name the post. */
    fun isAllowed(target: NipScruple.Target): Boolean = true
    fun zap(target: NipScruple.Target, grains: Long, message: String, isAnonymous: Boolean)
}

/**
 * Sends, delivers and claims zaps in Scruple eCash. A Scruple zap is an event with the money inside,
 * so the money leaves the wallet before the zap reaches anyone. Whatever stops it in between, the
 * wallet's record has what's needed to finish it.
 */
class ScrupleZaps(
    private val wallet: ScrupleRepository,
    private val relayPool: RelayPool,
    private val outboxRouter: OutboxRouter,
    private val relayListRepo: RelayListRepository,
    private val eventRepo: EventRepository,
    private val notifRepo: NotificationRepository,
    private val editor: ReplaceableEventEditor,
    private val getSigner: () -> NostrSigner?,
    private val getUserPubkey: () -> String?
) {
    enum class Receiving { UNKNOWN, OFF, ON, ANOTHER_WALLET }

    /** Zaps that couldn't be claimed yet, and why. */
    data class Waiting(val count: Int = 0, val problem: ScrupleProblem? = null)

    private class Known(val config: NipScruple.Config?, val at: Long)

    private val configs = LruCache<String, Known>(500)

    val walletState: StateFlow<ScrupleState> get() = wallet.state

    private val _receiving = MutableStateFlow(Receiving.UNKNOWN)
    /** Whether people can zap this account's wallet. */
    val receiving: StateFlow<Receiving> = _receiving

    private val _waiting = MutableStateFlow(Waiting())
    val waiting: StateFlow<Waiting> = _waiting

    private val incoming = IncomingScrupleZaps()
    @Volatile private var triedElsewhereAt = 0L
    private val claiming = Mutex()
    private val delivering = Mutex()

    fun clear() {
        configs.evictAll()
        incoming.clear()
        arrived.value = null
        triedElsewhereAt = 0L
        _receiving.value = Receiving.UNKNOWN
        _waiting.value = Waiting()
    }

    /** How [pubkey] takes Scruple zaps, or null if they don't. */
    suspend fun configOf(pubkey: String): NipScruple.Config? = lookUp(pubkey)?.config

    /** Returns null if too few relays answered to know. */
    private suspend fun lookUp(pubkey: String, fresh: Boolean = false): Known? {
        configs[pubkey]?.takeIf { !fresh && System.currentTimeMillis() - it.at < CONFIG_LASTS_MS }?.let { return it }
        // Their relay list comes along, because it says who knows best and where to deliver a zap.
        val filter = Filter(kinds = listOf(NipScruple.KIND_CONFIG, 10002), authors = listOf(pubkey), limit = 4)
        fun writesTo() = relayListRepo.getWriteRelays(pubkey).orEmpty().distinct().take(4)
        val replies = HashMap<String, RelayReply>()
        suspend fun ask(relays: List<String>) {
            replies += relayPool.query(relays, filter, QUERY_MS)
            replies.values.flatMap { it.events }.filter { it.pubkey == pubkey && it.kind == 10002 }
                .maxByOrNull { it.created_at }?.let(relayListRepo::updateFromEvent)
        }
        ask(writesTo() + RelayConfig.DEFAULT_INDEXER_RELAYS)
        // The list may have been new to us.
        (writesTo() - replies.keys).takeIf { it.isNotEmpty() }?.let { ask(it) }
        // An old event may name a wallet that's gone, and one without a key means they turned it off,
        // whatever an old profile says.
        val complete = replies.filterValues { it.complete }.keys
        if (!areEnough(complete, writesTo(), RelayConfig.DEFAULT_INDEXER_RELAYS)) return null
        val newest = replies.values.flatMap { it.events }
            .filter { it.pubkey == pubkey && it.kind == NipScruple.KIND_CONFIG }.maxByOrNull { it.created_at }
        val config = if (newest != null) NipScruple.parseConfig(newest) else eventRepo.getProfileData(pubkey)?.scruple
        return Known(config, System.currentTimeMillis()).also { configs.put(pubkey, it) }
    }

    suspend fun refreshReceiving() {
        val me = getUserPubkey() ?: return
        val key = wallet.state.value.key ?: return
        val known = lookUp(me, fresh = true) ?: return
        _receiving.value = when (known.config?.pubkey) {
            null -> Receiving.OFF
            key -> Receiving.ON
            else -> Receiving.ANOTHER_WALLET
        }
    }

    /**
     * Publishes how to zap this wallet, or that it no longer takes zaps. If another wallet's key is
     * published, returns [EditResult.AlreadyExists] unless [replace] is set.
     */
    suspend fun setReceiving(on: Boolean, replace: Boolean = false): EditResult {
        val signer = getSigner() ?: return EditResult.ReadOnly
        val state = wallet.state.value
        val key = state.key ?: return EditResult.Failed(ScrupleException(ScrupleProblem.NO_WALLET))
        val mints = state.mints.map { NipScruple.Mint(it.id, it.url) }
        if (on && mints.isEmpty()) return EditResult.Failed(ScrupleException(ScrupleProblem.UNREACHABLE))
        // Some apps wrote the key in the profile instead. Only an event of its own can turn that off.
        val inProfile = eventRepo.getProfileData(signer.pubkeyHex)?.scruple?.pubkey
        val result = editor.edit(signer, NipScruple.KIND_CONFIG, create = on || inProfile == key) { current ->
            val active = if (current.event != null) NipScruple.parseConfig(current.event)?.pubkey
                else inProfile
            if (!replace && active != null && active != key) throw AlreadyExistsException()
            Replacement(if (on) NipScruple.turnOn(current.tags, key, mints) else NipScruple.turnOff(current.tags))
        }
        when (result) {
            is EditResult.Saved, is EditResult.Unchanged, EditResult.DoesNotExist -> {
                configs.remove(signer.pubkeyHex)
                _receiving.value = if (on) Receiving.ON else Receiving.OFF
            }
            EditResult.AlreadyExists -> _receiving.value = Receiving.ANOTHER_WALLET
            else -> Unit
        }
        return result
    }

    /**
     * Makes sure nobody is told to zap this wallet, before it's deleted. False if that couldn't be
     * done, so zaps may still come. Another wallet's key is left alone.
     */
    suspend fun stopReceiving(): Boolean = when (setReceiving(false)) {
        is EditResult.Saved, is EditResult.Unchanged, EditResult.DoesNotExist, EditResult.AlreadyExists -> true
        else -> false
    }

    /** Pays for a zap and delivers it. Throws [ScrupleException]. */
    suspend fun send(target: NipScruple.Target, amount: Long, message: String, anonymous: Boolean) {
        val known = lookUp(target.recipient) ?: throw ScrupleException(ScrupleProblem.NO_ANSWER)
        val config = known.config ?: throw ScrupleException(ScrupleProblem.NO_COMMON_MINT)
        val anonymousKey = if (anonymous) Keys.generate() else null
        // The token is tied to whoever signs the zap, so that's decided before paying.
        val sender = anonymousKey?.pubkey?.toHex() ?: getSigner()?.pubkeyHex ?: throw ScrupleException(ScrupleProblem.OTHER)
        // The hint can be one of our own relays, which would point at us.
        val hint = target.eventId?.takeIf { !anonymous }?.let { outboxRouter.getRelayHint(target.recipient).ifEmpty { null } }
        val record = wallet.lockZap(target, config, amount, message, sender, anonymousKey?.privkey?.toHex(), hint)
        deliver(record)
    }

    /** Tries again to deliver a zap that was paid for. Throws [ScrupleException]. */
    suspend fun retry(id: String) {
        deliver(wallet.state.value.records.firstOrNull { it.id == id && it.isUndelivered } ?: return)
    }

    private suspend fun deliver(record: ScrupleRecord): Unit = delivering.withLock {
        // Another attempt may have finished it while this one waited.
        if (wallet.state.value.records.firstOrNull { it.id == record.id }?.isUndelivered != true) return
        val zap = record.zap ?: return
        try {
            val event = zap.signed?.let(NostrEvent::fromJson) ?: run {
                val signer = zap.anonymousKey?.let { key -> LocalSigner(key.hexToByteArray(), zap.sender.hexToByteArray()) }
                    ?: getSigner()?.takeIf { it.pubkeyHex == zap.sender }
                    ?: throw ScrupleException(ScrupleProblem.NOT_SIGNED)
                val tags = NipScruple.buildZapTags(record.token!!, zap.target, zap.mint, record.amount, zap.salt, zap.relayHint)
                val signed = try {
                    signer.signEvent(NipScruple.KIND_ZAP, record.message, tags)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The user said no, or the signer didn't answer.
                    throw ScrupleException(ScrupleProblem.NOT_SIGNED, e)
                }
                signed.also { wallet.keepSigned(record.id, it.toJson()) }
            }
            val recipient = zap.target.recipient
            val hasNoList = hasNoRelayList(recipient)
            // Without any to read from, the ones they write to come closest.
            val list = relayListRepo.getReadRelays(recipient) ?: relayListRepo.getWriteRelays(recipient)
            val theirs = (zap.relays + list.orEmpty()).distinct().take(MAX_RELAYS)
            // Our own relays know who we are, so an anonymous zap doesn't go there.
            val isAnonymous = zap.anonymousKey != null
            val own = relayPool.getWriteRelayUrls()
            val public = RelayConfig.DEFAULT_INDEXER_RELAYS.filter { !isAnonymous || it !in own }
            val others = if (isAnonymous) RelayConfig.DEFAULTS.map { it.url } + public - own.toSet() else own + public
            val hasAnswer = AtomicBoolean()
            val reached = reach(theirs, if (hasNoList) public else emptyList(), if (zap.isElsewhere) emptyList() else others) { relays ->
                val onAnswer = { hasAnswer.set(true) }
                (if (isAnonymous) relayPool.deliverUnnamed(relays, event, onAnswer = onAnswer)
                else relayPool.deliver(relays, event, onAnswer = onAnswer)).isNotEmpty()
            }
            if (reached == Reached.NOBODY && !zap.isElsewhere) throw ScrupleException(ScrupleProblem.UNDELIVERED)
            if (!isAnonymous && !zap.isElsewhere) relayPool.sendToWriteRelays(ClientMessage.event(event))
            // Theirs were asked for a week and still say no. Without any answer it may be this phone.
            val isOver = zap.isElsewhere && hasAnswer.get() &&
                System.currentTimeMillis() / 1000 - record.createdAt > KEEP_TRYING_SECONDS
            // A relay has the zap, whether or not that can be written down. If not, the same event goes
            // out once more. An error here would look as if it wasn't sent, and they might pay again.
            quietly("save a delivery") {
                when {
                    reached == Reached.RECIPIENT || isOver -> wallet.markDelivered(record.id)
                    !zap.isElsewhere -> wallet.markElsewhere(record.id)
                }
            }
            zap.target.eventId?.let(eventRepo::markZapped)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The money is still set aside for this zap, so nothing may say that it just failed.
            if ((e as? ScrupleException)?.problem in setOf(ScrupleProblem.NOT_SIGNED, ScrupleProblem.UNDELIVERED)) throw e
            throw ScrupleException(ScrupleProblem.UNDELIVERED, e)
        }
    }

    /** True only if enough relays say [pubkey] has no relay list, not when it couldn't be loaded. */
    private suspend fun hasNoRelayList(pubkey: String): Boolean {
        if (relayListRepo.hasRelayList(pubkey)) return false
        val replies = relayPool.query(
            RelayConfig.DEFAULT_INDEXER_RELAYS, Filter(kinds = listOf(10002), authors = listOf(pubkey), limit = 1), QUERY_MS
        )
        val list = replies.values.flatMap { it.events }.filter { it.pubkey == pubkey && it.kind == 10002 }.maxByOrNull { it.created_at }
        if (list != null) relayListRepo.updateFromEvent(list)
        return list == null && areEnough(replies.filterValues { it.complete }.keys, emptyList(), RelayConfig.DEFAULT_INDEXER_RELAYS)
    }

    /** Finishes what doesn't need the user. A signer app or bunker would ask them, so those wait for a tap. */
    private suspend fun deliverWaiting() {
        val canSign = getSigner() is LocalSigner
        val isTimeForElsewhere = System.currentTimeMillis() - triedElsewhereAt > TRY_ELSEWHERE_EVERY_MS
        if (isTimeForElsewhere) triedElsewhereAt = System.currentTimeMillis()
        for (record in wallet.state.value.records.filter { it.isUndelivered }) {
            if (record.zap?.isElsewhere == true && !isTimeForElsewhere) continue
            if (record.zap?.signed == null && record.zap?.anonymousKey == null && !canSign) continue
            quietly("deliver a zap") { deliver(record) }
        }
    }

    /** A zap for this account came in. Returns at once; [run] claims it while the app is in front. */
    fun onIncoming(event: NostrEvent) {
        if (NipScruple.parseZap(event)?.recipient != getUserPubkey()) return
        // Before the wallet is open there's nothing to add it to. Opening it asks the relays for all of them.
        incoming.onLive(event, joinedMints())
        arrived.value = event.id
    }

    private val arrived = MutableStateFlow<String?>(null)

    private fun joinedMints(): Set<String> = wallet.state.value.mints.map { it.id }.toSet()

    /** Keeps the current account's wallet up to date. Runs until the account changes. */
    suspend fun run(): Unit = coroutineScope {
        launch {
            wallet.state.first { it.exists }
            Foreground.app.awaitInFront()
            quietly("open") { wallet.open() }
        }
        wallet.state.map { it.key }.distinctUntilChanged().collectLatest { key ->
            if (key == null) return@collectLatest
            coroutineScope {
                launch {
                    arrived.collect { Foreground.app.awaitInFront(); claimWaiting(it) }
                }
                Foreground.app.awaitInFront()
                quietly("refresh") { wallet.refresh() }
                wallet.state.value.records
                    .filter { it.kind == ScrupleRecord.Kind.ZAP_SENT && it.status == ScrupleRecord.Status.DONE }
                    .forEach { record -> record.zap?.target?.eventId?.let(eventRepo::markZapped) }
                deliverWaiting()
                askForZaps()
                claimWaiting()
                quietly("receiving") { refreshReceiving() }
                Foreground.app.everyWhileInFront(CHECK_EVERY_MS) {
                    if (wallet.state.value.records.any { it.isWaitingForMint }) quietly("refresh") { wallet.refresh() }
                    deliverWaiting()
                    askForZaps()
                    claimWaiting()
                }
            }
        }
    }

    /** Asks for older zaps too: some may have come while the app was closed or the wallet was gone. */
    private suspend fun askForZaps() {
        val me = getUserPubkey() ?: return
        incoming.fetch(relayPool.getReadRelayUrls(), me, joinedMints(), relayPool::connectionTag) { url, filter ->
            relayPool.query(listOf(url), filter)[url]
        }
    }

    private suspend fun claimWaiting(came: String? = null) = claiming.withLock {
        val left = incoming.claim(
            came,
            claim = wallet::claim,
            onFailed = { event, e -> Log.w(TAG, "Couldn't claim ${event.id.take(8)}: ${e.problem} ${e.cause?.message}") }
        ) { event, zap, record ->
            record.person?.let { notifRepo.addScrupleZap(event, it, zap.eventId, record.amount, zap.message, zap.recipient) }
        }
        _waiting.value = Waiting(left.count, left.problem)
    }

    private suspend fun quietly(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: ScrupleException) {
            Log.w(TAG, "Couldn't $what: ${e.problem} ${e.cause?.message}")
        }
    }

    companion object {
        private const val TAG = "Scruple"
        private const val CONFIG_LASTS_MS = 10 * 60 * 1000L
        private const val CHECK_EVERY_MS = 60 * 1000L
        private const val QUERY_MS = 4_000L
        private const val MAX_RELAYS = 8
        private const val KEEP_TRYING_SECONDS = 7 * 24 * 60 * 60L
        private const val TRY_ELSEWHERE_EVERY_MS = 30 * 60_000L

        /**
         * Whether the relays in [complete] can be believed. Half of the person's [own] have to be among
         * them, since [others] may only have an old copy. Those count when the person has none.
         */
        internal fun areEnough(complete: Set<String>, own: List<String>, others: List<String>): Boolean {
            val asked = own.ifEmpty { others }.distinct()
            return asked.isNotEmpty() && asked.count { it in complete } * 2 >= asked.size
        }

        /**
         * Offers an event to the recipient's relays, and to [others] only if none of those took it.
         * [public] is where someone who surely has no relay list would look, or empty.
         */
        internal suspend fun reach(
            theirs: List<String>, public: List<String>, others: List<String>, offer: suspend (List<String>) -> Boolean
        ): Reached {
            val first = theirs.ifEmpty { public }
            if (first.isNotEmpty() && offer(first)) return Reached.RECIPIENT
            val rest = others - first.toSet()
            return if (rest.isNotEmpty() && offer(rest)) Reached.ELSEWHERE else Reached.NOBODY
        }
    }
}

internal enum class Reached { RECIPIENT, ELSEWHERE, NOBODY }
