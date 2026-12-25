package io.github.letdown2491.satori.viewmodel

import androidx.core.content.edit
import android.content.SharedPreferences
import android.util.Log
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.Attestation
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.relay.ConsoleLogType
import io.github.letdown2491.satori.relay.OutboxRouter
import io.github.letdown2491.satori.relay.RelayConfig
import io.github.letdown2491.satori.relay.RelayHealthTracker
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.relay.RelayScoreBoard
import io.github.letdown2491.satori.relay.SubscriptionManager
import io.github.letdown2491.satori.repo.ContactRepository
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.ExtendedNetworkRepository
import io.github.letdown2491.satori.repo.FeedCoverage
import io.github.letdown2491.satori.repo.KeyRepository
import io.github.letdown2491.satori.repo.ListRepository
import io.github.letdown2491.satori.repo.MetadataFetcher
import io.github.letdown2491.satori.repo.NotificationRepository
import io.github.letdown2491.satori.repo.ProfileRepository
import io.github.letdown2491.satori.nostr.Nip57
import io.github.letdown2491.satori.nostr.Nip68
import io.github.letdown2491.satori.nostr.Nip71
import io.github.letdown2491.satori.nostr.Nip69
import io.github.letdown2491.satori.nostr.Nip88
import io.github.letdown2491.satori.nostr.RelaySet
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.uiText
import io.github.letdown2491.satori.util.Foreground
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

enum class FeedContentFilter(val kinds: Set<Int>?) {
    ALL(null),
    /** Quotes are notes too. A repost shows the original post, so only reposted notes appear. */
    NOTES_ONLY(setOf(1, 6)),
    ARTICLES_ONLY(setOf(30023)),
    PHOTOS_ONLY(setOf(Nip68.KIND_PICTURE)),
    VIDEOS_ONLY(setOf(Nip71.KIND_VIDEO_HORIZONTAL, Nip71.KIND_VIDEO_VERTICAL)),
    POLLS_ONLY(setOf(Nip88.KIND_POLL, Nip69.KIND_ZAP_POLL));

    /** Each filter has its own, so posts that arrive after a switch still belong to the right one. */
    val loadSubId: String get() = if (this == ALL) "loadmore" else "loadmore-$name"

    /**
     * The type a swipe goes to: the next one (1), going round from the last to the first, or the
     * previous one (-1). Nothing comes before the first, where that swipe opens the side menu.
     */
    fun neighbor(step: Int): FeedContentFilter? =
        if (step > 0) entries[(ordinal + 1) % entries.size] else entries.getOrNull(ordinal - 1)

    companion object {
        fun fromLoadSubId(subId: String): FeedContentFilter? = entries.find { it.loadSubId == subId }
    }
}

/**
 * Manages feed subscription lifecycle, feed type switching, engagement subscriptions,
 * relay feed status monitoring, and load-more pagination.
 * Extracted from FeedViewModel to reduce its size.
 */
