package io.github.letdown2491.satori.repo

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.Nip02
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.relay.RelayConfig
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.relay.RelayScoreBoard
import io.github.letdown2491.satori.relay.SubscriptionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class ExtendedNetworkCache(
    val qualifiedPubkeys: Set<String>,
    val firstDegreePubkeys: Set<String>,
    val computedAtEpoch: Long,
    val stats: NetworkStats,
    /** Relay URLs needed to cover the extended network, sorted by coverage count. */
    val relayUrls: List<String> = emptyList(),
    // Legacy fields kept for deserialization compat with old caches
    val authorToRelay: Map<String, String> = emptyMap(),
    val scoredRelayUrls: List<String> = emptyList(),
    val relayHints: Map<String, Set<String>> = emptyMap()
)

@Serializable
data class NetworkStats(
    val firstDegreeCount: Int,
    val totalSecondDegree: Int,
    val qualifiedCount: Int,
    val relaysCovered: Int
)

sealed class DiscoveryState {
    data object Idle : DiscoveryState()
    data class FetchingFollowLists(val fetched: Int, val total: Int) : DiscoveryState()
    data class BuildingGraph(val processed: Int, val total: Int) : DiscoveryState()
    data class ComputingNetwork(val uniqueUsers: Int) : DiscoveryState()
    data class Filtering(val qualified: Int) : DiscoveryState()
    data class FetchingRelayLists(val fetched: Int, val total: Int) : DiscoveryState()
    data class Complete(val stats: NetworkStats) : DiscoveryState()
    data class Failed(val reason: Reason) : DiscoveryState()

    enum class Reason { SIGNED_OUT, NO_FOLLOWS, ERROR }
}

