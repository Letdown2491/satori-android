package io.github.letdown2491.satori.relay

import androidx.core.content.edit
import android.content.SharedPreferences
import android.util.Log
import android.util.LruCache
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.Nip57
import io.github.letdown2491.satori.repo.DiagnosticLogger
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.RelayMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.CopyOnWriteArrayList

data class RelayEvent(val event: NostrEvent, val relayUrl: String, val subscriptionId: String)
/** A relay finished answering [subscriptionId]. */
data class RelayEose(val relayUrl: String, val subscriptionId: String)
data class PublishResult(val relayUrl: String, val eventId: String, val accepted: Boolean, val message: String)
data class PublishOutcome(val sentCount: Int, val confirmed: Boolean)
data class BroadcastState(val accepted: Int, val sent: Int)

class RelayPool(
    private var prefs: SharedPreferences? = null,
    /** Resolved by each Relay on every (re)connect, so a Tor toggle's rebuilt
     *  client is picked up without recreating Relay instances. */
    private val clientProvider: () -> OkHttpClient = { HttpClientFactory.getRelayClient() }
) {
    /** Point AUTH storage at another account, clearing the old signer/trust first.
     * Configure pinned/DM/group AUTH targets and the new signer AFTER this call. */
    fun rekeyAuthPrefs(newPrefs: SharedPreferences?) {
        synchronized(authLock) {
            clearAccountAuthState()
            prefs = newPrefs
            newPrefs?.getStringSet(PREF_APPROVED_AUTH_RELAYS, emptySet())?.let { userApprovedAuthRelays.addAll(it) }
        }
    }

    /** Incremented on every reconnectAll()/forceReconnectAll(). Allows SubscriptionManager
     *  to detect stale EOSE signals from pre-reconnect subscriptions. */
    @Volatile var reconnectGeneration: Long = 0
        private set

    /*
     * There is one connection per address, whatever it's used for: a relay for posts, for DMs and
     * for groups is the same [Relay] in each of these lists. [share] adds a use and [release]
     * takes one away. Two connections to one address used to mean the first was never read.
     */
    private val relays = CopyOnWriteArrayList<Relay>()
    private val dmRelays = CopyOnWriteArrayList<Relay>()
    /** Persistent connections for NIP-29 group chat relays — auto-reconnect enabled. */
    private val groupRelays = java.util.concurrent.ConcurrentHashMap<String, Relay>()
    private val ephemeralRelays = java.util.concurrent.ConcurrentHashMap<String, Relay>()
    private val ephemeralLastUsed = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val relayCooldowns = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile private var pinnedRelayUrls = emptySet<String>()
    private var blockedUrls = emptySet<String>()
    fun getBlockedUrls(): Set<String> = blockedUrls

    /** Relays not to choose for anything: blocked ones, and ones that failed that aren't the user's own. */
    fun getExcludedUrls(): Set<String> =
        blockedUrls + healthTracker?.getBadRelays().orEmpty().filterNot(::isOwn)

    /** Whether the user chose this relay, for posts, DMs or groups. */
    private fun isOwn(url: String): Boolean =
        url in pinnedRelayUrls || groupRelays.containsKey(url) || dmRelays.any { it.config.url == url }

    /** Every relay kept connected, once each. */
    private fun keptRelays(): List<Relay> = (relays + dmRelays + groupRelays.values).distinct()

    /** The connection to a relay that's to be kept, opened if there isn't one yet. */
    private fun share(config: RelayConfig): Relay {
        val url = config.url
        val open = relayIndex[url]
        if (open != null) {
            // A temporary connection becomes a kept one.
            if (ephemeralRelays.remove(url, open)) {
                ephemeralLastUsed.remove(url)
                open.autoReconnect = true
            }
            open.connect() // does nothing if it's connected or connecting
            // It may have asked for sign-in before it was one we sign in to.
            scope.launch { open.lastChallenge?.let { if (!isAuthenticated(url)) onAuthChallenge(open, it) } }
            return open
        }
        return createRelay(config)
    }

    private fun createRelay(config: RelayConfig): Relay {
        val relay = Relay(config, clientProvider, scope)
        // resyncSubscriptions sends them once it connects.
        relay.queuesRequests = false
        wireByteTracking(relay)
        relayIndex[config.url] = relay
        collectMessages(relay)
        relay.connect()
        return relay
    }

    /**
     * Call after taking [relay] out of one of the lists. Disconnects it if that was its last use.
     * Otherwise only closes the subscriptions that [belonged] to that use.
     */
    private fun release(relay: Relay, belonged: (subId: String) -> Boolean) {
        val url = relay.config.url
        val stillUsed = relay in relays || relay in dmRelays || groupRelays[url] === relay || localRelay === relay
        if (stillUsed) {
            val subs = activeSubscriptions[url] ?: return
            for (subId in subs.keys.filter(belonged)) {
                subs.remove(subId)
                subscriptionTracker.untrack(url, subId)
                relay.send(ClientMessage.close(subId))
            }
            return
        }
        relay.disconnect()
        relayIndex.remove(url, relay)
        subscriptionTracker.untrackRelay(url)
        cancelRelayJobs(url)
    }

    // --- Local relay ---
    private var localRelay: Relay? = null
    private var localRelayConfig: LocalRelayConfig? = null
    @Volatile var localRelayUserPubkey: String? = null

    /** URLs tagged as recipient DM delivery relays (tier 2 for AUTH). */
    private val dmDeliveryTargets: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Mark a relay URL as a DM delivery target (tier 2 AUTH). */
    fun markDmDeliveryTarget(url: String) { dmDeliveryTargets.add(url) }

    /** URLs of NIP-29 chat relays the user has intentionally joined (tier 2 for AUTH).
     *  Populated by [ensureGroupRelay] — AUTH challenges from these relays trigger a
     *  one-time user approval prompt and are persisted via [userApprovedAuthRelays]. */
    private val groupRelayAuthTargets: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Relay URLs the user has approved for AUTH — persisted across sessions. */
    private val userApprovedAuthRelays: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().also { set ->
        prefs?.getStringSet(PREF_APPROVED_AUTH_RELAYS, emptySet())?.let { set.addAll(it) }
    }

    data class PendingAuthRequest(val relayUrl: String, val challenge: String)

    private val _pendingAuthRequest = MutableStateFlow<PendingAuthRequest?>(null)
    /** Emitted when a tier-2 relay (DM delivery or joined chat relay) needs user approval to authenticate. */
    val pendingAuthRequest: StateFlow<PendingAuthRequest?> = _pendingAuthRequest

    /** Approve a pending AUTH request — signs and sends AUTH, persists approval. */
    fun approveAuth(request: PendingAuthRequest) {
        synchronized(authLock) {
            if (_pendingAuthRequest.value !== request || authSessions[request.relayUrl] !== request) return
            userApprovedAuthRelays.add(request.relayUrl)
            prefs?.edit { putStringSet(PREF_APPROVED_AUTH_RELAYS, userApprovedAuthRelays.toSet()) }
            _pendingAuthRequest.value = null
        }
        scope.launch { sendAuth(request) }
    }

    /** Deny a pending AUTH request. */
    fun denyAuth(request: PendingAuthRequest) {
        synchronized(authLock) {
            if (_pendingAuthRequest.value !== request) return
            _pendingAuthRequest.value = null
            authSessions.remove(request.relayUrl)
        }
        Log.d("RelayPool", "AUTH denied for ${request.relayUrl}")
    }

    fun isAuthenticated(url: String): Boolean = url in authenticatedRelays

    @Volatile var appIsActive = false
        set(value) {
            field = value
            // Suppress/enable auto-reconnect on all relays based on app state.
            // When backgrounded, relays that drop shouldn't waste resources retrying —
            // onAppResume handles reconnection.
            setReconnectEnabled(value)
        }
    /** True while reconnectAll/forceReconnectAll is in progress — guards health tracker
     *  from recording disconnect churn as real failures. */
    @Volatile var isReconnecting = false
    var healthTracker: RelayHealthTracker? = null

    companion object {
        internal fun isAllowedEphemeralUrl(url: String, localRelayUrl: String?): Boolean =
            RelayConfig.isValidUrl(url) || (url == localRelayUrl && RelayConfig.isLocalRelayUrl(url))

        /** DMs, notifications and group chats: kept through a reconnect and in the background. */
        private val LONG_LIVED_SUBS = listOf("dms", "notif", "grp-")

        private const val DM_SUB = "dms"
        /** Private zap receipts, asked for from the DM relays only. */
        const val DM_ZAPS_SUB = "notif-dm-zaps"
        private const val GROUP_SUBS = "grp-"
        private const val AUTH_REQUIRED = "auth-required"

        /** NIP-17 lets a gift wrap's date be up to two days early; ten minutes spare. */
        const val GIFT_WRAP_BACKDATE_SECS = 2 * 24 * 3600L + 10 * 60

        /** How long [deliver] waits for a relay to accept, and for the others once one has. */
        const val DELIVER_TIMEOUT_MS = 12_000L
        const val DELIVER_GRACE_MS = 1_500L

        /** How long a relay has to answer a sign-in. */
        const val AUTH_OK_TIMEOUT_MS = 5_000L

        /** Failures in a row before a relay the user didn't choose gives up its place. */
        const val UNREACHABLE_AFTER = 5

        /**
         * Short lookups the background lets finish, since each closes itself: an edit checking the
         * newest version before it saves, and the account's own follows, mutes and lists.
         */
        private val FINISHING_SUBS = listOf(QUERY_SUB_PREFIX, "self-data")

        const val MAX_PERSISTENT = 30
        const val MAX_DM_RELAYS = 10
        const val MAX_EPHEMERAL = 50
        /**
         * A temporary relay used this recently is never closed to make room for another
         * (#62): it is probably still answering. Closing it only to open it again was
         * most of the traffic.
         */
        const val EPHEMERAL_MIN_IDLE_MS = 30_000L
        /** How long publishWithConfirmation waits for the first accepted OK. */
        const val PUBLISH_OK_TIMEOUT_MS = 8000L
        const val COOLDOWN_DOWN_MS = 10 * 60 * 1000L    // 10 min — 5xx, connection failures (ephemeral only)
        const val COOLDOWN_REJECTED_MS = 1 * 60 * 1000L // 1 min — 4xx like 401/403/429
        const val COOLDOWN_NETWORK_MS = 5_000L           // 5s — DNS/network failures on persistent relays
        private const val UNSUPPORTED_THRESHOLD = 3      // Disconnect after N "unsupported" notices
        const val PREF_APPROVED_AUTH_RELAYS = "approved_auth_relays"
        private const val QUERY_SUB_PREFIX = "query-"
    }

    /** Tracks consecutive "unsupported message" NOTICEs per relay URL. */
    private val unsupportedCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // NostrEvent equality includes the complete payload and signature, not just the supplied ID.
    // Zap receipts are also checked against the zap request inside them, so fake ones never get in.
    private val signatureVerifier = BoundedVerification<NostrEvent>(scope) { event ->
        event.verifySignature() && (event.kind != 9735 || Nip57.isValidReceipt(event))
    }
    val subscriptionTracker = SubscriptionTracker()
    private val seenEvents = LruCache<String, Boolean>(10000)
    private val seenLock = Any()
    @Volatile private var feedEventCounter = 0
    @Volatile private var feedEventDedupCounter = 0
    private val subEventCounts = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    private val subStartTimes  = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Relay URL → Relay index for O(1) lookup across all pools. */
    private val relayIndex = java.util.concurrent.ConcurrentHashMap<String, Relay>()

    /** Relay URL → parent Job for all collector coroutines on that relay. */
    private val relayJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    /** Last REQ message per subscription ID per relay URL, for re-sync on reconnect. */
    private val activeSubscriptions = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, String>>()

    /** Subscription prefixes that bypass event deduplication. */
    private val dedupBypassPrefixes = java.util.concurrent.CopyOnWriteArrayList(
        listOf("thread-", "user", "quote-", "editprofile", "notif", "dms", "search-", "hashtag-")
    )

    private val authLock = Any()
    /** Signing lambda for NIP-42 AUTH, guarded by [authLock]. */
    private var authSigner: (suspend (relayUrl: String, challenge: String) -> NostrEvent)? = null
    private val authSessions = mutableMapOf<String, PendingAuthRequest>()
    private val authenticatedRelays = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * Register a signer for NIP-42 AUTH challenges.
     * The lambda receives the relay URL and challenge string and must return a signed kind-22242 event.
     * Null disables signing and invalidates in-flight challenges, but keeps account approvals.
     */
    fun setAuthSigner(signer: (suspend (relayUrl: String, challenge: String) -> NostrEvent)?) {
        synchronized(authLock) {
            clearAuthSessions()
            authSigner = signer
        }
    }

    /** Call BEFORE changing accounts or logging out. Disables the old signer and clears
     * account-specific trust/session state in memory, without deleting persisted approvals.
     * Then disconnect old sockets, rekeyAuthPrefs, configure targets, and install the new signer. */
    fun clearAccountAuthState() {
        synchronized(authLock) {
            authSigner = null
            clearAuthSessions()
            dmDeliveryTargets.clear()
            groupRelayAuthTargets.clear()
            userApprovedAuthRelays.clear()
            pinnedRelayUrls = emptySet()
        }
    }

    private fun clearAuthSessions() {
        synchronized(authLock) {
            authSessions.clear()
            authenticatedRelays.clear()
            _pendingAuthRequest.value = null
        }
    }

    private fun clearRelayAuthSession(url: String) {
        synchronized(authLock) {
            authSessions.remove(url)
            authenticatedRelays.remove(url)
            if (_pendingAuthRequest.value?.relayUrl == url) _pendingAuthRequest.value = null
        }
    }

    private suspend fun sendAuth(request: PendingAuthRequest) {
        val (signer, relay) = synchronized(authLock) {
            if (authSessions[request.relayUrl] !== request) return
            (authSigner ?: return) to (relayIndex[request.relayUrl] ?: return)
        }
        val url = request.relayUrl
        try {
            val event = signer(url, request.challenge)
            val answer = expectOk(url, event.id)
            try {
                synchronized(authLock) {
                    // A suspended external signer may return after account switch or disconnect.
                    if (authSigner !== signer || authSessions[url] !== request ||
                        relayIndex[url] !== relay || !relay.isConnected) return
                    if (!relay.send(ClientMessage.auth(event))) return
                }
                // A relay that never answers counts as accepting: not all of them send the OK.
                val ok = withTimeoutOrNull(AUTH_OK_TIMEOUT_MS) { answer.await() }
                if (ok?.accepted == false) {
                    Log.w("RelayPool", "AUTH refused by $url: ${ok.message}")
                    return
                }
            } finally {
                expectedOks.remove(url to event.id)
            }
            synchronized(authLock) {
                if (authSessions[url] !== request || relayIndex[url] !== relay || !relay.isConnected) return
                authenticatedRelays.add(url)
            }
            askAgainSignedIn(relay)
            _authCompleted.tryEmit(url)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("RelayPool", "AUTH failed for $url: ${e.message}")
        }
    }

    /** Subscriptions each relay refused because we weren't signed in. */
    private val refusedSubs = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()

    /**
     * Repeats what the relay refused before the sign-in. DMs are always repeated: some relays
     * answer that request with nothing instead of refusing it.
     */
    private fun askAgainSignedIn(relay: Relay) {
        val url = relay.config.url
        val refused = refusedSubs.remove(url).orEmpty() + DM_SUB
        val subs = activeSubscriptions[url] ?: return
        for (subId in refused) subs[subId]?.let(relay::send)
    }

    /** Answers to single events, by relay and event ID. [publishResults] can drop some when busy. */
    private val expectedOks = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, CompletableDeferred<RelayMessage.Ok>>()

    private fun expectOk(url: String, eventId: String): CompletableDeferred<RelayMessage.Ok> =
        CompletableDeferred<RelayMessage.Ok>().also { expectedOks[url to eventId] = it }

    /**
     * Sends [event] to [urls] and returns the ones that accepted it. Connects and signs in first
     * where needed. Returns soon after the first one accepts, while the others carry on. If none
     * accepts in time the rest are stopped, so nothing is delivered after the user was told it
     * failed and sent it again.
     */
    suspend fun deliver(urls: Collection<String>, event: NostrEvent, timeoutMs: Long = DELIVER_TIMEOUT_MS): Set<String> {
        val targets = urls.distinct()
        val accepted: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        val first = CompletableDeferred<Unit>()
        val jobs = targets.map { url ->
            scope.launch {
                withTimeoutOrNull(timeoutMs) {
                    if (deliverTo(url, event)) { accepted.add(url); first.complete(Unit) }
                }
            }
        }
        val all = scope.launch { jobs.joinAll(); first.complete(Unit) }
        try {
            first.await()
            withTimeoutOrNull(DELIVER_GRACE_MS) { all.join() }
        } finally {
            if (accepted.isEmpty()) jobs.forEach { it.cancel() }
        }
        return accepted.toSet()
    }

    private suspend fun deliverTo(url: String, event: NostrEvent): Boolean {
        dmDeliveryTargets.add(url)
        relayCooldowns.remove(url) // the user is waiting, so an earlier failure doesn't count
        val relay = relayFor(url, skipBadCheck = true) ?: return false
        if (!relay.isConnected) {
            relay.resetBackoff()
            relay.connect()
            if (!relay.awaitConnected(DELIVER_TIMEOUT_MS)) return false
        }
        val message = ClientMessage.event(event)
        suspend fun offer(): RelayMessage.Ok? {
            val answer = expectOk(url, event.id)
            try {
                return if (relay.sendIfConnected(message)) answer.await() else null
            } finally {
                expectedOks.remove(url to event.id, answer)
            }
        }
        var ok = offer() ?: return false
        if (!ok.accepted && ok.message.startsWith(AUTH_REQUIRED)) {
            if (!isAuthenticated(url)) {
                // The challenge may have come before we knew this relay was for a DM.
                scope.launch { relay.lastChallenge?.let { onAuthChallenge(relay, it) } }
                while (!isAuthenticated(url)) delay(100)
            }
            ok = offer() ?: return false
        }
        return ok.accepted || ok.message.startsWith("duplicate:")
    }

    private val queries = java.util.concurrent.ConcurrentHashMap<String, RelayQuery>()

    /** Asks each of [urls] once and returns every relay's own answer. */
    suspend fun query(
        urls: Collection<String>,
        filter: Filter,
        timeoutMs: Long = 8_000
    ): Map<String, RelayReply> {
        val targets = urls.distinct()
        val subId = QUERY_SUB_PREFIX + java.util.UUID.randomUUID().toString().take(12)
        val query = RelayQuery(targets)
        queries[subId] = query
        try {
            val message = ClientMessage.req(subId, filter)
            for (url in targets) {
                if (!sendToRelayOrEphemeral(url, message, skipBadCheck = true)) query.onFailed(url)
            }
            return query.await(timeoutMs)
        } finally {
            closeOnAllRelays(subId)
            queries.remove(subId)
        }
    }

    /**
     * Sends only to relays in [urls] that are connected now, and returns true once one accepts.
     * Nothing is queued for later: a delayed replaceable event could overwrite a newer one.
     */
    suspend fun publishNow(event: NostrEvent, urls: Collection<String>): Boolean {
        val message = ClientMessage.event(event)
        return publishWithConfirmation(event.id) {
            urls.distinct().count { url -> relayIndex[url]?.sendIfConnected(message) == true }
        }.confirmed
    }

    fun registerDedupBypass(prefix: String) {
        if (prefix !in dedupBypassPrefixes) dedupBypassPrefixes.add(prefix)
    }

    private val _events = MutableSharedFlow<NostrEvent>(extraBufferCapacity = 4096)
    val events: SharedFlow<NostrEvent> = _events

    private val _relayEvents = MutableSharedFlow<RelayEvent>(extraBufferCapacity = 4096)
    val relayEvents: SharedFlow<RelayEvent> = _relayEvents

    private val _eoseSignals = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val eoseSignals: SharedFlow<String> = _eoseSignals

    private val _relayEoses = MutableSharedFlow<RelayEose>(extraBufferCapacity = 256)
    /** Like [eoseSignals], with the relay that answered. */
    val relayEoses: SharedFlow<RelayEose> = _relayEoses

    /** Retraction stream for already-delivered invalid events. Verification now precedes delivery,
     * so rejected network payloads MUST NOT emit here: a forged ID could retract a valid event. */
    private val _invalidEvents = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val invalidEvents: SharedFlow<String> = _invalidEvents

    /** Emitted when a relay sends CLOSED for a group subscription (subId starts with "grp-"). */
    val groupRelayErrors = MutableSharedFlow<Triple<String, String, String>>(
        extraBufferCapacity = 16,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )

    private val _connectedCount = MutableStateFlow(0)
    val connectedCount: StateFlow<Int> = _connectedCount

    private val _authCompleted = MutableSharedFlow<String>(extraBufferCapacity = 16)
    /** Emits the relay URL after successful NIP-42 AUTH. */
    val authCompleted: SharedFlow<String> = _authCompleted

    private val _publishResults = MutableSharedFlow<PublishResult>(extraBufferCapacity = 64)
    val publishResults: SharedFlow<PublishResult> = _publishResults

    private val _broadcastState = MutableStateFlow<BroadcastState?>(null)
    val broadcastState: StateFlow<BroadcastState?> = _broadcastState

    private val _consoleLog = MutableStateFlow<List<ConsoleLogEntry>>(emptyList())
    val consoleLog: StateFlow<List<ConsoleLogEntry>> = _consoleLog

    fun clearConsoleLog() {
        _consoleLog.value = emptyList()
    }

    private fun addConsoleEntry(entry: ConsoleLogEntry) {
        _consoleLog.update { entries ->
            (entries + entry).let { if (it.size > 200) it.drop(it.size - 200) else it }
        }
    }

    fun updateBlockedUrls(urls: List<String>) {
        blockedUrls = urls.toSet()
        // Disconnect any currently-connected relays that are now blocked
        for (relay in relays.filter { it.config.url in blockedUrls }) {
            relays.remove(relay); release(relay, ::isPostSub)
        }
        for (relay in dmRelays.filter { it.config.url in blockedUrls }) {
            dmRelays.remove(relay); release(relay, ::isDmSub)
        }
        ephemeralRelays.keys.filter { it in blockedUrls }.forEach(::closeEphemeral)
    }

    private fun isDmSub(subId: String) = subId == DM_SUB || subId == DM_ZAPS_SUB
    private fun isPostSub(subId: String) = !isDmSub(subId) && !subId.startsWith(GROUP_SUBS)

    private fun closeEphemeral(url: String) {
        val relay = ephemeralRelays.remove(url) ?: return
        ephemeralLastUsed.remove(url)
        relay.reconnectEnabled = false // Suppress onFailure errors from disconnect()
        relay.disconnect()
        if (relayIndex.remove(url, relay)) {
            cancelRelayJobs(url)
            activeSubscriptions.remove(url)
            subscriptionTracker.untrackRelay(url)
        }
    }

    fun updateRelays(configs: List<RelayConfig>) {
        // The user's own relays stay even after an error: only they decide what to remove.
        val badRelays = healthTracker?.getBadRelays().orEmpty().filterNot(::isOwn).toSet()
        val filtered = configs.filter {
            it.url !in blockedUrls && it.url !in badRelays && RelayConfig.isValidUrl(it.url)
        }.distinctBy { it.url }.take(MAX_PERSISTENT)

        val wanted = filtered.map { it.url }.toSet()
        for (relay in relays.filter { it.config.url !in wanted }) {
            relays.remove(relay)
            release(relay, ::isPostSub)
        }

        val current = relays.associateBy { it.config.url }
        for (config in filtered) {
            val relay = current[config.url]
            if (relay != null) relay.config = config
            else relays.add(share(config).also { it.config = config })
        }
        updateConnectedCount()
    }

    fun updateDmRelays(urls: List<String>) {
        val wanted = urls.filter { it !in blockedUrls && RelayConfig.isValidUrl(it) }.distinct().take(MAX_DM_RELAYS)
        for (relay in dmRelays.filter { it.config.url !in wanted }) {
            dmRelays.remove(relay)
            release(relay, ::isDmSub)
        }
        val current = dmRelays.map { it.config.url }.toSet()
        for (url in wanted) {
            if (url in current) continue
            val relay = share(RelayConfig(url))
            dmRelays.add(relay)
            askForDms(relay)
        }
        updateConnectedCount()
    }

    /** What the user's DMs are asked for with, and when each relay was last asked and last answered. */
    private var dmFilter: Filter? = null
    private val dmsAskedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val dmsAnsweredAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Asks for the user's DMs from their DM relays, or from every relay when they have none.
     * Each relay is asked for everything the first time, and after that for what came since it
     * last answered. One time for all of them lost the DMs on a relay that was down while
     * another answered. Safe to call again and again.
     */
    fun requestDms(filter: Filter) {
        if (filter != dmFilter) clearDmTimes()
        dmFilter = filter
        for (relay in dmRelays.ifEmpty { relays }) askForDms(relay)
    }

    private fun askForDms(relay: Relay) {
        val filter = dmFilter ?: return
        val url = relay.config.url
        val since = dmsAnsweredAt[url]?.let { it - GIFT_WRAP_BACKDATE_SECS }
        dmsAskedAt[url] = System.currentTimeMillis() / 1000
        val message = ClientMessage.req(DM_SUB, filter.copy(since = since))
        trackSubscription(url, DM_SUB, message)
        relay.send(message)
    }

    private fun clearDmTimes() {
        dmFilter = null
        dmsAskedAt.clear()
        dmsAnsweredAt.clear()
    }

    /**
     * Ensure a persistent (auto-reconnect) connection to a group chat relay exists.
     * Must be called before sending subscriptions so the relay survives disconnection.
     */
    fun ensureGroupRelay(url: String) {
        if (url in blockedUrls || !RelayConfig.isValidUrl(url)) return
        // Chat relay AUTH challenges route through the tier-2 prompt flow so the user
        // can decide to reveal their pubkey for private/hidden group access.
        groupRelayAuthTargets.add(url)
        if (groupRelays.containsKey(url)) return
        groupRelays[url] = share(RelayConfig(url))
        updateConnectedCount()
    }

    fun removeGroupRelay(url: String) {
        val relay = groupRelays.remove(url) ?: return
        release(relay) { it.startsWith(GROUP_SUBS) }
        if (relayIndex[url] == null) activeSubscriptions.remove(url)
        updateConnectedCount()
    }

    fun sendToDmRelays(message: String) {
        val subId = extractSubId(message)
        for (relay in dmRelays) {
            if (subId != null) trackSubscription(relay.config.url, subId, message)
            relay.send(message)
        }
    }

    fun hasDmRelays(): Boolean = dmRelays.isNotEmpty()

    private fun wireByteTracking(relay: Relay) {
        relay.onBytesReceived = { url, size ->
            if (appIsActive) healthTracker?.onBytesReceived(url, size)
        }
        relay.onBytesSent = { url, size ->
            if (appIsActive) healthTracker?.onBytesSent(url, size)
        }
    }

    private fun setReconnectEnabled(enabled: Boolean) {
        for (relay in keptRelays()) relay.reconnectEnabled = enabled
        for (relay in ephemeralRelays.values.toList()) relay.reconnectEnabled = enabled
        if (!enabled) Log.d("RLC", "[Pool] auto-reconnect suppressed (app backgrounded)")
    }

    private fun cancelRelayJobs(url: String) {
        clearRelayAuthSession(url)
        refusedSubs.remove(url)
        relayJobs.remove(url)?.cancel()
    }

    private fun collectMessages(relay: Relay) {
        clearRelayAuthSession(relay.config.url)
        // One child scope per relay, so its collectors stop with the relay and with the pool.
        val parentJob = SupervisorJob(scope.coroutineContext[Job])
        val relayScope = CoroutineScope(scope.coroutineContext + parentJob)
        relayJobs[relay.config.url]?.cancel()
        relayJobs[relay.config.url] = parentJob

        relayScope.launch {
            relay.messages.collect { msg ->
                when (msg) {
                    is RelayMessage.EventMsg -> {
                        // Validate independently of delivery dedup, including bypass subscriptions.
                        // Awaiting admission/results also preserves EVENT-before-EOSE ordering.
                        if (!signatureVerifier.verify(msg.event)) {
                            Log.w("RelayPool", "Invalid signature: id=${msg.event.id.take(12)} kind=${msg.event.kind} relay=${relay.config.url}")
                            return@collect
                        }
                        // Queries need every relay's own answer, so they never enter the shared stream.
                        val query = queries[msg.subscriptionId]
                        if (query != null) {
                            query.onEvent(relay.config.url, msg.event)
                            return@collect
                        }
                        if (msg.subscriptionId.startsWith(QUERY_SUB_PREFIX)) return@collect
                        // Some subscriptions bypass dedup since events may already
                        // have been seen during feed loading
                        val bypassDedup = dedupBypassPrefixes.any {
                            if (it.endsWith("-")) msg.subscriptionId.startsWith(it)
                            else msg.subscriptionId == it || msg.subscriptionId.startsWith(it)
                        }
                        val shouldEmit = if (bypassDedup) {
                            true
                        } else {
                            // Atomic check-then-put to prevent duplicate events from concurrent relays
                            synchronized(seenLock) {
                                if (seenEvents.get(msg.event.id) == null) {
                                    seenEvents.put(msg.event.id, true)
                                    true
                                } else {
                                    false
                                }
                            }
                        }
                        if (shouldEmit) {
                            if (msg.event.kind == 1018) {
                                Log.d("POLL", "[Pool] emit kind 1018 id=${msg.event.id.take(12)} sub=${msg.subscriptionId} relay=${relay.config.url}")
                            }
                            _events.emit(msg.event)
                            val relayEvent = RelayEvent(msg.event, relay.config.url, msg.subscriptionId)
                            _relayEvents.emit(relayEvent)
                            // Forward to local relay (fire-and-forget)
                            if (localRelay != null && relay !== localRelay && shouldForwardToLocalRelay(msg.event)) {
                                localRelay?.send(ClientMessage.event(msg.event))
                            }
                            subEventCounts.getOrPut(msg.subscriptionId) { java.util.concurrent.atomic.AtomicInteger(0) }.incrementAndGet()
                            if (msg.subscriptionId.startsWith("feed")) {
                                val count = ++feedEventCounter
                                if (count == 1 || count % 50 == 0) {
                                    Log.d("RLC", "[Pool] feed event #$count: kind=${msg.event.kind} from=${msg.event.pubkey.take(8)} relay=${relay.config.url}")
                                }
                            }
                        } else if (msg.subscriptionId.startsWith("feed")) {
                            val count = ++feedEventDedupCounter
                            if (count == 1 || count % 50 == 0) {
                                Log.d("RLC", "[Pool] feed event DEDUPED #$count: kind=${msg.event.kind} from=${msg.event.pubkey.take(8)}")
                            }
                        }
                        if (appIsActive) healthTracker?.onEventReceived(relay.config.url, 0)
                        unsupportedCounts.remove(relay.config.url) // Relay works, clear counter
                    }
                    is RelayMessage.Eose -> {
                        queries[msg.subscriptionId]?.onComplete(relay.config.url)
                        val count   = subEventCounts[msg.subscriptionId]?.get() ?: 0
                        val elapsed = subStartTimes[msg.subscriptionId]?.let { System.currentTimeMillis() - it } ?: -1L
                        Log.d("SUBLOG", "EOSE sub=${msg.subscriptionId} relay=${relay.config.url}: $count events in ${elapsed}ms")
                        if (msg.subscriptionId == DM_SUB) {
                            dmsAskedAt[relay.config.url]?.let { dmsAnsweredAt[relay.config.url] = it }
                        }
                        _eoseSignals.tryEmit(msg.subscriptionId)
                        _relayEoses.emit(RelayEose(relay.config.url, msg.subscriptionId))
                        unsupportedCounts.remove(relay.config.url) // Relay works, clear counter
                    }
                    is RelayMessage.Ok -> {
                        expectedOks[relay.config.url to msg.eventId]?.complete(msg)
                        _publishResults.tryEmit(PublishResult(
                            relayUrl = relay.config.url,
                            eventId = msg.eventId,
                            accepted = msg.accepted,
                            message = msg.message
                        ))
                        if (!msg.accepted) {
                            addConsoleEntry(ConsoleLogEntry(
                                relayUrl = relay.config.url,
                                type = ConsoleLogType.OK_REJECTED,
                                message = msg.message
                            ))
                        }
                    }
                    is RelayMessage.Notice -> {
                        addConsoleEntry(ConsoleLogEntry(
                            relayUrl = relay.config.url,
                            type = ConsoleLogType.NOTICE,
                            message = msg.message
                        ))
                        if (appIsActive && isRateLimitMessage(msg.message)) {
                            healthTracker?.onRateLimitHit(relay.config.url)
                        }
                        // Detect relays that don't support standard Nostr protocol
                        // (e.g., push notification relays like notify.damus.io)
                        if (isUnsupportedMessage(msg.message)) {
                            val count = unsupportedCounts.merge(relay.config.url, 1) { a, b -> a + b } ?: 1
                            if (count >= UNSUPPORTED_THRESHOLD) {
                                Log.w("RelayPool", "Relay ${relay.config.url} doesn't support standard protocol ($count unsupported notices), disconnecting")
                                addConsoleEntry(ConsoleLogEntry(
                                    relayUrl = relay.config.url,
                                    type = ConsoleLogType.NOTICE,
                                    message = "Disconnected: relay does not support standard Nostr protocol"
                                ))
                                disconnectRelay(relay.config.url)
                                blockedUrls = blockedUrls + relay.config.url
                            }
                        }
                    }
                    is RelayMessage.Closed -> {
                        queries[msg.subscriptionId]?.onFailed(relay.config.url)
                        if (msg.message.startsWith(AUTH_REQUIRED)) {
                            val firstTime = refusedSubs.getOrPut(relay.config.url) {
                                java.util.concurrent.ConcurrentHashMap.newKeySet()
                            }.add(msg.subscriptionId)
                            // Refused just before the sign-in was accepted: ask once more now.
                            if (firstTime && isAuthenticated(relay.config.url)) {
                                activeSubscriptions[relay.config.url]?.get(msg.subscriptionId)?.let(relay::send)
                            }
                        }
                        addConsoleEntry(ConsoleLogEntry(
                            relayUrl = relay.config.url,
                            type = ConsoleLogType.NOTICE,
                            message = "CLOSED [${msg.subscriptionId}]: ${msg.message}"
                        ))
                        if (DiagnosticLogger.isEnabled &&
                            (msg.subscriptionId.startsWith("notif") || msg.subscriptionId == "dms")) {
                            DiagnosticLogger.log("CLOSED", "sub=${msg.subscriptionId} relay=${relay.config.url} " +
                                "msg=${msg.message}")
                        }
                        if (appIsActive && isRateLimitMessage(msg.message)) {
                            healthTracker?.onRateLimitHit(relay.config.url)
                        }
                        if (msg.subscriptionId.startsWith("grp-")) {
                            scope.launch {
                                groupRelayErrors.emit(Triple(relay.config.url, msg.subscriptionId, msg.message))
                            }
                        }
                    }
                    else -> {}
                }
            }
        }
        relayScope.launch {
            relay.connectionErrors.collect { if (appIsActive) addConsoleEntry(it) }
        }
        relayScope.launch {
            relay.connectionState.collect { connected ->
                if (relayIndex[relay.config.url] !== relay) return@collect
                Log.d("RLC", "[Pool] connectionState=$connected for ${relay.config.url} | relay.isConnected=${relay.isConnected} appIsActive=$appIsActive isReconnecting=$isReconnecting")
                updateConnectedCount()
                if (connected) {
                    // Always resync regardless of appIsActive — relays that connect
                    // during the awaitAnyConnected window (before appIsActive=true)
                    // would otherwise miss their subscriptions entirely.
                    resyncSubscriptions(relay)
                    if (appIsActive && !isReconnecting) healthTracker?.onRelayConnected(relay.config.url)
                } else {
                    if (appIsActive && !isReconnecting) healthTracker?.closeSession(relay.config.url)
                    clearRelayAuthSession(relay.config.url)
                    refusedSubs.remove(relay.config.url)
                    subscriptionTracker.untrackRelay(relay.config.url)
                }
            }
        }
        collectRelayFailures(relay, relayScope)
        collectAuthChallenges(relay, relayScope)
    }

    private fun collectAuthChallenges(relay: Relay, relayScope: CoroutineScope) {
        relayScope.launch {
            relay.authChallenges.collect { challenge -> onAuthChallenge(relay, challenge) }
        }
    }

    private suspend fun onAuthChallenge(relay: Relay, challenge: String) {
        val url = relay.config.url
        val request = synchronized(authLock) {
            if (authSigner == null || relayIndex[url] !== relay || !relay.isConnected) return
            // Already being answered, or waiting for the user.
            if (authSessions[url]?.challenge == challenge) return
            clearRelayAuthSession(url)
            val trusted = url in pinnedRelayUrls || dmRelays.any { it.config.url == url }
            val needsApproval = url in dmDeliveryTargets || url in groupRelayAuthTargets
            if (trusted && !relay.config.auth) return
            if (!trusted && !needsApproval) return
            val request = PendingAuthRequest(url, challenge)
            authSessions[url] = request
            if (!trusted && url !in userApprovedAuthRelays) {
                _pendingAuthRequest.value = request
                return
            }
            request
        }
        sendAuth(request)
    }

    private fun updateConnectedCount() {
        val kept = keptRelays()
        val permanent = kept.count { it.isConnected }
        val ephemeral = ephemeralRelays.values.count { it.isConnected }
        val total = permanent + ephemeral
        val prev = _connectedCount.value
        _connectedCount.value = total
        if (total != prev) {
            Log.d("RLC", "[Pool] connectedCount $prev → $total (kept=$permanent/${kept.size} ephemeral=$ephemeral/${ephemeralRelays.size}) appIsActive=$appIsActive")
        }
    }

    fun getAllConnectedUrls(): List<String> {
        val urls = mutableListOf<String>()
        for (relay in relays) {
            if (relay.isConnected) urls.add(relay.config.url)
        }
        for ((url, relay) in ephemeralRelays) {
            if (relay.isConnected) urls.add(url)
        }
        return urls
    }

    fun sendToWriteRelays(message: String): Int {
        val isEvent = message.startsWith("[\"EVENT\"")
        var sentCount = 0
        for (relay in relays) {
            if (relay.config.write) {
                if (relay.send(message)) sentCount++
                if (isEvent && appIsActive) healthTracker?.onEventSent(relay.config.url, message.length)
            }
        }
        // Also forward to local relay for own published events
        if (isEvent && localRelay != null && localRelayConfig?.enabled == true) {
            localRelay?.send(message)
        }
        return sentCount
    }

    /** Send an EVENT message to all relays (read + write) so every relay gets it. */
    fun sendToAllRelays(message: String): Int {
        var sentCount = 0
        for (relay in relays) {
            if (relay.send(message)) sentCount++
        }
        return sentCount
    }

    /**
     * Triggers connect() on any disconnected write relays and waits briefly
     * for at least one to become connected. Returns the number of connected
     * write relays after the wait.
     */
    suspend fun ensureWriteRelaysConnected(timeoutMs: Long = 5000): Int {
        val writeRelays = relays.filter { it.config.write }
        val alreadyConnected = writeRelays.count { it.isConnected }
        if (alreadyConnected > 0) return alreadyConnected

        Log.d("RLC", "[Pool] ensureWriteRelaysConnected — 0/${writeRelays.size} connected, triggering reconnect")
        for (relay in writeRelays) {
            if (!relay.isConnected) {
                relay.resetBackoff()
                relay.connect()
            }
        }

        // Poll briefly for a write relay to connect
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val connected = writeRelays.count { it.isConnected }
            if (connected > 0) {
                Log.d("RLC", "[Pool] ensureWriteRelaysConnected — $connected write relay(s) now connected")
                return connected
            }
            delay(200)
        }
        val final = writeRelays.count { it.isConnected }
        Log.d("RLC", "[Pool] ensureWriteRelaysConnected — timed out, $final write relay(s) connected")
        return final
    }

    /** Ensure all persistent relays are connected, reconnecting any that are down. */
    suspend fun ensureAllRelaysConnected(timeoutMs: Long = 5000): Int {
        val disconnected = relays.filter { !it.isConnected }
        if (disconnected.isEmpty()) return relays.size

        Log.d("RLC", "[Pool] ensureAllRelaysConnected — ${relays.size - disconnected.size}/${relays.size} connected, reconnecting ${disconnected.size}")
        for (relay in disconnected) {
            relay.resetBackoff()
            relay.connect()
        }

        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val connected = relays.count { it.isConnected }
            if (connected >= relays.size) {
                Log.d("RLC", "[Pool] ensureAllRelaysConnected — all $connected relay(s) connected")
                return connected
            }
            delay(200)
        }
        val final = relays.count { it.isConnected }
        Log.d("RLC", "[Pool] ensureAllRelaysConnected — timed out, $final/${relays.size} connected")
        return final
    }

    /**
     * Start tracking OK responses for a published event.
     * Updates [broadcastState] as relays respond, then auto-clears after all respond or timeout.
     */
    fun trackPublish(eventId: String, sentCount: Int) {
        _broadcastState.value = BroadcastState(accepted = 0, sent = sentCount)
        scope.launch {
            var accepted = 0
            var received = 0
            withTimeoutOrNull(5000L) {
                _publishResults
                    .filter { it.eventId == eventId }
                    .collect {
                        if (it.accepted) accepted++
                        received++
                        _broadcastState.value = BroadcastState(accepted = accepted, sent = sentCount)
                        if (received >= sentCount) return@collect
                    }
            }
            delay(1500)
            _broadcastState.value = null
        }
    }

    /**
     * Runs [send] and waits for the first accepted NIP-20 OK for [eventId].
     *
     * The OK collector is started BEFORE [send] runs so a fast acknowledgment
     * cannot be missed. While waiting it also drives [broadcastState] for the
     * broadcast pill, replacing [trackPublish] for callers of this method.
     *
     * Returns the sent count from [send] plus whether any relay accepted the
     * event within [timeoutMs]. An unconfirmed outcome means no relay
     * acknowledged the event; with a half-open socket (e.g. after device
     * sleep) OkHttp still reports the enqueue as successful, so this is the
     * only reliable delivery signal.
     */
    suspend fun publishWithConfirmation(
        eventId: String,
        timeoutMs: Long = PUBLISH_OK_TIMEOUT_MS,
        send: () -> Int
    ): PublishOutcome {
        val firstAccepted = CompletableDeferred<Unit>()
        var accepted = 0
        var sent = 0
        val collector = scope.launch {
            publishResults
                .filter { it.eventId == eventId }
                .collect { result ->
                    if (result.accepted) {
                        accepted++
                        if (!firstAccepted.isCompleted) firstAccepted.complete(Unit)
                    }
                    _broadcastState.value = BroadcastState(accepted = accepted, sent = sent)
                }
        }
        sent = send()
        if (sent == 0) {
            collector.cancel()
            return PublishOutcome(0, false)
        }
        _broadcastState.value = BroadcastState(accepted = accepted, sent = sent)
        val confirmed = withTimeoutOrNull(timeoutMs) {
            firstAccepted.await()
            true
        } ?: false
        // Keep counting straggler OKs for the pill briefly, then clear it
        // (mirrors trackPublish's lifecycle).
        scope.launch {
            delay(4000)
            collector.cancel()
            delay(1500)
            _broadcastState.value = null
        }
        return PublishOutcome(sent, confirmed)
    }

    /**
     * Force-reconnects all write relays by tearing down their sockets and
     * reconnecting. Unlike [ensureWriteRelaysConnected], this also recycles
     * relays whose [Relay.isConnected] flag is stale (half-open TCP after
     * device sleep, where OkHttp has not yet noticed the dead socket).
     * Returns the number of write relays connected after waiting up to
     * [timeoutMs].
     */
    suspend fun cycleWriteRelays(timeoutMs: Long = 5000): Int {
        val writeRelays = relays.filter { it.config.write }
        if (writeRelays.isEmpty()) return 0
        Log.d("RLC", "[Pool] cycleWriteRelays — recycling ${writeRelays.size} write relay socket(s)")
        for (relay in writeRelays) {
            relay.forceDisconnect()
            relay.resetBackoff()
            relay.connect()
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val connected = writeRelays.count { it.isConnected }
            if (connected > 0) return connected
            delay(200)
        }
        return writeRelays.count { it.isConnected }
    }

    fun sendToReadRelays(message: String) {
        val subId = extractSubId(message)
        var sentCount = 0
        for (relay in relays) {
            if (relay.config.read) {
                if (subId != null) {
                    if (!subscriptionTracker.hasCapacity(relay.config.url, subId)) continue
                    subscriptionTracker.track(relay.config.url, subId)
                    trackSubscription(relay.config.url, subId, message)
                }
                relay.send(message)
                sentCount++
            }
        }
        if (subId != null) {
            logSubStart(subId, message)
            Log.d("RLC", "[Pool] sendToReadRelays sub=$subId → $sentCount relays")
        }
    }

    fun sendToAll(message: String) {
        val subId = extractSubId(message)
        var sentCount = 0
        for (relay in relays) {
            if (subId != null) {
                if (!subscriptionTracker.hasCapacity(relay.config.url, subId)) continue
                subscriptionTracker.track(relay.config.url, subId)
                trackSubscription(relay.config.url, subId, message)
            }
            relay.send(message)
            sentCount++
        }
        if (subId != null) {
            logSubStart(subId, message)
            Log.d("RLC", "[Pool] sendToAll sub=$subId → $sentCount relays")
        }
    }

    /** Mark which relay URLs are the user's own pinned relays (from NIP-65). */
    fun setPinnedRelays(urls: Set<String>) {
        pinnedRelayUrls = urls
    }

    fun getPinnedRelayUrls(): Set<String> = pinnedRelayUrls

    /**
     * Send to only the first [maxRelays] connected relays (prioritizing pinned relays).
     * Used for metadata fetches where full broadcast is wasteful.
     */
    fun sendToTopRelays(message: String, maxRelays: Int = 10): Int {
        val subId = extractSubId(message)
        var sentCount = 0
        // Send to pinned relays first
        for (relay in relays) {
            if (sentCount >= maxRelays) break
            if (relay.config.url in pinnedRelayUrls && relay.isConnected) {
                if (subId != null) {
                    if (!subscriptionTracker.hasCapacity(relay.config.url, subId)) continue
                    subscriptionTracker.track(relay.config.url, subId)
                    trackSubscription(relay.config.url, subId, message)
                }
                relay.send(message)
                sentCount++
            }
        }
        // Fill remaining slots with other connected relays
        for (relay in relays) {
            if (sentCount >= maxRelays) break
            if (relay.config.url !in pinnedRelayUrls && relay.isConnected) {
                if (subId != null) {
                    if (!subscriptionTracker.hasCapacity(relay.config.url, subId)) continue
                    subscriptionTracker.track(relay.config.url, subId)
                    trackSubscription(relay.config.url, subId, message)
                }
                relay.send(message)
                sentCount++
            }
        }
        if (subId != null) {
            logSubStart(subId, message)
            Log.d("RLC", "[Pool] sendToTopRelays sub=$subId → $sentCount/$maxRelays relays")
        }
        return sentCount
    }

    fun sendToRelay(url: String, message: String) {
        val subId = extractSubId(message)
        if (subId != null) {
            if (!subscriptionTracker.hasCapacity(url, subId)) {
                Log.d("RLC", "[Pool] sendToRelay($url) SKIPPED sub=$subId — no capacity")
                return
            }
            subscriptionTracker.track(url, subId)
            trackSubscription(url, subId, message)
        }
        val relay = relayIndex[url]
        if (relay == null) {
            Log.d("RLC", "[Pool] sendToRelay($url) SKIPPED — not in relayIndex")
        } else {
            val sent = relay.send(message)
            if (subId != null) {
                logSubStart(subId, message)
                Log.d("RLC", "[Pool] sendToRelay($url) sub=$subId sent=$sent connected=${relay.isConnected}")
            }
        }
    }

    /** Extracts subscription ID from a REQ message: ["REQ","subId",...] */
    private fun extractSubId(message: String): String? {
        if (!message.startsWith("[\"REQ\",\"")) return null
        val start = 8 // after ["REQ","
        val end = message.indexOf('"', start)
        return if (end > start) message.substring(start, end) else null
    }

    private fun logSubStart(subId: String, message: String) {
        if (subStartTimes.putIfAbsent(subId, System.currentTimeMillis()) != null) return // already logged
        // message format: ["REQ","subId",{filter...}]
        val filterStart = 8 + subId.length + 2  // skip past ["REQ","<subId>",
        val filterSummary = if (filterStart < message.length) message.substring(filterStart).take(300) else "(none)"
        Log.d("SUBLOG", "NEW sub=$subId | $filterSummary")
    }

    /** Track a REQ message for a relay so it can be re-sent on reconnect. */
    private fun trackSubscription(relayUrl: String, subId: String, message: String) {
        activeSubscriptions.getOrPut(relayUrl) {
            java.util.concurrent.ConcurrentHashMap()
        }[subId] = message
    }

    /** Remove a tracked subscription for a relay. */
    private fun untrackSubscription(relayUrl: String, subId: String) {
        activeSubscriptions[relayUrl]?.remove(subId)
    }

    /**
     * Open a connection to a relay without sending any messages — useful to trigger the AUTH
     * handshake before sending an event that requires authentication.
     */
    fun connectEphemeralRelay(url: String) {
        if (url in blockedUrls) return
        if (!isAllowedEphemeralUrl(url)) return
        if (ephemeralRelays.containsKey(url) || relayIndex.containsKey(url)) return
        if (ephemeralRelays.size >= MAX_EPHEMERAL) return
        ephemeralRelays.computeIfAbsent(url) {
            createRelay(RelayConfig(url, read = true, write = false)).also { it.autoReconnect = false }
        }
        ephemeralLastUsed[url] = System.currentTimeMillis()
    }

    fun sendToRelayOrEphemeral(
        url: String,
        message: String,
        skipBadCheck: Boolean = false,
        write: Boolean = false,
        autoReconnect: Boolean = false
    ): Boolean {
        val relay = relayFor(url, skipBadCheck, write, autoReconnect) ?: return false
        val subId = extractSubId(message)
        if (subId != null) {
            if (!subscriptionTracker.hasCapacity(url, subId)) {
                Log.d("RLC", "[Pool] sendToRelayOrEphemeral($url) SKIPPED sub=$subId — no capacity")
                return false
            }
            subscriptionTracker.track(url, subId)
            trackSubscription(url, subId, message)
            logSubStart(subId, message)
        }
        relay.send(message)
        return true
    }

    /** Whether [relayFor] would find or open a connection to [url]. */
    fun canReach(url: String): Boolean {
        if (url in blockedUrls || !isAllowedEphemeralUrl(url)) return false
        if (healthTracker?.isBad(url) == true && !isOwn(url)) return false
        if (relayIndex.containsKey(url)) return true
        return (relayCooldowns[url] ?: 0L) <= System.currentTimeMillis()
    }

    /** The connection to [url], or a new temporary one. Null if it's blocked, resting, or there's no room. */
    private fun relayFor(
        url: String,
        skipBadCheck: Boolean = false,
        write: Boolean = false,
        autoReconnect: Boolean = false
    ): Relay? {
        if (url in blockedUrls || !isAllowedEphemeralUrl(url)) return null
        if (!skipBadCheck && healthTracker?.isBad(url) == true && !isOwn(url)) return null

        val open = relayIndex[url]
        if (open != null && !ephemeralRelays.containsKey(url)) return open

        // Relays that just failed rest a while
        val cooldownUntil = relayCooldowns[url]
        if (cooldownUntil != null && System.currentTimeMillis() < cooldownUntil) return null

        // Cap ephemeral relays to prevent connection explosion.
        // Evict the least-recently-used ephemeral relay to make room — user-initiated
        // connections (relay feed, thread views) shouldn't fail because stale outbox
        // routing connections filled the pool.
        if (open == null && ephemeralRelays.size >= MAX_EPHEMERAL) {
            val now = System.currentTimeMillis()
            val leastUsed = ephemeralLastUsed.entries
                .filter { now - it.value >= EPHEMERAL_MIN_IDLE_MS && !carriesFeed(it.key) }
                .minByOrNull { it.value }
            if (leastUsed == null) {
                Log.d("RLC", "[Pool] $url SKIPPED — ephemeral cap ($MAX_EPHEMERAL) reached")
                return null
            }
            Log.d("RLC", "[Pool] ephemeral cap reached — evicting LRU ephemeral ${leastUsed.key}")
            closeEphemeral(leastUsed.key)
            updateConnectedCount()
        }

        // computeIfAbsent is atomic on ConcurrentHashMap
        val relay = ephemeralRelays.computeIfAbsent(url) {
            createRelay(RelayConfig(url, read = true, write = write)).also { it.autoReconnect = autoReconnect }
        }
        if (autoReconnect) relay.autoReconnect = true
        ephemeralLastUsed[url] = System.currentTimeMillis()
        // The relay may have hung up since it was last used.
        if (!relay.isConnected) relay.connect()
        return relay
    }

    /** Whether Home is getting new posts from this temporary relay, which then isn't idle. */
    private fun carriesFeed(url: String): Boolean =
        activeSubscriptions[url]?.keys?.any { it.startsWith("feed") } == true

    private fun cooldownForFailure(httpCode: Int?): Long {
        return if (httpCode != null && httpCode in 400..499) COOLDOWN_REJECTED_MS else COOLDOWN_DOWN_MS
    }

    private fun collectRelayFailures(relay: Relay, relayScope: CoroutineScope) {
        relayScope.launch {
            relay.failures.collect { failure ->
                val isEphemeral = ephemeralRelays.containsKey(relay.config.url)
                // Never mark ephemeral relays bad in the health tracker — they're user-initiated
                // (search, outbox routing) and already have an in-memory cooldown. Persisting them
                // as bad would silently block search and outbox queries across sessions.
                if (appIsActive && !isEphemeral) {
                    val url = relay.config.url
                    when {
                        failure.httpCode == 429 -> healthTracker?.onRateLimitHit(url)
                        // The user's own relays are kept and tried again, less often each time.
                        isOwn(url) -> {}
                        failure.httpCode != null && failure.httpCode in 500..599 ->
                            healthTracker?.onServerError(url, failure.httpCode)
                        // Only while another relay works: otherwise it's our connection that's down.
                        relay.failedInARow >= UNREACHABLE_AFTER && keptRelays().any { it.isConnected } ->
                            healthTracker?.onUnreachable(url)
                    }
                }
                // Only apply cooldowns to ephemeral relays.
                // Kept relays wait longer after each failure, see Relay.reconnect(). Coming back
                // to the app starts that again from the shortest wait.
                if (isEphemeral) {
                    val cooldownMs = cooldownForFailure(failure.httpCode)
                    val until = System.currentTimeMillis() + cooldownMs
                    relay.cooldownUntil = until
                    relayCooldowns[relay.config.url] = until
                    relay.autoReconnect = false
                    ephemeralRelays.remove(relay.config.url)
                    ephemeralLastUsed.remove(relay.config.url)
                    relayIndex.remove(relay.config.url)
                    clearRelayAuthSession(relay.config.url)
                    Log.d("RelayPool", "Cooldown ${cooldownMs / 1000}s for ephemeral ${relay.config.url} (http=${failure.httpCode})")
                } else {
                    Log.d("RelayPool", "Failure on persistent relay ${relay.config.url} (http=${failure.httpCode}), will retry")
                }
            }
        }
    }

    /**
     * Re-send all tracked subscriptions for a relay after it reconnects.
     * This ensures data flows immediately instead of the relay sitting idle.
     */
    private fun resyncSubscriptions(relay: Relay) {
        val subs = activeSubscriptions[relay.config.url] ?: run {
            Log.d("RLC", "[Pool] resync ${relay.config.url}: no tracked subscriptions")
            return
        }
        // Snapshot to avoid ConcurrentModificationException — reconnectAll can clear
        // activeSubscriptions on a different thread while we iterate here.
        val snapshot = try { subs.entries.toList() } catch (e: Exception) {
            Log.w("RLC", "[Pool] resync ${relay.config.url}: snapshot failed (concurrent modification)")
            return
        }
        if (snapshot.isEmpty()) {
            Log.d("RLC", "[Pool] resync ${relay.config.url}: 0 subscriptions (empty map)")
            return
        }
        Log.d("RLC", "[Pool] resync ${relay.config.url}: sending ${snapshot.size} subs: ${snapshot.map { it.key }}")
        if (DiagnosticLogger.isEnabled) {
            DiagnosticLogger.log("RESYNC", "relay=${relay.config.url} subs=${snapshot.map { it.key }}")
        }
        for ((_, message) in snapshot) {
            relay.send(message)
        }
    }

    private fun isRateLimitMessage(message: String): Boolean {
        return message.contains("rate", ignoreCase = true) ||
            message.contains("throttle", ignoreCase = true) ||
            message.contains("slow down", ignoreCase = true) ||
            message.contains("too many", ignoreCase = true)
    }

    private fun isUnsupportedMessage(message: String): Boolean {
        return message.contains("unsupported", ignoreCase = true) ||
            message.contains("not supported", ignoreCase = true) ||
            message.contains("unknown message", ignoreCase = true)
    }

    /** Loopback/LAN hosts get the never-proxied client — Tor refuses private
     *  network targets, and they can't leak the user's IP anyway. */
    private fun clientProviderFor(url: String): () -> OkHttpClient {
        val host = url.substringAfter("://").substringBefore("/").substringBefore(":")
        val isPrivate = host == "localhost" || host == "127.0.0.1" || host == "[::1]" ||
            host.startsWith("10.") || host.startsWith("192.168.") ||
            Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(host)
        return if (isPrivate) ({ HttpClientFactory.getLoopbackClient() }) else clientProvider
    }

    /** True while a Tor toggle is replacing the relay client — blocks reconnect
     *  storms against a SOCKS port that isn't up yet (which would trip the
     *  per-relay 5-minute connection-attempt cooldown). */
    @Volatile var torSwitchInProgress = false
        private set

    /** Immediately tears down every WebSocket and suppresses all reconnect paths.
     *  Call before starting/stopping the Tor daemon. */
    fun suspendForTorSwitch() {
        torSwitchInProgress = true
        val all = keptRelays() + ephemeralRelays.values + listOfNotNull(localRelay)
        for (relay in all) {
            relay.reconnectEnabled = false
            relay.forceDisconnect()
        }
        updateConnectedCount()
        Log.d("RLC", "[Pool] suspendForTorSwitch — dropped ${all.size} relay sockets")
    }

    /** Re-enables connections after a Tor switch; relays resolve the new client
     *  through their provider on connect. */
    fun resumeAfterTorSwitch() {
        torSwitchInProgress = false
        localRelay?.let { if (it.config.url == localRelayConfig?.url) { it.reconnectEnabled = true; it.connect() } }
        reconnectAll()
        Log.d("RLC", "[Pool] resumeAfterTorSwitch — reconnect issued")
    }

    fun reconnectAll(): Int {
        if (torSwitchInProgress) {
            Log.d("RLC", "[Pool] reconnectAll() skipped — Tor switch in progress")
            return 0
        }
        clearAuthSessions()
        Log.d("RLC", "[Pool] reconnectAll() START — persistent=${relays.size} dm=${dmRelays.size} ephemeral=${ephemeralRelays.size} activeSubs=${activeSubscriptions.size}")
        reconnectGeneration++
        isReconnecting = true
        // Clear all cooldowns — background failures shouldn't block reconnection
        relayCooldowns.clear()
        // Only keep long-lived subscriptions that won't be re-established by onReconnected.
        // Feed, engagement, loadmore, etc. are transient and will be resent fresh.
        for (relayMap in activeSubscriptions.values) {
            relayMap.keys.retainAll(::isLongLived)
        }
        // Always tear down and reconnect — we cannot trust isConnected after
        // an OS sleep; the socket may be dead even though the flag says true.
        for (relay in keptRelays()) {
            relay.resetBackoff()
            relay.disconnect()
            subscriptionTracker.untrackRelay(relay.config.url)
            relay.connect()
            relay.reconnectEnabled = true
        }
        // Evict ALL ephemeral relays — they'll be recreated on demand.
        // Even "connected" ephemerals may be stale and have autoReconnect=false.
        for ((url, relay) in ephemeralRelays) {
            relay.reconnectEnabled = false  // Suppress onFailure errors from disconnect()
            relay.disconnect()
            relayIndex.remove(url)
            cancelRelayJobs(url)
            activeSubscriptions.remove(url)
            subscriptionTracker.untrackRelay(url)
            authenticatedRelays.remove(url)
        }
        ephemeralRelays.clear()
        ephemeralLastUsed.clear()
        isReconnecting = false
        val total = relays.size + dmRelays.size
        Log.d("RLC", "[Pool] reconnectAll() END — reconnected $total relays, activeSubs remaining=${activeSubscriptions.size}")
        if (DiagnosticLogger.isEnabled) {
            val retainedSubs = activeSubscriptions.values.flatMap { it.keys }.distinct()
            DiagnosticLogger.log("RECONNECT", "reconnectAll completed — $total relays, retainedSubs=$retainedSubs")
        }
        updateConnectedCount()
        return total
    }

    /**
     * The app went to the background (#43). Idle temporary relays are closed, and so is every
     * subscription but DMs, notifications, group chats and [FINISHING_SUBS], so the relays that
     * stay open don't keep sending feeds, threads and profiles that nobody sees. Those are sent again on return,
     * as after any reconnect. A temporary relay used in the last [EPHEMERAL_MIN_IDLE_MS] stays:
     * a reply published just before leaving may still be on its way to it. The regular cleanup
     * closes it later.
     */
    fun quietForBackground(now: Long = System.currentTimeMillis()) {
        if (torSwitchInProgress) return
        var closedRelays = 0
        for (url in ephemeralRelays.keys) {
            if (now - (ephemeralLastUsed[url] ?: 0L) < EPHEMERAL_MIN_IDLE_MS) continue
            closeEphemeral(url)
            closedRelays++
        }
        var closedSubs = 0
        for ((url, subs) in activeSubscriptions) {
            val relay = relayIndex[url]
            for (subId in subs.keys.filterNot { id -> isLongLived(id) || FINISHING_SUBS.any(id::startsWith) }) {
                subs.remove(subId)
                subscriptionTracker.untrack(url, subId)
                // A relay that isn't connected has no subscription to close, and a queued
                // CLOSE would only be sent on a later reconnect.
                if (relay?.isConnected == true) relay.send(ClientMessage.close(subId))
                closedSubs++
            }
        }
        updateConnectedCount()
        Log.d("RLC", "[Pool] quietForBackground — closed $closedRelays temporary relays and $closedSubs subscriptions")
    }

    /** Subscriptions kept through a reconnect or the background: DMs, notifications, groups. */
    private fun isLongLived(subId: String): Boolean = LONG_LIVED_SUBS.any { subId.startsWith(it) }

    /**
     * Force-reconnects ALL relays by tearing down every WebSocket (even "connected" ones)
     * and rebuilding from scratch. Use this after a long background pause where server-side
     * subscriptions have been silently dropped.
     */
    fun forceReconnectAll() {
        if (torSwitchInProgress) {
            Log.d("RLC", "[Pool] forceReconnectAll() skipped — Tor switch in progress")
            return
        }
        clearAuthSessions()
        Log.d("RLC", "[Pool] forceReconnectAll() START — persistent=${relays.size} dm=${dmRelays.size} ephemeral=${ephemeralRelays.size}")
        reconnectGeneration++
        isReconnecting = true
        // Server-side subscriptions are dead — clear tracker so fresh REQs are sent
        subscriptionTracker.clear()
        activeSubscriptions.clear()
        // Clear all cooldowns — background failures shouldn't block reconnection
        relayCooldowns.clear()
        // Tear down and reconnect the relays we keep
        for (relay in keptRelays()) {
            relay.resetBackoff()
            relay.reconnectEnabled = false  // Suppress onFailure errors from disconnect()
            relay.disconnect()
            relay.connect()
            relay.reconnectEnabled = true
        }
        // Evict all ephemeral relays — they'll be recreated on demand
        for ((url, relay) in ephemeralRelays) {
            relay.reconnectEnabled = false  // Suppress onFailure errors from disconnect()
            relay.disconnect()
            relayIndex.remove(url)
            cancelRelayJobs(url)
            authenticatedRelays.remove(url)
        }
        ephemeralRelays.clear()
        ephemeralLastUsed.clear()
        isReconnecting = false
        Log.d("RLC", "[Pool] forceReconnectAll() END — all subs/trackers cleared")
        if (DiagnosticLogger.isEnabled) {
            DiagnosticLogger.log("RECONNECT", "forceReconnectAll completed — all subs cleared")
        }
        updateConnectedCount()
    }

    /**
     * Suspends until at least [minCount] relays are connected, or [timeoutMs] elapses.
     * Returns the connected count at the time of resolution.
     */
    suspend fun awaitAnyConnected(minCount: Int = 1, timeoutMs: Long = 10_000): Int {
        val current = _connectedCount.value
        if (current >= minCount) {
            Log.d("RLC", "[Pool] awaitAnyConnected($minCount) — already at $current, returning immediately")
            return current
        }
        Log.d("RLC", "[Pool] awaitAnyConnected($minCount) — currently $current, waiting up to ${timeoutMs}ms...")
        withTimeoutOrNull(timeoutMs) {
            _connectedCount.first { it >= minCount }
        }
        val result = _connectedCount.value
        Log.d("RLC", "[Pool] awaitAnyConnected($minCount) — resolved with $result")
        return result
    }

    fun closeOnAllRelays(subscriptionId: String) {
        Log.d("RLC", "[Pool] closeOnAllRelays($subscriptionId)")
        if (subscriptionId.startsWith("feed")) {
            Log.d("RLC", "[Pool] closing feed sub — total events=$feedEventCounter deduped=$feedEventDedupCounter")
            feedEventCounter = 0
            feedEventDedupCounter = 0
        }
        subscriptionTracker.untrackAll(subscriptionId)
        subEventCounts.remove(subscriptionId)
        subStartTimes.remove(subscriptionId)
        for (relayMap in activeSubscriptions.values) {
            relayMap.remove(subscriptionId)
        }
        val msg = ClientMessage.close(subscriptionId)
        for (relay in keptRelays()) relay.send(msg)
        for (relay in ephemeralRelays.values) relay.send(msg)
    }

    fun cleanupEphemeralRelays() {
        val now = System.currentTimeMillis()
        ephemeralLastUsed.filter { now - it.value > 5 * 60 * 1000 && !carriesFeed(it.key) }.keys.forEach(::closeEphemeral)
        // Clear expired cooldowns
        val expiredCooldowns = relayCooldowns.filter { now >= it.value }.keys
        for (url in expiredCooldowns) {
            relayCooldowns.remove(url)
        }
    }

    /**
     * Pre-connect an ephemeral relay without sending a message. Use this to start
     * the WebSocket connection early so it's ready when the first REQ arrives.
     */
    fun preConnectEphemeral(url: String) {
        if (url in blockedUrls) return
        if (!isAllowedEphemeralUrl(url)) return
        connectEphemeralRelay(url)
        Log.d("RLC", "[Pool] preConnectEphemeral($url)")
    }

    fun disconnectRelay(url: String) {
        relayIndex.remove(url)?.disconnect()
        relays.removeAll { it.config.url == url }
        dmRelays.removeAll { it.config.url == url }
        groupRelays.remove(url)
        ephemeralRelays.remove(url)
        ephemeralLastUsed.remove(url)
        authenticatedRelays.remove(url)
        subscriptionTracker.untrackRelay(url)
        cancelRelayJobs(url)
        updateConnectedCount()
    }

    /** Closes the connection to [url] only if it's a temporary one. */
    fun disconnectTemporary(url: String) {
        closeEphemeral(url)
        updateConnectedCount()
    }

    fun getRelayUrls(): List<String> = relays.map { it.config.url }

    /** Whether a connection to [url] is already in the pool, of any kind. */
    fun isOpen(url: String): Boolean = relayIndex.containsKey(url)

    fun getDmRelayUrls(): List<String> = dmRelays.map { it.config.url }

    fun getReadRelayUrls(): List<String> = relays.filter { it.config.read }.map { it.config.url }

    fun getWriteRelayUrls(): List<String> = relays.filter { it.config.write }.map { it.config.url }

    fun getEphemeralCount(): Int = ephemeralRelays.size

    fun getEphemeralRelayUrls(): List<String> = ephemeralRelays.keys.toList()

    fun getAllRelayUrls(): List<String> {
        val urls = mutableListOf<String>()
        urls.addAll(relays.map { it.config.url })
        urls.addAll(dmRelays.map { it.config.url })
        urls.addAll(ephemeralRelays.keys)
        return urls.distinct()
    }

    fun isRelayConnected(url: String): Boolean = relayIndex[url]?.isConnected == true

    /** Clear cooldown for a specific relay so it can be retried immediately. */
    fun clearCooldown(url: String) {
        relayCooldowns.remove(url)
    }

    /** Returns remaining cooldown in seconds, or 0 if not on cooldown. */
    fun getRelayCooldownRemaining(url: String): Int {
        val until = relayCooldowns[url] ?: return 0
        val remaining = until - System.currentTimeMillis()
        return if (remaining > 0) (remaining / 1000).toInt() + 1 else 0
    }

    /** Disable auto-reconnect on ephemeral relays so they can be evicted naturally. */
    fun releaseEphemeralRelays(urls: List<String>) {
        for (url in urls) {
            ephemeralRelays[url]?.autoReconnect = false
        }
    }

    fun clearSeenEvents() {
        synchronized(seenLock) {
            seenEvents.evictAll()
        }
    }

    // --- Local relay management ---

    fun updateLocalRelay(config: LocalRelayConfig?, userPubkey: String?) {
        localRelayUserPubkey = userPubkey
        val oldRelay = localRelay
        val oldUrl = oldRelay?.config?.url

        if (config == null || !config.enabled) {
            // Remove local relay
            if (oldRelay != null) {
                oldRelay.forceDisconnect()
                cancelRelayJobs(oldRelay.config.url)
                relayIndex.remove(oldRelay.config.url)
                localRelay = null
                localRelayConfig = null
                Log.d("RLC", "[Pool] local relay removed: $oldUrl")
            }
            return
        }

        localRelayConfig = config

        if (oldRelay != null && oldUrl == config.url) {
            // URL unchanged — just update config, reconnect if needed
            if (!oldRelay.isConnected) oldRelay.connect()
            return
        }

        // Disconnect old if URL changed
        if (oldRelay != null) {
            oldRelay.forceDisconnect()
            cancelRelayJobs(oldRelay.config.url)
            relayIndex.remove(oldRelay.config.url)
        }

        // Create new local relay connection
        val relayConfig = RelayConfig(config.url, read = true, write = true)
        val relay = Relay(relayConfig, clientProviderFor(config.url))
        localRelay = relay
        relayIndex[config.url] = relay
        collectMessages(relay)

        relay.connect()
        Log.d("RLC", "[Pool] local relay connected: ${config.url}")
    }

    fun getLocalRelayUrl(): String? = localRelayConfig?.url

    /**
     * Addresses here often come from other people: relay hints, relay lists, group invites and
     * DM relays. Only public `wss://` relays are allowed, plus the local relay the user set up.
     * Any other `ws://` address could make Satori talk to a device on the user's network, or
     * send in plain text.
     */
    private fun isAllowedEphemeralUrl(url: String): Boolean = isAllowedEphemeralUrl(url, localRelayConfig?.url)

    /** Send a message to the local relay if configured and connected. Fire-and-forget. */
    fun sendToLocalRelay(message: String): Boolean {
        val relay = localRelay ?: return false
        if (localRelayConfig?.enabled != true) return false
        return relay.send(message)
    }

    private fun shouldForwardToLocalRelay(event: NostrEvent): Boolean {
        val config = localRelayConfig ?: return false
        if (!config.enabled) return false
        if (localRelay == null) return false
        if (event.kind !in config.kinds) return false
        return when (config.writePolicy) {
            LocalRelayWritePolicy.OWN_NOTES -> event.pubkey == localRelayUserPubkey
            LocalRelayWritePolicy.TAGGED -> {
                event.pubkey == localRelayUserPubkey ||
                    event.tags.any { it.size >= 2 && it[0] == "p" && it[1] == localRelayUserPubkey }
            }
            LocalRelayWritePolicy.ALL_NOTES -> true
        }
    }

    fun disconnectAll() {
        clearAuthSessions()
        relays.forEach { it.forceDisconnect() }
        relays.clear()
        dmRelays.forEach { it.forceDisconnect() }
        dmRelays.clear()
        groupRelays.values.forEach { it.forceDisconnect() }
        groupRelays.clear()
        ephemeralRelays.values.forEach { it.forceDisconnect() }
        ephemeralRelays.clear()
        ephemeralLastUsed.clear()
        relayCooldowns.clear()
        refusedSubs.clear()
        clearDmTimes()
        localRelay?.forceDisconnect()
        localRelay = null
        localRelayConfig = null
        relayIndex.clear()
        relayJobs.values.forEach { it.cancel() }
        relayJobs.clear()
        subscriptionTracker.clear()
        activeSubscriptions.clear()
        unsupportedCounts.clear()
        _connectedCount.value = 0
    }
}