class FeedSubscriptionManager(
    private val relayPool: RelayPool,
    private val outboxRouter: OutboxRouter,
    private val subManager: SubscriptionManager,
    private val eventRepo: EventRepository,
    private val contactRepo: ContactRepository,
    private val listRepo: ListRepository,
    private val notifRepo: NotificationRepository,
    private val extendedNetworkRepo: ExtendedNetworkRepository,
    private val keyRepo: KeyRepository,
    private val healthTracker: RelayHealthTracker,
    private val relayScoreBoard: RelayScoreBoard,
    private val profileRepo: ProfileRepository,
    private val metadataFetcher: MetadataFetcher,
    private val scope: CoroutineScope,
    private val processingContext: CoroutineContext,
    initialPubkeyHex: String?,
    private val prefs: SharedPreferences,
    private val coverageDir: java.io.File,
    /** Returns once every post received so far is saved. */
    private val savePosts: suspend () -> Unit,
    private val foreground: Foreground = Foreground.app
) {
    companion object {
        val FEED_KINDS = listOf(1, 6, 1068, 6969, 30023, 20, 21, 22, Attestation.KIND)
        // How many of a poll's advertised relays to reach past the persistent
        // pool. iOS uses 3 and gets complete tallies; the votes land on the
        // first few relays a poll lists, not the long tail.
        private const val MAX_POLL_RELAY_HINTS = 3
        private const val KEY_LAST_FEED_TYPE = "last_feed_type"
        private const val KEY_LAST_RELAY_URL = "last_relay_url"
        private const val KEY_LAST_RELAY_SET_NAME = "last_relay_set_name"
        private const val KEY_LAST_RELAY_SET_RELAYS = "last_relay_set_relays"
        private const val KEY_LAST_LIST_PUBKEY = "last_list_pubkey"
        private const val KEY_LAST_LIST_DTAG = "last_list_dtag"
        private const val EVERYONE_FEED_LIMIT = 200
        /** Asked for by name, so relays with a lower default send as much as they allow. */
        private const val FEED_PAGE_LIMIT = 500
        /** What came before a long answer, see [FeedPages]. EventRouter treats it like the feed itself. */
        const val BACKFILL_SUB = "feed-backfill"

        /** One per load, so a late answer to the last one isn't taken for an answer to this one. */
        private fun backfillSub(feedSubId: String) = "$BACKFILL_SUB-$feedSubId"
        private const val COVERAGE_SAVE_DELAY_MS = 5_000L

        internal fun feedAuthors(
            user: String?,
            follows: List<String>,
            network: Collection<String>
        ): List<String> = (listOfNotNull(user) + follows + network).distinct()
    }

    /** A new anonymous session follows nobody, so its feed shows posts from everyone. */
    private fun showsEveryone(type: FeedType, follows: List<String>): Boolean =
        keyRepo.identity.isAnonymous && follows.isEmpty() && type != FeedType.LIST

    /** Active account pubkey. Re-keyed on account switch (see [rekeyPubkey]) so
     *  feed/engagement subscriptions use the new account, not the one captured at startup. */
    private var pubkeyHex: String? = initialPubkeyHex

    /** Call after [reset] and before starting subscriptions for the new account. */
    fun rekeyPubkey(newPubkey: String?) {
        pubkeyHex = newPubkey
        coverage = null
    }

    /** How far Home is loaded on each relay. Set when the account's first load starts. */
    private var coverage: FeedCoverage? = null
    private var coverageJob: Job? = null

    /** The anonymous key is never saved, even as part of a file's name. */
    private fun accountCoverage(): FeedCoverage = coverage ?: FeedCoverage(
        pubkeyHex?.takeUnless { keyRepo.identity.isAnonymous }?.let { FeedCoverage.fileFor(coverageDir, it) }
    ).also { coverage = it }

    /** Reads how far Home was loaded, before the first load needs it. */
    suspend fun prepareCoverage() {
        val coverage = accountCoverage()
        withContext(Dispatchers.IO) { coverage.load() }
    }

    /** Call when the posts it stands for aren't there, so the next load asks for them again. */
    fun forgetCoverage() = accountCoverage().clear()

    /** Follows every relay's answers to this load, including the ones slower than Home waits for. */
    private fun followLoad(coverage: FeedCoverage, subId: String): FeedLoad {
        val backfill = backfillSub(subId)
        val load = FeedLoad(
            subId, backfill, coverage, foreground,
            ask = { relay, filters -> relayPool.sendToRelay(relay, ClientMessage.req(backfill, filters)) },
            close = { relay -> relayPool.closeOn(relay, backfill) },
            onProgress = { saveCoverageSoon(coverage) }
        )
        for (sub in listOf(subId, backfill)) relayPool.watch(sub) { relay, event -> load.onEvent(relay, sub, event) }
        coverageJob = scope.launch(processingContext, CoroutineStart.UNDISPATCHED) {
            relayPool.relayEoses.filter { it.complete && (it.subscriptionId == subId || it.subscriptionId == backfill) }
                .collect { load.onAnswered(it.relayUrl, it.subscriptionId) }
        }
        return load
    }

    private var coverageSaveJob: Job? = null
    private var coverageChanged = false

    /** Whether there's something to save. If not, the job is over and the next answer starts another. */
    @Synchronized private fun takeCoverageChange(): Boolean {
        if (!coverageChanged) coverageSaveJob = null
        return coverageChanged.also { coverageChanged = false }
    }

    /** Once for many answers, and only after the posts: the times say that those are here. */
    @Synchronized private fun saveCoverageSoon(coverage: FeedCoverage) {
        coverageChanged = true
        if (coverageSaveJob?.isActive == true) return
        coverageSaveJob = scope.launch(Dispatchers.IO) {
            try {
                while (takeCoverageChange()) {
                    delay(COVERAGE_SAVE_DELAY_MS)
                    // Taken first: an answer that comes while the posts are saved may not be among them.
                    val answers = coverage.copy(System.currentTimeMillis() / 1000)
                    savePosts()
                    coverage.save(answers)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("RLC", "[FeedSub] posts weren't saved, so neither is how far they go", e)
            }
        }
    }

    /**
     * How far back Home goes. Sparse feeds need a wider window to surface enough content, while
     * dense feeds should stay narrow to avoid fetching too much.
     */
    fun homeSince(): Long {
        val followCount = contactRepo.getFollowList().size
        val window = when {
            followCount <= 10  -> 7 * 24 * 3600L
            followCount <= 30  -> 5 * 24 * 3600L
            followCount <= 75  -> 3 * 24 * 3600L
            followCount <= 150 -> 2 * 24 * 3600L
            followCount <= 300 -> 36 * 3600L
            else               -> 24 * 3600L
        }
        return System.currentTimeMillis() / 1000 - window
    }

    init {
        // Relay feed subs bypass RelayPool's seen-event dedup so events already
        // received by the main feed subscription can still appear in relay feeds.
        relayPool.registerDedupBypass("relay-feed-")
        relayPool.registerDedupBypass("relay-loadmore")
    }

    private val _feedType = MutableStateFlow(FeedType.FOLLOWS)
    val feedType: StateFlow<FeedType> = _feedType

    private val _selectedRelay = MutableStateFlow<String?>(null)
    val selectedRelay: StateFlow<String?> = _selectedRelay

    private val _selectedRelaySet = MutableStateFlow<RelaySet?>(null)
    val selectedRelaySet: StateFlow<RelaySet?> = _selectedRelaySet

    private val _feedContentFilter = MutableStateFlow(FeedContentFilter.ALL)
    val feedContentFilter: StateFlow<FeedContentFilter> = _feedContentFilter

    fun setFeedContentFilter(filter: FeedContentFilter) {
        invalidateDisplayedFeed()
        _feedContentFilter.value = filter
        eventRepo.setKindFilter(filter.kinds)
        loadFilteredPosts()
    }

    /**
     * The normal feed only covers recent days, which may have no articles, photos, videos or polls,
     * so this also asks for older ones.
     */
    private fun loadFilteredPosts() {
        val filter = _feedContentFilter.value
        if (filter == FeedContentFilter.ALL || filter == FeedContentFilter.NOTES_ONLY) return
        if (_feedType.value == FeedType.RELAY) return
        loadOlder(before = System.currentTimeMillis() / 1000 + 1)
    }

    private val _relayFeedStatus = MutableStateFlow<RelayFeedStatus>(RelayFeedStatus.Idle)
    val relayFeedStatus: StateFlow<RelayFeedStatus> = _relayFeedStatus

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing

    val _initialLoadDone = MutableStateFlow(false)
    val initialLoadDone: StateFlow<Boolean> = _initialLoadDone

    // Mutable for StartupCoordinator to write loading progress
    val _initLoadingState = MutableStateFlow<InitLoadingState>(InitLoadingState.SearchingProfile)
    val initLoadingState: StateFlow<InitLoadingState> = _initLoadingState

    private val _loadingScreenComplete = MutableStateFlow(false)
    val loadingScreenComplete: StateFlow<Boolean> = _loadingScreenComplete

    private var feedGeneration = 0
    var feedSubId = "feed"
        private set
    private var relayFeedGeneration = 0
    var relayFeedSubId = "relay-feed"
        private set
    val activeEngagementSubIds = java.util.concurrent.CopyOnWriteArrayList<String>()
    private var pollVoteCollectorJob: Job? = null
    private var feedEoseJob: Job? = null
    private var relayFeedEoseJob: Job? = null
    private var relayStatusMonitorJob: Job? = null
    private val _loadingMore = MutableStateFlow(false)
    val loadingMore: StateFlow<Boolean> = _loadingMore
    private var isLoadingMore: Boolean by _loadingMore::value

    // Batched engagement state (Steps 2-4)
    private var engagementGeneration = 0
    private val engagementState = FeedEngagementState()
    private val engagementEoseJobs = mutableMapOf<String, Job>()
    private var globalEngagementSubscribed = false
    private var viewportGeneration = 0L
    private var visibleEventIds = emptySet<String>()
    private var viewportEngagementJob: Job? = null
    private var loadMoreJob: Job? = null
    private var refreshJob: Job? = null
    private var hasRestoredFeedType = false

    // For You supplementary fetches (followed hashtags)

    fun markLoadingComplete() { _loadingScreenComplete.value = true }

    /** Resolve indexer relays: user's search relays (kind 10007) with default fallback. */
    private fun getIndexerRelays(): List<String> {
        val userSearchRelays = keyRepo.identity.accountOnly(keyRepo.getSearchRelays())
        return userSearchRelays.ifEmpty { RelayConfig.DEFAULT_INDEXER_RELAYS }
    }

    /** Blocked + bad relay URLs combined for outbox routing exclusion. */
    private fun getExcludedRelayUrls(): Set<String> =
        relayPool.getExcludedUrls()

    fun applyAuthorFilterForFeedType(type: FeedType) {
        val myPubkey = pubkeyHex
        eventRepo.setAuthorFilter(when (type) {
            FeedType.FOLLOWS -> {
                val follows = contactRepo.getFollowList().map { it.pubkey }.toSet()
                when {
                    // See showsEveryone
                    keyRepo.identity.isAnonymous && follows.isEmpty() -> null
                    myPubkey != null -> follows + myPubkey
                    else -> follows
                }
            }
            FeedType.LIST -> listRepo.selectedList.value?.members
            else -> null  // EXTENDED_FOLLOWS and RELAY show everything
        })
    }

    fun setFeedType(type: FeedType) {
        val prev = _feedType.value
        Log.d("RLC", "[FeedSub] setFeedType $prev → $type feedSize=${eventRepo.feed.value.size}")
        _feedType.value = type
        persistFeedSelection(type)
        invalidateDisplayedFeed()
        applyAuthorFilterForFeedType(type)

        // Tear down the relay feed when leaving that mode
        if (prev == FeedType.RELAY && type != FeedType.RELAY) {
            unsubscribeRelayFeed()
        }

        when (type) {
            FeedType.FOLLOWS, FeedType.EXTENDED_FOLLOWS -> {
                if (prev == FeedType.LIST) {
                    Log.d("RLC", "[FeedSub] switching from $prev to $type — rebuilding feed from cache and resubscribing")
                    eventRepo.resetFeedDisplay()
                    eventRepo.rebuildFeedFromCache(sinceTimestamp = homeSince())
                    resubscribeFeed()
                } else {
                    // Switching from RELAY or between FOLLOWS/EXTENDED — main feed still running
                    Log.d("RLC", "[FeedSub] setFeedType $prev → $type — filter-only switch, no resubscribe needed, feedSize=${eventRepo.feed.value.size}")
                }
                loadFilteredPosts()
            }
            FeedType.RELAY -> {
                // Skip if already in RELAY mode — setSelectedRelay() already triggered
                // subscribeRelayFeed(). Double-subscribing causes a race where the second
                // call finds the ephemeral relay still connecting and fails.
                if (prev == FeedType.RELAY) {
                    Log.d("RLC", "[FeedSub] setFeedType RELAY → RELAY — skipping, already subscribed")
                    return
                }
                eventRepo.clearRelayFeed()
                subscribeRelayFeed()
            }
            FeedType.LIST -> {
                eventRepo.resetFeedDisplay()
                // Lists use a 7-day window, so rebuild cache with matching range
                val listSince = System.currentTimeMillis() / 1000 - 60 * 60 * 24 * 7
                eventRepo.rebuildFeedFromCache(sinceTimestamp = listSince)
                resubscribeFeed()
            }
        }
    }

    fun setSelectedRelay(url: String) {
        _selectedRelaySet.value = null
        _selectedRelay.value = url
        if (_feedType.value == FeedType.RELAY) {
            prefs.edit {
                putString(KEY_LAST_RELAY_URL, url)
                remove(KEY_LAST_RELAY_SET_NAME)
                remove(KEY_LAST_RELAY_SET_RELAYS)
            }
            eventRepo.clearRelayFeed()
            subscribeRelayFeed()
        }
    }

    fun setSelectedRelaySet(relaySet: RelaySet) {
        _selectedRelaySet.value = relaySet
        _selectedRelay.value = null
        if (_feedType.value == FeedType.RELAY) {
            prefs.edit {
                putString(KEY_LAST_RELAY_SET_NAME, relaySet.name)
                putString(KEY_LAST_RELAY_SET_RELAYS, relaySet.relays.joinToString(","))
                remove(KEY_LAST_RELAY_URL)
            }
            eventRepo.clearRelayFeed()
            subscribeRelayFeed()
        }
    }

    fun retryRelayFeed() {
        val url = _selectedRelay.value ?: return
        healthTracker.clearBadRelay(url)
        relayPool.clearCooldown(url)
        eventRepo.clearRelayFeed()
        _relayFeedStatus.value = RelayFeedStatus.Connecting
        subscribeRelayFeed()
    }

    fun subscribeFeed() {
        resubscribeFeed()
        if (_feedType.value == FeedType.RELAY) {
            eventRepo.clearRelayFeed()
            subscribeRelayFeed()
        }
    }

    fun refreshFeed() {
        _isRefreshing.value = true
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(3000)
            _isRefreshing.value = false
        }
    }

    fun resubscribeFeed() {
        Log.d("RLC", "[FeedSub] resubscribeFeed() feedType=${_feedType.value} connectedCount=${relayPool.connectedCount.value}")
        val oldSubId = feedSubId
        feedGeneration++
        feedSubId = "feed-$feedGeneration"
        Log.d("RLC", "[FeedSub] feed generation $feedGeneration: $oldSubId → $feedSubId")
        relayPool.closeOnAllRelays(oldSubId)
        relayPool.closeOnAllRelays(backfillSub(oldSubId))
        invalidateDisplayedFeed()
        eventRepo.countNewNotes = false
        feedEoseJob?.cancel()

        // Each relay is asked for what came since it last answered, at most this window back. That
        // avoids downloading thousands of events on every start without missing what a slow relay
        // didn't send in time, see FeedCoverage. Lists and relay feeds use their own windows.
        val nowSeconds = System.currentTimeMillis() / 1000
        val sinceTimestamp = homeSince()
        coverageJob?.cancel()
        // Times kept by older versions, one for all relays
        pubkeyHex?.let { prefs.edit { remove("latest_follows_feed_ts_$it") } }
        Log.d("RLC", "[FeedSub] resubscribeFeed: since=$sinceTimestamp")
        val indexerRelays = getIndexerRelays()
        val excludedUrls = getExcludedRelayUrls()
        val targetedRelays: Set<String> = when (_feedType.value) {
            FeedType.FOLLOWS, FeedType.EXTENDED_FOLLOWS -> {
                val cache = extendedNetworkRepo.cachedNetwork.value
                val firstDegree = contactRepo.getFollowList().map { it.pubkey }
                val allAuthors = feedAuthors(pubkeyHex, firstDegree, cache?.qualifiedPubkeys.orEmpty())
                if (allAuthors.isEmpty()) {
                    Log.d("RLC", "[FeedSub] resubscribeFeed: no authors, returning")
                    return
                }
                Log.d("RLC", "[FeedSub] resubscribeFeed: ${allAuthors.size} authors, ${indexerRelays.size} indexers, ${excludedUrls.size} excluded")
                val notesFilter = Filter(kinds = FEED_KINDS, since = sinceTimestamp)
                if (showsEveryone(_feedType.value, firstDegree)) {
                    relayPool.sendToReadRelays(
                        ClientMessage.req(feedSubId, notesFilter.copy(limit = EVERYONE_FEED_LIMIT))
                    )
                    relayPool.getReadRelayUrls().toSet()
                } else {
                    val coverage = accountCoverage()
                    coverage.startLoad(feedSubId, nowSeconds)
                    val load = followLoad(coverage, feedSubId)
                    outboxRouter.subscribeByAuthors(
                        feedSubId, allAuthors, notesFilter.copy(limit = FEED_PAGE_LIMIT),
                        indexerRelays = indexerRelays, blockedUrls = excludedUrls,
                        spansFor = { relay, author -> coverage.spans(relay, author, from = sinceTimestamp) },
                        onAsked = load::onAsked
                    )
                }
            }
            FeedType.RELAY -> {
                // RELAY feeds use their own subscribe method and should not reach here
                Log.w("RLC", "[FeedSub] resubscribeFeed() called for ${_feedType.value} type, skipping")
                return
            }
            FeedType.LIST -> {
                relayStatusMonitorJob?.cancel()
                _relayFeedStatus.value = RelayFeedStatus.Idle
                val list = listRepo.selectedList.value ?: return
                val authors = list.members.toList()
                if (authors.isEmpty()) return

                // Lists are small (5-50 authors) so use a 7-day window instead of 24h.
                // Infrequent posters in curated lists would otherwise produce a nearly empty feed.
                val listSince = System.currentTimeMillis() / 1000 - 60 * 60 * 24 * 7

                // Pre-fetch relay lists + profiles for list members before subscribing.
                // Without this, authors not in the follow list have no cached kind 10002,
                // so subscribeByAuthors routes them to fallback (pinned relays only).
                val prefetchSubId = outboxRouter.requestRelayListsAndProfiles(authors, profileRepo, subId = "list-prefetch")
                if (prefetchSubId != null) {
                    // Track in feedEoseJob so repeated resubscribeFeed() calls cancel this.
                    feedEoseJob = scope.launch {
                        // Wait for multiple EOSEs — a single EOSE from a fast empty relay
                        // would make us proceed before relays with actual data respond.
                        val connected = relayPool.connectedCount.value
                        val prefetchTarget = maxOf(2, (connected * 0.2).toInt())
                        Log.d("RLC", "[FeedSub] list prefetch: awaiting $prefetchTarget EOSEs (connected=$connected)")
                        subManager.awaitEoseCount(prefetchSubId, prefetchTarget, timeoutMs = 5000)
                        subManager.closeSubscription(prefetchSubId)
                        Log.d("RLC", "[FeedSub] list relay-list prefetch done, now subscribing feed")
                        val notesFilter = Filter(kinds = FEED_KINDS, since = listSince)
                        val targeted = outboxRouter.subscribeByAuthors(
                            feedSubId, authors, notesFilter,
                            indexerRelays = indexerRelays, blockedUrls = excludedUrls
                        )
                        val feedEoseTarget = maxOf(3, (connected * 0.3).toInt()).coerceIn(1, targeted.size.coerceAtLeast(1))
                        Log.d("RLC", "[FeedSub] LIST awaiting $feedEoseTarget/$connected EOSEs")
                        subManager.awaitEoseCount(feedSubId, feedEoseTarget)
                        Log.d("RLC", "[FeedSub] LIST EOSE received, feed loaded")
                        _initialLoadDone.value = true
                        _initLoadingState.value = InitLoadingState.Done
                        loadFilteredPosts()
                        eventRepo.enableNewNoteCounting()
                        subscribeEngagementForFeed()
                        subscribeNotifEngagement()
                        withContext(processingContext) {
                            metadataFetcher.sweepMissingProfiles()
                        }
                    }
                    return
                }

                val notesFilter = Filter(kinds = FEED_KINDS, since = listSince)
                outboxRouter.subscribeByAuthors(
                    feedSubId, authors, notesFilter,
                    indexerRelays = indexerRelays, blockedUrls = excludedUrls
                )
            }
        }

        // Use connected relay count (not total targeted) for the EOSE threshold.
        // Many pool relays are dead (DNS failures, SSL errors, etc.) and will never
        // send EOSE. Basing the threshold on total targeted relays (e.g. 38/59) makes
        // it unreachable, causing the 15s timeout to fire every time with a sparse feed.
        // Wait for 3 EOSEs or 30% of connected relays, whichever is higher — this is
        // achievable when a few key relays (damus.io, primal.net) are connected.
        val connected = relayPool.connectedCount.value
        Log.d("RLC", "[FeedSub] resubscribeFeed() sent to ${targetedRelays.size} relays (connected=$connected), awaiting EOSE...")
        feedEoseJob = scope.launch {
            val eoseTarget = maxOf(3, (connected * 0.3).toInt()).coerceIn(1, targetedRelays.size.coerceAtLeast(1))
            Log.d("RLC", "[FeedSub] awaiting $eoseTarget/$connected EOSEs for feedSubId=$feedSubId")
            subManager.awaitEoseCount(feedSubId, eoseTarget)
            Log.d("RLC", "[FeedSub] EOSE received, feed loaded")
            _initialLoadDone.value = true
            _initLoadingState.value = InitLoadingState.Done
            onRelayFeedEose()

            eventRepo.enableNewNoteCounting()
            subscribeEngagementForFeed()
            subscribeNotifEngagement()

            withContext(processingContext) {
                metadataFetcher.sweepMissingProfiles()
            }

            restoreSavedFeedType()

            loadFilteredPosts()
        }
    }

    fun loadMore() = loadOlder(before = null)

    /** Loads posts from before [before], or from before the oldest one shown if it's null. */
    private fun loadOlder(before: Long?) {
        if (isLoadingMore) return
        isLoadingMore = true

        val indexerRelays = getIndexerRelays()
        val excludedUrls = getExcludedRelayUrls()
        val kinds = _feedContentFilter.value.kinds?.toList() ?: FEED_KINDS
        val subId = _feedContentFilter.value.loadSubId
        // No new connections for this: the page would be over before they're ready.
        var asked = 1
        when (_feedType.value) {
            FeedType.FOLLOWS, FeedType.EXTENDED_FOLLOWS -> {
                val oldest = before ?: eventRepo.getOldestTimestamp() ?: run { isLoadingMore = false; return }
                val cache = extendedNetworkRepo.cachedNetwork.value
                val firstDegree = contactRepo.getFollowList().map { it.pubkey }
                val allAuthors = feedAuthors(pubkeyHex, firstDegree, cache?.qualifiedPubkeys.orEmpty())
                if (allAuthors.isEmpty()) { isLoadingMore = false; return }
                // Use content-specific kinds when a filter is active
                val templateFilter = Filter(kinds = kinds, until = oldest - 1, limit = 50)
                if (showsEveryone(_feedType.value, firstDegree)) {
                    relayPool.sendToReadRelays(ClientMessage.req(subId, templateFilter))
                    asked = relayPool.getReadRelayUrls().size
                } else outboxRouter.subscribeByAuthors(
                    subId, allAuthors, templateFilter,
                    indexerRelays = indexerRelays, blockedUrls = excludedUrls, maxNew = 0
                ).also { asked = it.size }
            }
            FeedType.RELAY -> {
                val oldest = eventRepo.getOldestRelayFeedTimestamp() ?: run { isLoadingMore = false; return }
                val relaySet = _selectedRelaySet.value
                if (relaySet != null) {
                    val filter = Filter(kinds = FEED_KINDS, until = oldest - 1, limit = 50)
                    val msg = ClientMessage.req("relay-loadmore", filter)
                    asked = relaySet.relays.size
                    for (setUrl in relaySet.relays) {
                        relayPool.sendToRelayOrEphemeral(setUrl, msg, skipBadCheck = true)
                    }
                } else {
                    val url = _selectedRelay.value
                    if (url != null) {
                        val filter = Filter(kinds = FEED_KINDS, until = oldest - 1, limit = 50)
                        relayPool.sendToRelayOrEphemeral(url, ClientMessage.req("relay-loadmore", filter), skipBadCheck = true)
                    } else { isLoadingMore = false; return }
                }
            }
            FeedType.LIST -> {
                val oldest = before ?: eventRepo.getOldestTimestamp() ?: run { isLoadingMore = false; return }
                val list = listRepo.selectedList.value ?: run { isLoadingMore = false; return }
                val authors = list.members.toList()
                if (authors.isEmpty()) { isLoadingMore = false; return }

                // Ensure relay lists are cached before load-more routing
                val prefetchSubId = outboxRouter.requestMissingRelayLists(authors, subId = "list-prefetch-more")
                if (prefetchSubId != null) {
                    loadMoreJob = scope.launch {
                        val connected = relayPool.connectedCount.value
                        val prefetchTarget = maxOf(2, (connected * 0.2).toInt())
                        subManager.awaitEoseCount(prefetchSubId, prefetchTarget, timeoutMs = 5000)
                        subManager.closeSubscription(prefetchSubId)
                        val templateFilter = Filter(kinds = kinds, until = oldest - 1, limit = 50)
                        val targeted = outboxRouter.subscribeByAuthors(
                            subId, authors, templateFilter,
                            indexerRelays = indexerRelays, blockedUrls = excludedUrls, maxNew = 0
                        )
                        val feedBefore = eventRepo.feed.value.toList()
                        subManager.awaitHalf(subId, targeted.size)
                        subManager.closeSubscription(subId)
                        eventRepo.showPostsFromOtherFilters()
                        if (eventRepo.feed.value.size > feedBefore.size) {
                            val existingIds = feedBefore.map { it.id }.toSet()
                            val newEvents = eventRepo.feed.value.filter { it.id !in existingIds }
                            if (newEvents.isNotEmpty()) {
                                subscribeEngagementForEvents(newEvents)
                            }
                        }
                        isLoadingMore = false
                    }
                    return
                }

                val templateFilter = Filter(kinds = kinds, until = oldest - 1, limit = 50)
                outboxRouter.subscribeByAuthors(
                    subId, authors, templateFilter,
                    indexerRelays = indexerRelays, blockedUrls = excludedUrls, maxNew = 0
                ).also { asked = it.size }
            }
        }

        val loadMoreSubId = if (_feedType.value == FeedType.RELAY) "relay-loadmore" else subId
        loadMoreJob = scope.launch {
            val feedBefore = if (_feedType.value == FeedType.RELAY) {
                eventRepo.relayFeed.value.toList()
            } else {
                eventRepo.feed.value.toList()
            }
            val sizeBefore = feedBefore.size
            subManager.awaitHalf(loadMoreSubId, asked)
            subManager.closeSubscription(loadMoreSubId)
            eventRepo.showPostsFromOtherFilters()

            val feedAfter = if (_feedType.value == FeedType.RELAY) {
                eventRepo.relayFeed.value
            } else {
                eventRepo.feed.value
            }
            if (feedAfter.size > sizeBefore) {
                // Only engage the new events — don't reset existing engagement
                val existingIds = feedBefore.map { it.id }.toSet()
                val newEvents = feedAfter.filter { it.id !in existingIds }
                if (newEvents.isNotEmpty()) {
                    subscribeEngagementForEvents(newEvents)
                }
            }

            isLoadingMore = false
        }
    }

    fun pauseEngagement() {
        for (subId in activeEngagementSubIds) relayPool.closeOnAllRelays(subId)
        activeEngagementSubIds.clear()
        engagementState.clear()
        engagementEoseJobs.values.forEach { it.cancel() }
        engagementEoseJobs.clear()
        globalEngagementSubscribed = false
        pollVoteCollectorJob?.cancel()
        pollVoteCollectorJob = null
        viewportEngagementJob?.cancel()
    }

    fun resumeEngagement() {
        if (activeEngagementSubIds.isEmpty()) {
            // After reconnect, re-engage only the initial viewport — the viewport
            // tracker will handle the rest as the user scrolls.
            subscribeEngagementForFeed()
        }
    }

    // -- Isolated relay feed subscription --

    private fun subscribeRelayFeed() {
        invalidateDisplayedFeed()
        val oldSubId = relayFeedSubId
        relayFeedGeneration++
        relayFeedSubId = "relay-feed-$relayFeedGeneration"
        relayPool.closeOnAllRelays(oldSubId)
        relayFeedEoseJob?.cancel()

        // Always request the latest 100 notes per relay — no since timestamp.
        // Using a since timestamp caused empty feeds on switch because RelayPool's
        // seen-event dedup interacts with the shared timestamp state.
        val relaySet = _selectedRelaySet.value
        if (relaySet != null) {
            relayStatusMonitorJob?.cancel()
            _relayFeedStatus.value = RelayFeedStatus.Subscribing
            val filter = Filter(kinds = FEED_KINDS, limit = 100)
            val msg = ClientMessage.req(relayFeedSubId, filter)
            val sentUrls = mutableSetOf<String>()
            for (setUrl in relaySet.relays) {
                val sent = relayPool.sendToRelayOrEphemeral(setUrl, msg, skipBadCheck = true)
                if (sent) sentUrls.add(setUrl)
            }
            if (sentUrls.isEmpty()) {
                _relayFeedStatus.value = RelayFeedStatus.ConnectionFailed(uiText(R.string.relayfeed_err_set))
                return
            }
            relayFeedEoseJob = scope.launch {
                val eoseTarget = maxOf(1, (sentUrls.size * 0.3).toInt()).coerceIn(1, sentUrls.size)
                subManager.awaitEoseCount(relayFeedSubId, eoseTarget)
                onRelayFeedEose()
                subscribeEngagementForFeed()
                withContext(processingContext) {
                    metadataFetcher.sweepMissingProfiles()
                }
            }
        } else {
            val url = _selectedRelay.value ?: return
            startRelayStatusMonitor(url)
            val status = _relayFeedStatus.value
            if (status is RelayFeedStatus.Cooldown || status is RelayFeedStatus.BadRelay) {
                return
            }
            val filter = Filter(kinds = FEED_KINDS, limit = 100)
            val msg = ClientMessage.req(relayFeedSubId, filter)
            val sent = relayPool.sendToRelayOrEphemeral(url, msg, skipBadCheck = true)
            if (!sent) {
                _relayFeedStatus.value = RelayFeedStatus.ConnectionFailed(uiText(R.string.relayfeed_err_relay))
                return
            }
            relayFeedEoseJob = scope.launch {
                subManager.awaitEoseCount(relayFeedSubId, 1)
                onRelayFeedEose()
                subscribeEngagementForFeed()
                withContext(processingContext) {
                    metadataFetcher.sweepMissingProfiles()
                }
            }
        }
    }

    private fun unsubscribeRelayFeed() {
        invalidateDisplayedFeed()
        relayFeedEoseJob?.cancel()
        relayStatusMonitorJob?.cancel()
        relayPool.closeOnAllRelays(relayFeedSubId)
        eventRepo.clearRelayFeed()
        _relayFeedStatus.value = RelayFeedStatus.Idle
    }

    // -- Relay status monitoring --

    private fun startRelayStatusMonitor(url: String) {
        relayStatusMonitorJob?.cancel()

        val cooldownRemaining = relayPool.getRelayCooldownRemaining(url)
        if (cooldownRemaining > 0) {
            _relayFeedStatus.value = RelayFeedStatus.Cooldown(cooldownRemaining)
            relayStatusMonitorJob = scope.launch {
                var remaining = cooldownRemaining
                while (remaining > 0) {
                    _relayFeedStatus.value = RelayFeedStatus.Cooldown(remaining)
                    delay(1000)
                    remaining = relayPool.getRelayCooldownRemaining(url)
                }
                _relayFeedStatus.value = RelayFeedStatus.Idle
                eventRepo.clearRelayFeed()
                subscribeRelayFeed()
            }
            return
        }

        if (relayPool.isResting(url)) {
            _relayFeedStatus.value = RelayFeedStatus.BadRelay(uiText(R.string.relayfeed_bad))
            return
        }

        _relayFeedStatus.value = if (relayPool.isRelayConnected(url)) {
            RelayFeedStatus.Subscribing
        } else {
            RelayFeedStatus.Connecting
        }

        relayStatusMonitorJob = scope.launch {
            launch {
                // Track the current console log size so we only react to NEW entries,
                // not stale CONN_FAILURE entries from previous connection attempts.
                var baselineSize = relayPool.consoleLog.value.size
                relayPool.consoleLog.collectLatest { entries ->
                    if (entries.size <= baselineSize) {
                        baselineSize = entries.size
                        return@collectLatest
                    }
                    // Only check entries added since the monitor started
                    val newEntries = entries.subList(baselineSize, entries.size)
                    val latest = newEntries.lastOrNull { it.relayUrl == url } ?: return@collectLatest
                    val currentStatus = _relayFeedStatus.value
                    if (currentStatus is RelayFeedStatus.Connecting ||
                        currentStatus is RelayFeedStatus.Subscribing) {
                        when (latest.type) {
                            ConsoleLogType.CONN_FAILURE -> {
                                _relayFeedStatus.value = RelayFeedStatus.ConnectionFailed(
                                    UiText.Raw(latest.message)
                                )
                            }
                            ConsoleLogType.NOTICE -> {
                                val msg = latest.message.lowercase()
                                if ("rate" in msg || "throttle" in msg || "slow down" in msg || "too many" in msg) {
                                    _relayFeedStatus.value = RelayFeedStatus.RateLimited
                                }
                            }
                            else -> {}
                        }
                    }
                }
            }

            launch {
                relayPool.connectedCount.collectLatest {
                    val connected = relayPool.isRelayConnected(url)
                    val currentStatus = _relayFeedStatus.value
                    if (connected && currentStatus is RelayFeedStatus.Connecting) {
                        _relayFeedStatus.value = RelayFeedStatus.Subscribing
                    } else if (!connected && (currentStatus is RelayFeedStatus.Streaming ||
                                currentStatus is RelayFeedStatus.Subscribing)) {
                        _relayFeedStatus.value = RelayFeedStatus.Disconnected
                    }
                }
            }

            // Two-phase timeout: connection (10s) then data (15s)
            launch {
                // Phase 1 — Connection timeout
                delay(10_000)
                if (_relayFeedStatus.value is RelayFeedStatus.Connecting) {
                    Log.d("RLC", "[FeedSub] relay feed CONNECTION TIMEOUT for $url — closing sub")
                    _relayFeedStatus.value = RelayFeedStatus.ConnectionFailed(uiText(R.string.wallet_err_timeout))
                    relayPool.closeOnAllRelays(relayFeedSubId)
                    relayPool.disconnectTemporary(url)
                    return@launch
                }
                // Phase 2 — Data timeout (15s after connection phase)
                delay(15_000)
                if (_relayFeedStatus.value is RelayFeedStatus.Subscribing) {
                    Log.d("RLC", "[FeedSub] relay feed DATA TIMEOUT for $url — closing sub")
                    _relayFeedStatus.value = RelayFeedStatus.TimedOut
                    relayPool.closeOnAllRelays(relayFeedSubId)
                    relayPool.disconnectTemporary(url)
                }
            }
        }
    }

    private fun onRelayFeedEose() {
        if (_feedType.value != FeedType.RELAY) return
        val status = _relayFeedStatus.value
        if (status is RelayFeedStatus.Connecting || status is RelayFeedStatus.Subscribing) {
            _relayFeedStatus.value = if (eventRepo.relayFeed.value.isEmpty()) {
                RelayFeedStatus.NoEvents
            } else {
                RelayFeedStatus.Streaming
            }
        }
    }

    /** Mark status as Streaming when events start arriving. Called by EventRouter. */
    fun onRelayFeedEventReceived() {
        if (_feedType.value != FeedType.RELAY) return
        val status = _relayFeedStatus.value
        if (status is RelayFeedStatus.Subscribing || status is RelayFeedStatus.Connecting) {
            _relayFeedStatus.value = RelayFeedStatus.Streaming
        }
    }

    // -- Engagement subscriptions --

    fun subscribeEngagementForFeed() {
        pauseEngagement()

        val feedEvents = if (_feedType.value == FeedType.RELAY) eventRepo.relayFeed.value else eventRepo.feed.value
        if (feedEvents.isEmpty()) return

        // Subscribe global subs (poll votes, DM zaps) for all feed events
        subscribeGlobalEngagement(feedEvents)

        // Resume at the known viewport; use a small initial batch before layout reports keys.
        val range = viewportRange(feedEvents.map { it.id }, visibleEventIds, 5, 10)
        val initialBatch = if (range != null) feedEvents.slice(range) else feedEvents.take(15)
        subscribeEngagementForEvents(initialBatch)
    }

    /**
     * Subscribe engagement for events without a current subscription, even if fetched before.
     * Each batch gets a unique sub ID to avoid cancelling in-progress fetches.
     */
    private fun subscribeEngagementForEvents(events: List<NostrEvent>) {
        val newEvents = events.distinctBy { it.id }.filterNot { engagementState.isSubscribed(it.id) }
        if (newEvents.isEmpty()) return

        engagementGeneration++
        val batchSubId = "engage-${engagementGeneration}"
        Log.d("RLC", "[FeedSub] subscribeEngagementForEvents batch=$batchSubId count=${newEvents.size}")

        val eventsByAuthor = mutableMapOf<String, MutableList<String>>()
        for (event in newEvents) {
            eventsByAuthor.getOrPut(event.pubkey) { mutableListOf() }.add(event.id)
        }
        val safetyNet = relayScoreBoard.getScoredRelays().take(5).map { it.url }
        val relayCount = outboxRouter.subscribeEngagementByAuthors(batchSubId, eventsByAuthor, activeEngagementSubIds, safetyNet)
        engagementState.register(batchSubId, newEvents.map { it.id }.toSet())

        if (relayCount > 0) {
            engagementEoseJobs[batchSubId] = scope.launch {
                val eoseTarget = maxOf(3, (relayCount * 0.3).toInt()).coerceIn(1, relayCount)
                Log.d("RLC", "[FeedSub] awaiting $eoseTarget/$relayCount EOSEs for $batchSubId")
                subManager.awaitEoseCount(batchSubId, eoseTarget, timeoutMs = 8_000)
                engagementEoseJobs.remove(batchSubId)
                Log.d("RLC", "[FeedSub] engagement EOSE received for $batchSubId")
            }
        }
    }

    /**
     * Subscribe global engagement subs that need broad relay coverage:
     * private zap receipts on DM relays and poll vote responses.
     */
    private fun subscribeGlobalEngagement(feedEvents: List<NostrEvent>) {
        globalEngagementSubscribed = true
        // Subscribe for private zap receipts on DM relays
        if (relayPool.hasDmRelays() && pubkeyHex != null) {
            val myEventIds = feedEvents.filter { it.pubkey == pubkeyHex }.map { it.id }
            if (myEventIds.isNotEmpty()) {
                val dmSubId = "engage-zap-dm"
                activeEngagementSubIds.add(dmSubId)
                val zapFilter = Filter(kinds = listOf(9735), eTags = myEventIds)
                relayPool.sendToDmRelays(ClientMessage.req(dmSubId, zapFilter))
            }
        }

        // Subscribe for poll vote responses: cast a wide net since voters
        // publish to their own write relays which could be anywhere.
        val nip88Polls = feedEvents.filter { it.kind == Nip88.KIND_POLL }
        val zapPolls = feedEvents.filter { it.kind == Nip69.KIND_ZAP_POLL }
        val pollEvents = nip88Polls + zapPolls
        Log.d("POLL", "[FeedSub] subscribeEngagement: ${feedEvents.size} feed events, ${nip88Polls.size} NIP-88 polls, ${zapPolls.size} zap polls")
        pollVoteCollectorJob?.cancel()
        if (pollEvents.isNotEmpty()) {
            val safetyNet = relayScoreBoard.getScoredRelays().take(5).map { it.url }
            val sentUrls = relayPool.getReadRelayUrls().toSet() + relayPool.getWriteRelayUrls().toSet()

            // NIP-88 polls: subscribe for kind 1018 responses
            if (nip88Polls.isNotEmpty()) {
                val pollEventIds = nip88Polls.map { it.id }
                Log.d("POLL", "[FeedSub] subscribing poll votes for ${pollEventIds.map { it.take(12) }}")
                val pollSubId = "engage-poll-votes"
                activeEngagementSubIds.add(pollSubId)
                val pollFilters = pollEventIds.chunked(OutboxRouter.MAX_ETAGS_PER_FILTER).map { chunk ->
                    Filter(kinds = listOf(Nip88.KIND_POLL_RESPONSE), eTags = chunk)
                }
                val msg = if (pollFilters.size == 1) ClientMessage.req(pollSubId, pollFilters[0])
                else ClientMessage.req(pollSubId, pollFilters)
                val sentAll = relayPool.sendToAllRelays(msg)
                Log.d("POLL", "[FeedSub] sent poll vote REQ to $sentAll persistent relays")
                for (poll in nip88Polls) {
                    // Cap the fan-out. A poll advertises as many relays as its
                    // author's client cared to list — one in the wild carries 480 —
                    // and every uncapped entry here becomes an ephemeral connection.
                    for (url in Nip88.parsePollRelays(poll).take(MAX_POLL_RELAY_HINTS)) {
                        if (url !in sentUrls) relayPool.sendToRelayOrEphemeral(url, msg)
                    }
                }
                for (url in safetyNet) {
                    if (url !in sentUrls) relayPool.sendToRelayOrEphemeral(url, msg)
                }
            }

            // Zap polls (kind 6969): subscribe for kind 9735 zap receipts
            if (zapPolls.isNotEmpty()) {
                val zapPollIds = zapPolls.map { it.id }
                Log.d("POLL", "[FeedSub] subscribing zap poll receipts for ${zapPollIds.map { it.take(12) }}")
                val zapPollSubId = "engage-zappoll-rcpts"
                activeEngagementSubIds.add(zapPollSubId)
                val zapPollFilters = zapPollIds.chunked(OutboxRouter.MAX_ETAGS_PER_FILTER).map { chunk ->
                    Filter(kinds = listOf(9735), eTags = chunk)
                }
                val zapPollMsg = if (zapPollFilters.size == 1) ClientMessage.req(zapPollSubId, zapPollFilters[0])
                else ClientMessage.req(zapPollSubId, zapPollFilters)
                relayPool.sendToAllRelays(zapPollMsg)
                for (poll in zapPolls) {
                    for (url in Nip69.parseZapPollRelays(poll).take(MAX_POLL_RELAY_HINTS)) {
                        if (url !in sentUrls) relayPool.sendToRelayOrEphemeral(url, zapPollMsg)
                    }
                }
            }

            // Dedicated fast collector for poll votes — the main EventRouter
            // SharedFlow can drop events during startup burst due to buffer pressure.
            // This collector does minimal work (just addEvent) so it keeps up.
            pollVoteCollectorJob = scope.launch {
                relayPool.relayEvents.collect { (event, _, subscriptionId) ->
                    if (!subscriptionId.startsWith("engage")) return@collect
                    // NIP-88 poll responses or zap poll receipts
                    if (event.kind == Nip88.KIND_POLL_RESPONSE || event.kind == 9735) {
                        eventRepo.addEvent(event)
                    }
                }
            }
        }
    }

    /** FeedScreen -> FeedViewModel must forward visible event IDs (not header keys/indices).
     * Re-emit after displayed-feed/filter changes even when the lazy-list positions are unchanged. */
    fun onViewportChanged(visibleEventIds: List<String>) {
        this.visibleEventIds = visibleEventIds.toSet()
        viewportEngagementJob?.cancel()
        val generation = viewportGeneration
        val keys = this.visibleEventIds
        viewportEngagementJob = scope.launch {
            delay(300)
            if (generation != viewportGeneration) return@launch
            val feedEvents = currentFeedEvents()
            val feedIds = feedEvents.map { it.id }
            val range = viewportRange(feedIds, keys, 5, 10)
            val retainedRange = viewportRange(feedIds, keys, 50, 50)
            val nearbyIds = retainedRange?.let { feedIds.slice(it).toSet() }.orEmpty()
            cleanupDistantEngagementSubs(nearbyIds)
            if (range != null) {
                if (!globalEngagementSubscribed) {
                    subscribeGlobalEngagement(feedEvents)
                    subscribeNotifEngagement()
                }
                subscribeEngagementForEvents(feedEvents.slice(range))
            }
        }
    }

    private fun currentFeedEvents(): List<NostrEvent> =
        if (_feedType.value == FeedType.RELAY) {
            eventRepo.relayFeed.value
        } else eventRepo.feed.value

    /** Global poll/DM/notification subscriptions are intentionally not viewport-owned. */
    private fun cleanupDistantEngagementSubs(nearbyIds: Set<String>) {
        for (subId in engagementState.distantSubscriptions(nearbyIds)) {
            relayPool.closeOnAllRelays(subId)
            activeEngagementSubIds.remove(subId)
            engagementEoseJobs.remove(subId)?.cancel()
            engagementState.remove(subId)
        }
    }

    private fun invalidateDisplayedFeed() {
        viewportGeneration++
        visibleEventIds = emptySet()
        pauseEngagement()
        loadMoreJob?.cancel()
        loadMoreJob = null
        isLoadingMore = false
        for (subId in FeedContentFilter.entries.map { it.loadSubId } + listOf("relay-loadmore", "list-prefetch-more")) {
            subManager.closeSubscription(subId)
        }
    }

    fun subscribeNotifEngagement() {
        val eventIds = notifRepo.getAllPostCardEventIds()
        if (eventIds.isEmpty()) return

        // Own events are already cached from the self-notes subscription in
        // subscribeDmsAndNotifications(), so go straight to engagement.
        subscribeNotifEngagementInner(eventIds)
    }

    private fun subscribeNotifEngagementInner(eventIds: List<String>) {
        val eventsByAuthor = mutableMapOf<String, MutableList<String>>()
        for (id in eventIds) {
            val event = eventRepo.getEvent(id)
            val author = event?.pubkey ?: "fallback"
            eventsByAuthor.getOrPut(author) { mutableListOf() }.add(id)
        }
        val safetyNet = relayScoreBoard.getScoredRelays().take(5).map { it.url }
        val since = notifRepo.getLatestNotifTimestamp()
            ?.let { Foreground.app.catchUpSince(it) - 5 * 60 }
        outboxRouter.subscribeEngagementByAuthors("engage-notif", eventsByAuthor, activeEngagementSubIds, safetyNet, since)

        val zapSubId = "engage-notif-zap"
        activeEngagementSubIds.add(zapSubId)
        val zapFilters = eventIds.chunked(OutboxRouter.MAX_ETAGS_PER_FILTER).map { chunk ->
            Filter(kinds = listOf(9735), eTags = chunk, since = since)
        }
        val zapMsg = if (zapFilters.size == 1) ClientMessage.req(zapSubId, zapFilters[0])
        else ClientMessage.req(zapSubId, zapFilters)
        relayPool.sendToReadRelays(zapMsg)

        // Also fetch private zap receipts from DM relays
        if (relayPool.hasDmRelays()) {
            val dmZapSubId = "engage-notif-zap-dm"
            activeEngagementSubIds.add(dmZapSubId)
            val dmZapMsg = if (zapFilters.size == 1) ClientMessage.req(dmZapSubId, zapFilters[0])
            else ClientMessage.req(dmZapSubId, zapFilters)
            relayPool.sendToDmRelays(dmZapMsg)
        }
    }

    /** Forgets how far Home was loaded, with everything else the account had saved. */
    fun deleteCoverage() {
        pubkeyHex?.let { FeedCoverage.fileFor(coverageDir, it).delete() }
    }

    /** Reset state for account switch. */
    fun reset() {
        feedEoseJob?.cancel()
        feedEoseJob = null
        coverageJob?.cancel()
        refreshJob?.cancel()
        refreshJob = null
        feedGeneration++
        relayFeedGeneration++
        unsubscribeRelayFeed()
        relayFeedEoseJob = null
        relayStatusMonitorJob = null
        viewportEngagementJob?.cancel()
        viewportEngagementJob = null
        viewportGeneration++
        pauseEngagement()
        relayPool.closeOnAllRelays(feedSubId)
        subManager.closeSubscription("list-prefetch")
        engagementState.clear()
        _feedType.value = FeedType.FOLLOWS
        _feedContentFilter.value = FeedContentFilter.ALL
        eventRepo.setKindFilter(null)
        eventRepo.setAuthorFilter(null)
        eventRepo.countNewNotes = false
        listRepo.selectList(null)
        _isRefreshing.value = false
        _loadingScreenComplete.value = false
        _initialLoadDone.value = false
        _initLoadingState.value = InitLoadingState.SearchingProfile
        _selectedRelay.value = null
        _selectedRelaySet.value = null
        isLoadingMore = false
        hasRestoredFeedType = false
        prefs.edit {
            remove(KEY_LAST_FEED_TYPE)
            remove(KEY_LAST_RELAY_URL)
            remove(KEY_LAST_RELAY_SET_NAME)
            remove(KEY_LAST_RELAY_SET_RELAYS)
            remove(KEY_LAST_LIST_PUBKEY)
            remove(KEY_LAST_LIST_DTAG)
        }
    }

    private fun persistFeedSelection(type: FeedType) {
        if (keyRepo.identity.isAnonymous) return
        prefs.edit {
            putString(KEY_LAST_FEED_TYPE, type.name)
            when (type) {
                FeedType.RELAY -> {
                    val set = _selectedRelaySet.value
                    if (set != null) {
                        putString(KEY_LAST_RELAY_SET_NAME, set.name)
                        putString(KEY_LAST_RELAY_SET_RELAYS, set.relays.joinToString(","))
                        remove(KEY_LAST_RELAY_URL)
                    } else {
                        val url = _selectedRelay.value
                        if (url != null) putString(KEY_LAST_RELAY_URL, url)
                        remove(KEY_LAST_RELAY_SET_NAME).remove(KEY_LAST_RELAY_SET_RELAYS)
                    }
                }
                FeedType.LIST -> {
                    val list = listRepo.selectedList.value
                    if (list != null) {
                        putString(KEY_LAST_LIST_PUBKEY, list.pubkey)
                        putString(KEY_LAST_LIST_DTAG, list.dTag)
                    }
                }
                else -> {}
            }
        }
    }

    private fun restoreSavedFeedType() {
        if (hasRestoredFeedType) return
        hasRestoredFeedType = true

        val savedName = prefs.getString(KEY_LAST_FEED_TYPE, null) ?: return
        val savedType = try { FeedType.valueOf(savedName) } catch (_: Exception) { return }
        if (savedType == _feedType.value) return

        Log.d("RLC", "[FeedSub] restoring saved feed type: $savedType")
        when (savedType) {
            FeedType.FOLLOWS, FeedType.EXTENDED_FOLLOWS -> setFeedType(savedType)
            FeedType.RELAY -> {
                val relaySetName = prefs.getString(KEY_LAST_RELAY_SET_NAME, null)
                val relaySetRelays = prefs.getString(KEY_LAST_RELAY_SET_RELAYS, null)
                if (relaySetName != null && relaySetRelays != null) {
                    val urls = relaySetRelays.split(",").filter { it.isNotBlank() }.toSet()
                    if (urls.isNotEmpty()) {
                        val set = RelaySet(pubkeyHex ?: "", dTag = "", name = relaySetName, relays = urls, createdAt = 0)
                        _selectedRelaySet.value = set
                        setFeedType(FeedType.RELAY)
                        return
                    }
                }
                val url = prefs.getString(KEY_LAST_RELAY_URL, null)
                if (url != null) {
                    _selectedRelay.value = url
                    setFeedType(FeedType.RELAY)
                }
            }
            FeedType.LIST -> {
                val pubkey = prefs.getString(KEY_LAST_LIST_PUBKEY, null) ?: return
                val dTag = prefs.getString(KEY_LAST_LIST_DTAG, null) ?: return
                val list = listRepo.getList(pubkey, dTag)
                if (list != null) {
                    listRepo.selectList(list)
                    setFeedType(FeedType.LIST)
                }
            }
        }
    }
}