class ExtendedNetworkRepository(
    private val context: Context,
    private val contactRepo: ContactRepository,
    private val muteRepo: MuteRepository,
    private val relayListRepo: RelayListRepository,
    private val relayPool: RelayPool,
    private val subManager: SubscriptionManager,
    private val relayScoreBoard: RelayScoreBoard,
    private var pubkeyHex: String?,
    private val socialGraphDb: SocialGraphDb,
    /** Who's in your network, for everyone (#63). Discovery updates it too. */
    val trustGraph: TrustGraph
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val _discoveryState = MutableStateFlow<DiscoveryState>(DiscoveryState.Idle)
    val discoveryState: StateFlow<DiscoveryState> = _discoveryState

    private val _cachedNetwork = MutableStateFlow<ExtendedNetworkCache?>(null)
    val cachedNetwork: StateFlow<ExtendedNetworkCache?> = _cachedNetwork

    // Temporary storage for kind 3 events received during discovery
    private val pendingFollowLists = java.util.concurrent.ConcurrentHashMap<String, NostrEvent>()
    /** The trust graph's own build, apart from discovery, so neither blocks the other. */
    @Volatile private var trustBuildInProgress = false
    @Volatile private var discoveryInProgress = false


    companion object {
        private const val TAG = "ExtendedNetworkRepo"
        private const val THRESHOLD = 10
        private const val FOLLOW_LIST_TIMEOUT_MS = 5_000L
        private const val RELAY_LIST_CHUNK_SIZE = 500
        private const val RELAY_LIST_TIMEOUT_MS = 8_000L
        private const val MAX_EXTENDED_RELAYS = 100
        private const val MAX_AUTHORS_PER_RELAY = 300
        private const val STALE_HOURS = 24
        private const val STALE_DRIFT_THRESHOLD = 0.10

        private fun prefsName(pubkeyHex: String?): String =
            if (pubkeyHex != null) "satori_extended_network_$pubkeyHex" else "satori_extended_network"
    }

    private var prefs: SharedPreferences =
        context.getSharedPreferences(prefsName(pubkeyHex), Context.MODE_PRIVATE)

    init {
        loadFromPrefs()
    }

    fun resetDiscoveryState() {
        if (!discoveryInProgress) {
            _discoveryState.value = DiscoveryState.Idle
        }
    }

    fun isNetworkReady(): Boolean {
        val cache = _cachedNetwork.value ?: return false
        return !isCacheStale(cache)
    }

    fun isCacheStale(cache: ExtendedNetworkCache): Boolean {
        val ageHours = (System.currentTimeMillis() / 1000 - cache.computedAtEpoch) / 3600
        if (ageHours >= STALE_HOURS) return true

        val currentFollows = contactRepo.getFollowList().map { it.pubkey }.toSet()
        if (currentFollows.isEmpty()) return false

        val cachedFollows = cache.firstDegreePubkeys
        val symmetric = (currentFollows - cachedFollows).size + (cachedFollows - currentFollows).size
        val driftRatio = symmetric.toDouble() / cachedFollows.size.coerceAtLeast(1)
        return driftRatio > STALE_DRIFT_THRESHOLD
    }

    suspend fun discoverNetwork() {
        if (discoveryInProgress) return
        discoveryInProgress = true
        try {
            val myPubkey = pubkeyHex ?: run {
                _discoveryState.value = DiscoveryState.Failed(DiscoveryState.Reason.SIGNED_OUT)
                return
            }

            val firstDegree = contactRepo.getFollowList().map { it.pubkey }
            if (firstDegree.isEmpty()) {
                _discoveryState.value = DiscoveryState.Failed(DiscoveryState.Reason.NO_FOLLOWS)
                return
            }

            val firstDegreeSet = firstDegree.toSet()
            pendingFollowLists.clear()

            // Step 1: Fetch kind 3 events for all follows.
            _discoveryState.value = DiscoveryState.FetchingFollowLists(0, firstDegree.size)
            pendingFollowLists.putAll(fetchFollowLists(firstDegree, "extnet-k3", FetchPace.WATCHED) { fetched ->
                _discoveryState.value = DiscoveryState.FetchingFollowLists(fetched, firstDegree.size)
            })

            Log.d(TAG, "Fetched ${pendingFollowLists.size} follow lists from ${firstDegree.size} follows")
            saveTrustGraph(myPubkey, firstDegreeSet, pendingFollowLists)

            // Step 2: Parse follow lists, count 2nd-degree appearances, collect relay hints.
            // Write followedBy pairs to SQLite in batches to avoid OOM.
            val followCount = firstDegree.size
            _discoveryState.value = DiscoveryState.BuildingGraph(0, followCount)
            socialGraphDb.clearAll()
            val relayHints = mutableMapOf<String, MutableSet<String>>()
            var totalDbRows = 0
            val secondDegreeCount = withContext(Dispatchers.Default) {
                val counts = mutableMapOf<String, Int>()
                val batch = mutableListOf<Pair<String, String>>()
                var processed = 0
                for ((_, event) in pendingFollowLists) {
                    val entries = Nip02.parseFollowList(event)
                    for (entry in entries) {
                        val pk = entry.pubkey
                        // Always record followedBy (including for own pubkey)
                        // so the social graph shows followers-in-network on all profiles.
                        batch.add(pk to event.pubkey)

                        if (pk != myPubkey && pk !in firstDegreeSet) {
                            counts[pk] = (counts[pk] ?: 0) + 1
                            val hint = entry.relayHint?.let { normalizeRelayUrl(it) }
                            if (hint != null) {
                                relayHints.getOrPut(pk) { mutableSetOf() }.add(hint)
                            }
                        }
                    }
                    processed++
                    if (batch.size >= 5000) {
                        totalDbRows += batch.size
                        socialGraphDb.insertBatch(batch)
                        batch.clear()
                        _discoveryState.value = DiscoveryState.BuildingGraph(processed, followCount)
                    }
                }
                if (batch.isNotEmpty()) {
                    totalDbRows += batch.size
                    socialGraphDb.insertBatch(batch)
                }
                counts
            }
            _discoveryState.value = DiscoveryState.BuildingGraph(followCount, followCount)

            _discoveryState.value = DiscoveryState.ComputingNetwork(secondDegreeCount.size)
            Log.d(TAG, "Social graph: inserted $totalDbRows followedBy rows, ${secondDegreeCount.size} unique 2nd-degree follows")

            // Step 3: Filter to qualified (threshold) and exclude muted
            val qualified = withContext(Dispatchers.Default) {
                secondDegreeCount
                    .filter { it.value >= THRESHOLD }
                    .filter { !muteRepo.isBlocked(it.key) }
                    .keys
            }

            _discoveryState.value = DiscoveryState.Filtering(qualified.size)
            Log.d(TAG, "Qualified ${qualified.size} pubkeys (threshold >= $THRESHOLD)")

            if (qualified.isEmpty()) {
                val stats = NetworkStats(
                    firstDegreeCount = firstDegree.size,
                    totalSecondDegree = secondDegreeCount.size,
                    qualifiedCount = 0,
                    relaysCovered = 0
                )
                _discoveryState.value = DiscoveryState.Complete(stats)
                return
            }

            // Step 4: Fetch relay lists for qualified pubkeys missing from cache.
            // Split into chunks of 500, send all to all relays, 3s timeout.
            val missingRelayLists = relayListRepo.getMissingPubkeys(qualified.toList())
            if (missingRelayLists.isNotEmpty()) {
                val rlChunks = missingRelayLists.chunked(RELAY_LIST_CHUNK_SIZE)
                val rlSubIds = mutableListOf<String>()
                _discoveryState.value = DiscoveryState.FetchingRelayLists(0, missingRelayLists.size)

                val rlCoverageTarget = (missingRelayLists.size * 0.7).toInt()
                coroutineScope {
                    // Dedicated collector for relay list events — same bypass as follow lists
                    val rlCollected = java.util.concurrent.atomic.AtomicInteger(0)
                    val collectorJob = launch {
                        relayPool.relayEvents.collect { relayEvent: io.github.letdown2491.satori.relay.RelayEvent ->
                            if (relayEvent.subscriptionId.startsWith("extnet-rl-") && relayEvent.event.kind == 10002) {
                                relayListRepo.updateFromEvent(relayEvent.event)
                                val count = rlCollected.incrementAndGet()
                                _discoveryState.value = DiscoveryState.FetchingRelayLists(
                                    count, missingRelayLists.size
                                )
                            }
                        }
                    }

                    val sentCounts = mutableListOf<Pair<String, Int>>()
                    for ((i, chunk) in rlChunks.withIndex()) {
                        val rlSubId = "extnet-rl-$i"
                        rlSubIds.add(rlSubId)
                        val filter = Filter(kinds = listOf(10002), authors = chunk)
                        val sent = relayPool.sendToTopRelays(ClientMessage.req(rlSubId, filter), maxRelays = 10)
                        sentCounts.add(rlSubId to sent)
                    }

                    val eoseDeferreds = sentCounts.map { (subId, count) ->
                        async { subManager.awaitEoseCount(subId, count, RELAY_LIST_TIMEOUT_MS) }
                    }
                    var rlLastFetched = 0
                    var rlLastChangeTime = System.currentTimeMillis()
                    val rlDeadline = System.currentTimeMillis() + RELAY_LIST_TIMEOUT_MS
                    while (System.currentTimeMillis() < rlDeadline) {
                        val fetched = rlCollected.get()
                        if (fetched != rlLastFetched) {
                            rlLastFetched = fetched
                            rlLastChangeTime = System.currentTimeMillis()
                        }
                        if (fetched >= rlCoverageTarget) {
                            Log.d(TAG, "Relay list coverage target met: $fetched/$rlCoverageTarget")
                            break
                        }
                        if (eoseDeferreds.all { it.isCompleted }) {
                            Log.d(TAG, "All relay list EOSE received, $fetched relay lists collected")
                            break
                        }
                        if (fetched > 0 && System.currentTimeMillis() - rlLastChangeTime > 1_500) {
                            Log.d(TAG, "Relay list fetch stalled at $fetched/${missingRelayLists.size}, proceeding")
                            break
                        }
                        kotlinx.coroutines.delay(200)
                    }
                    eoseDeferreds.forEach { it.cancel() }
                    collectorJob.cancel()
                }
                for (rlSubId in rlSubIds) subManager.closeSubscription(rlSubId)
            }

            // Step 5: Greedy set-cover to find optimal relays for the extended network
            val qualifiedHints: Map<String, Set<String>> = relayHints
                .filterKeys { it in qualified }
                .mapValues { it.value.toSet() }

            val relayUrls = withContext(Dispatchers.Default) {
                computeRelaySetCover(qualified, qualifiedHints)
            }

            val stats = NetworkStats(
                firstDegreeCount = firstDegree.size,
                totalSecondDegree = secondDegreeCount.size,
                qualifiedCount = qualified.size,
                relaysCovered = relayUrls.size
            )

            val cache = ExtendedNetworkCache(
                qualifiedPubkeys = qualified,
                firstDegreePubkeys = firstDegreeSet,
                computedAtEpoch = System.currentTimeMillis() / 1000,
                stats = stats,
                relayUrls = relayUrls,
                relayHints = qualifiedHints
            )

            _cachedNetwork.value = cache
            saveToPrefs(cache)
            pendingFollowLists.clear()

            Log.d(TAG, "Discovery complete: ${stats.qualifiedCount} qualified, ${stats.relaysCovered} relays")
            _discoveryState.value = DiscoveryState.Complete(stats)

        } catch (e: Exception) {
            Log.e(TAG, "Discovery failed", e)
            _discoveryState.value = DiscoveryState.Failed(DiscoveryState.Reason.ERROR)
        } finally {
            discoveryInProgress = false
        }
    }

    /**
     * Builds [trustGraph] in the background when it's missing, a week old, or your follows
     * changed. Fetches only your follows' follow lists, unlike [discoverNetwork], and changes
     * nothing the Extended network feed uses. Discovery updates the graph too.
     */
    suspend fun buildTrustGraphIfDue() {
        val myPubkey = pubkeyHex ?: return
        val follows = contactRepo.getFollowList().map { it.pubkey }
        val nowSecs = System.currentTimeMillis() / 1000
        if (!trustGraph.needsBuilding(follows.toSet(), nowSecs)) return
        if (trustBuildInProgress) return
        trustBuildInProgress = true
        try {
            val lists = if (follows.size > TrustGraph.MAX_FOLLOWS) emptyMap()
            else fetchFollowLists(follows, "trust-k3", FetchPace.BACKGROUND) {}
            // An account switch may have happened while the lists were coming in.
            if (pubkeyHex != myPubkey) return
            saveTrustGraph(myPubkey, follows.toSet(), lists)
            Log.d(TAG, "Trust graph: ${lists.size}/${follows.size} follow lists, ${trustGraph.built?.qualified?.size} in network")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Trust graph build failed", e)
        } finally {
            trustBuildInProgress = false
        }
    }

    private suspend fun saveTrustGraph(me: String, follows: Set<String>, lists: Map<String, NostrEvent>) {
        val built = withContext(Dispatchers.Default) {
            TrustGraph.build(
                me = me,
                follows = follows,
                lists = lists.mapValues { (_, event) ->
                    event.tags.asSequence().filter { it.size >= 2 && it[0] == "p" }.map { it[1] }
                },
                isMuted = { muteRepo.isBlocked(it) },
                nowSecs = System.currentTimeMillis() / 1000
            )
        }
        trustGraph.save(built)
    }

    /**
     * How long a follow-list fetch waits. Follow lists are large, so relays can take half a
     * minute to send a few hundred.
     */
    private enum class FetchPace(
        val timeoutMs: Long,
        /** Stop once this share of the lists has arrived. */
        val enough: Double,
        /** Stop once nothing new came for this long. */
        val quietMs: Long
    ) {
        /** Someone is watching the Extended network's progress: good enough, quickly. */
        WATCHED(FOLLOW_LIST_TIMEOUT_MS, 0.7, 1_500),
        /** The trust graph, built in the background: wait for every relay, since a thin
         *  graph can't tell strangers from anyone. */
        BACKGROUND(45_000, 1.0, 10_000)
    }

    /**
     * Fetches the newest follow list of each of [authors] from the top relays, under [subId].
     * Returns once enough have arrived, every relay has finished, nothing new came for a while,
     * or the time is up, as [pace] says.
     */
    private suspend fun fetchFollowLists(
        authors: List<String>,
        subId: String,
        pace: FetchPace,
        onProgress: (Int) -> Unit
    ): Map<String, NostrEvent> {
        val found = java.util.concurrent.ConcurrentHashMap<String, NostrEvent>()
        // Send a single subscription to top relays instead of per-relay subscriptions.
        // Per-relay routing created 300+ ephemeral connections and 300+ closeOnAllRelays
        // calls that blocked the main thread and caused OOM kills.
        val filters = authors.chunked(200).map { chunk -> Filter(kinds = listOf(3), authors = chunk) }
        val msg = if (filters.size == 1) ClientMessage.req(subId, filters[0])
        else ClientMessage.req(subId, filters)

        // Collect discovery events directly from the relay pool, bypassing the main
        // event processing pipeline. The main pipeline processes events sequentially
        // and gets congested with feed events (kind 1/6), causing discovery events
        // to trickle through slowly. This dedicated collector runs in parallel.
        val coverageTarget = (authors.size * pace.enough).toInt()
        try {
            coroutineScope {
                val collectorJob = launch {
                    relayPool.relayEvents.collect { relayEvent: io.github.letdown2491.satori.relay.RelayEvent ->
                        val event = relayEvent.event
                        if (relayEvent.subscriptionId == subId && event.kind == 3) {
                            // Keep the newest list from each author.
                            found.merge(event.pubkey, event) { old, new ->
                                if (new.created_at > old.created_at) new else old
                            }
                            onProgress(found.size)
                        }
                    }
                }

                val sentCount = relayPool.sendToTopRelays(msg, maxRelays = 15)
                val eoseDeferred = async {
                    subManager.awaitEoseCount(subId, sentCount, pace.timeoutMs)
                }
                var lastFetched = 0
                var lastChangeTime = System.currentTimeMillis()
                val deadline = System.currentTimeMillis() + pace.timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    val fetched = found.size
                    if (fetched != lastFetched) {
                        lastFetched = fetched
                        lastChangeTime = System.currentTimeMillis()
                    }
                    if (fetched >= coverageTarget) {
                        Log.d(TAG, "Follow list coverage target met: $fetched/$coverageTarget")
                        break
                    }
                    if (eoseDeferred.isCompleted) {
                        Log.d(TAG, "All EOSE received, $fetched follow lists collected")
                        break
                    }
                    // Stall detection: nothing new for a while means relays are done
                    if (fetched > 0 && System.currentTimeMillis() - lastChangeTime > pace.quietMs) {
                        Log.d(TAG, "Follow list fetch stalled at $fetched/${authors.size}, proceeding")
                        break
                    }
                    kotlinx.coroutines.delay(200)
                }
                eoseDeferred.cancel()
                collectorJob.cancel()
            }
        } finally {
            subManager.closeSubscription(subId)
        }
        return found
    }

    /**
     * Greedy set-cover: pick relay covering most uncovered qualified pubkeys, repeat.
     * Returns the selected relay URLs in coverage order.
     */
    private fun computeRelaySetCover(
        qualified: Set<String>,
        relayHints: Map<String, Set<String>> = emptyMap()
    ): List<String> {
        val relayToAuthors = mutableMapOf<String, MutableSet<String>>()
        var fromRelayLists = 0
        var fromHints = 0
        var uncoveredInput = 0
        for (pubkey in qualified) {
            val writeRelays = relayListRepo.getWriteRelays(pubkey)
            if (writeRelays != null) {
                fromRelayLists++
                for (url in writeRelays) {
                    relayToAuthors.getOrPut(url) { mutableSetOf() }.add(pubkey)
                }
            } else {
                val hints = relayHints[pubkey]
                if (hints != null && hints.isNotEmpty()) {
                    fromHints++
                    for (url in hints) {
                        relayToAuthors.getOrPut(url) { mutableSetOf() }.add(pubkey)
                    }
                } else {
                    uncoveredInput++
                }
            }
        }
        Log.d(TAG, "Set-cover input: $fromRelayLists from relay lists, $fromHints from hints, $uncoveredInput uncovered")
        if (relayToAuthors.isEmpty()) return emptyList()

        val uncovered = qualified.toMutableSet()
        val selected = mutableListOf<String>()
        val remaining = relayToAuthors.toMutableMap()

        while (uncovered.isNotEmpty() && selected.size < MAX_EXTENDED_RELAYS && remaining.isNotEmpty()) {
            var bestUrl: String? = null
            var bestSize = 0
            for ((url, authors) in remaining) {
                val coverSize = authors.count { it in uncovered }
                if (coverSize > bestSize) {
                    bestUrl = url
                    bestSize = coverSize
                }
            }
            if (bestUrl == null || bestSize == 0) break
            selected.add(bestUrl)
            val covered = remaining.remove(bestUrl)!!.filter { it in uncovered }
            if (covered.size <= MAX_AUTHORS_PER_RELAY) {
                uncovered.removeAll(covered.toSet())
            } else {
                // Only claim up to the cap; leave the rest for other relays
                val claimed = covered.take(MAX_AUTHORS_PER_RELAY).toSet()
                uncovered.removeAll(claimed)
            }
        }

        Log.d(TAG, "Set-cover: ${selected.size} relays cover ${qualified.size - uncovered.size}/${qualified.size} pubkeys")
        return selected
    }

    /**
     * Returns read-only relay configs for the extended network relays.
     * Used by FeedViewModel to expand the persistent pool when extended feed is active.
     */
    fun getRelayConfigs(): List<RelayConfig> {
        val cache = _cachedNetwork.value ?: return emptyList()
        return cache.relayUrls.map { RelayConfig(it, read = true, write = false) }
    }

    /**
     * Returns relay URL → count of qualified pubkeys that write to it.
     */
    fun getCoverageCounts(): Map<String, Int> {
        val cache = _cachedNetwork.value ?: return emptyMap()
        val counts = mutableMapOf<String, Int>()
        for (pubkey in cache.qualifiedPubkeys) {
            val writeRelays = relayListRepo.getWriteRelays(pubkey)
            val urls = writeRelays
                ?: cache.relayHints[pubkey]?.toList()
                ?: continue
            for (url in urls) {
                counts[url] = (counts[url] ?: 0) + 1
            }
        }
        return counts
    }

    private fun normalizeRelayUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (!trimmed.startsWith("wss://", ignoreCase = true) &&
            !trimmed.startsWith("ws://", ignoreCase = true)) return null
        return trimmed.lowercase()
    }

    /**
     * Returns the set of first-degree follows who follow the given pubkey.
     */
    fun getFollowedBy(pubkey: String): Set<String> =
        socialGraphDb.getFollowers(pubkey).toSet()

    fun isInQualifiedNetwork(pubkey: String): Boolean {
        if (pubkey == pubkeyHex) return true
        val cache = _cachedNetwork.value ?: return false
        return pubkey in cache.firstDegreePubkeys || pubkey in cache.qualifiedPubkeys
    }

    fun clear() {
        _cachedNetwork.value = null
        _discoveryState.value = DiscoveryState.Idle
        pendingFollowLists.clear()
    }

    fun reload(pubkeyHex: String?) {
        clear()
        this.pubkeyHex = pubkeyHex
        prefs = context.getSharedPreferences(prefsName(pubkeyHex), Context.MODE_PRIVATE)
        socialGraphDb.reload(pubkeyHex)
        trustGraph.reload(pubkeyHex)
        loadFromPrefs()
    }

    private fun saveToPrefs(cache: ExtendedNetworkCache) {
        try {
            val data = json.encodeToString(cache)
            prefs.edit { putString("cache", data) }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save cache", e)
        }
    }

    private fun loadFromPrefs() {
        try {
            val data = prefs.getString("cache", null) ?: return
            val cache = json.decodeFromString<ExtendedNetworkCache>(data)
            _cachedNetwork.value = cache
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load cache", e)
        }
    }

}
