package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.repo.ReplyRules
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.ConversationGatherer
import io.github.letdown2491.satori.nostr.ConversationScope
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.Nip09
import io.github.letdown2491.satori.nostr.Nip10
import io.github.letdown2491.satori.nostr.Nip22
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.relay.OutboxRouter
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.relay.SubscriptionManager
import io.github.letdown2491.satori.repo.ContactRepository
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.MetadataFetcher
import io.github.letdown2491.satori.repo.MuteRepository
import io.github.letdown2491.satori.repo.RelayHintStore
import io.github.letdown2491.satori.repo.RelayListRepository
import io.github.letdown2491.satori.repo.SafetyPreferences
import io.github.letdown2491.satori.repo.SpamSignals
import io.github.letdown2491.satori.viewmodel.thread.ThreadFlattener
import io.github.letdown2491.satori.viewmodel.thread.foldedReplies
import io.github.letdown2491.satori.viewmodel.thread.ThreadItem
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ThreadViewModel : ViewModel() {
    private val _rootEvent = MutableStateFlow<NostrEvent?>(null)
    val rootEvent: StateFlow<NostrEvent?> = _rootEvent

    private val _flatThread = MutableStateFlow<List<ThreadItem>>(emptyList())
    val flatThread: StateFlow<List<ThreadItem>> = _flatThread

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading

    private val _scrollToIndex = MutableStateFlow(-1)
    val scrollToIndex: StateFlow<Int> = _scrollToIndex

    private val _spamThread = MutableStateFlow<List<Pair<NostrEvent, Int>>>(emptyList())
    val spamThread: StateFlow<List<Pair<NostrEvent, Int>>> = _spamThread

    private val _spamExpanded = MutableStateFlow(false)
    val spamExpanded: StateFlow<Boolean> = _spamExpanded

    private val threadEvents = mutableMapOf<String, NostrEvent>()
    /** What belongs under the post; its address is known once the post is (#75). */
    private var gatherer = ConversationGatherer(ConversationScope(null, null))
    private var rootId: String = ""
    private var scrollTargetId: String? = null
    /**
     * The note this thread was opened on (the tapped note), before re-rooting.
     * `rootId` resolves to the conversation root, so this is the only handle on
     * "the note they came for": the default reply parent for the sticky bar.
     */
    private var seedEventId: String? = null
    /** Anchors whose depth-capped subtree the user expanded inline. */
    private val expandedIds = mutableSetOf<String>()
    /** Folded replies from outside your network that were tapped open (#63). */
    private val openedFolds = mutableSetOf<String>()
    private var muteRepo: MuteRepository? = null
    private val activeMetadataSubs = mutableListOf<String>()
    private var relayPoolRef: RelayPool? = null
    private var outboxRouterRef: OutboxRouter? = null
    private var subManagerRef: SubscriptionManager? = null
    private var metadataFetcherRef: MetadataFetcher? = null
    private var topRelayUrls: List<String> = emptyList()
    private var relayListRepoRef: RelayListRepository? = null
    private var relayHintStoreRef: RelayHintStore? = null
    private var currentUserPubkey: String? = null

    // Spam filter
    private var spamSignals: SpamSignals? = null
    private var safetyPrefs: SafetyPreferences? = null
    private var contactRepo: ContactRepository? = null
    private var eventRepoRef: EventRepository? = null

    // Jobs for cleanup
    private var collectorJob: Job? = null
    private var loadJob: Job? = null
    private var rebuildJob: Job? = null
    private var metadataBatchJob: Job? = null
    private var muteObserverJob: Job? = null
    private var foldObserverJob: Job? = null
    private var deletionObserverJob: Job? = null

    // Incremental metadata tracking
    private val metadataSubscribedIds = mutableSetOf<String>()
    private val pendingMetadataIds = mutableSetOf<String>()
    private var metadataBatchIndex = 0

    fun clearScrollTarget() {
        _scrollToIndex.value = -1
        scrollTargetId = null
    }

    fun toggleSpamExpanded() {
        _spamExpanded.value = !_spamExpanded.value
    }

    fun markNotSpam(pubkey: String) {
        safetyPrefs?.addToSpamSafelist(pubkey)
        scheduleRebuild()
    }

    /**
     * Event backing the sticky reply bar's parent — the note the thread was
     * opened on, not the re-rooted conversation root. Null only when the seed
     * event hasn't been fetched yet (cold deep-link); callers fall back to the
     * focal root.
     */
    val composerDefaultParent: NostrEvent?
        get() = threadEvents[seedEventId]

    /** Expand a folded subtree inline. Scroll-position anchoring is handled in the screen. */
    fun expandBranch(anchorId: String) {
        if (expandedIds.add(anchorId)) rebuildTree()
    }

    fun collapseBranch(anchorId: String) {
        if (expandedIds.remove(anchorId)) rebuildTree()
    }

    /** Show a reply from outside your network, and the replies under it. */
    fun openFold(anchorId: String) {
        if (openedFolds.add(anchorId)) rebuildTree()
    }

    fun loadThread(
        eventId: String,
        eventRepo: EventRepository,
        relayPool: RelayPool,
        outboxRouter: OutboxRouter,
        subManager: SubscriptionManager,
        metadataFetcher: MetadataFetcher,
        muteRepo: MuteRepository? = null,
        topRelayUrls: List<String> = emptyList(),
        relayListRepo: RelayListRepository? = null,
        relayHintStore: RelayHintStore? = null,
        safetyPrefs: SafetyPreferences? = null,
        contactRepo: ContactRepository? = null,
        spamSignals: SpamSignals? = null
    ) {
        seedEventId = eventId
        this.spamSignals = spamSignals
        this.muteRepo = muteRepo
        this.safetyPrefs = safetyPrefs
        this.contactRepo = contactRepo
        this.eventRepoRef = eventRepo
        // Reactively rebuild thread when blocked users change (e.g. blocking mid-thread)
        muteObserverJob?.cancel()
        muteObserverJob = muteRepo?.let { repo ->
            viewModelScope.launch {
                repo.blockedPubkeys.collect { scheduleRebuild() }
            }
        }
        // Fold again when the setting changes or the trust graph finishes (#63).
        foldObserverJob?.cancel()
        foldObserverJob = eventRepo.foldChanges()?.let { changes ->
            viewModelScope.launch { changes.drop(1).collect { scheduleRebuild() } }
        }
        this.relayPoolRef = relayPool
        this.outboxRouterRef = outboxRouter
        this.subManagerRef = subManager
        this.metadataFetcherRef = metadataFetcher
        this.topRelayUrls = topRelayUrls
        this.relayListRepoRef = relayListRepo
        this.relayHintStoreRef = relayHintStore
        this.currentUserPubkey = eventRepo.currentUserPubkey

        // Resolve root from cached event (we clicked on it, so it's in cache)
        val cached = eventRepo.getEvent(eventId)
        if (cached != null) {
            // An addressable event's `e` tags are references, not a thread: an attestation
            // opens as its own root, not as its subject's thread (#81).
            // A nested comment names the post by its uppercase E; its lowercase e is its parent (#75).
            val resolvedRoot = if (cached.kind in 30000..39999) eventId
                else ConversationScope.rootIdOf(cached) ?: eventId
            rootId = resolvedRoot
            scrollTargetId = if (resolvedRoot != eventId) eventId else null
            threadEvents[cached.id] = cached

            if (resolvedRoot != eventId) {
                val cachedRoot = eventRepo.getEvent(resolvedRoot)
                if (cachedRoot != null) {
                    _rootEvent.value = cachedRoot
                    threadEvents[cachedRoot.id] = cachedRoot
                }
            } else {
                _rootEvent.value = cached
            }
        } else {
            rootId = eventId
        }

        // Seed from cache: BFS walks nested replies (getCachedThreadEvents already filters deletions)
        val cachedEvents = eventRepo.getCachedThreadEvents(rootId)
        for (event in cachedEvents) {
            threadEvents[event.id] = event
            if (event.id == rootId) _rootEvent.value = event
        }
        gatherer = ConversationGatherer(
            _rootEvent.value?.takeIf { it.id == rootId }?.let { ConversationScope.of(it) } ?: ConversationScope(rootId, null)
        )
        threadEvents.keys.forEach(gatherer::markKnown)
        rebuildTree()
        if (cachedEvents.size > 1) {
            _isLoading.value = false
        }

        // Prune thread state when any event is removed (e.g. NIP-09 deletion processed by EventRepository
        // via the feed sub, thread-reactions sub, or anywhere else).
        deletionObserverJob?.cancel()
        deletionObserverJob = viewModelScope.launch {
            eventRepo.removedEvents.collect { removedId ->
                if (threadEvents.remove(removedId) != null) {
                    synchronized(pendingMetadataIds) { pendingMetadataIds.remove(removedId) }
                    metadataSubscribedIds.remove(removedId)
                    if (removedId == rootId) _rootEvent.value = null
                    scheduleRebuild()
                }
            }
        }

        // Direct RelayPool collection — no dependency on FeedViewModel
        collectorJob = viewModelScope.launch {
            relayPool.relayEvents.collect { (event, relayUrl, subscriptionId) ->
                if (subscriptionId != "thread-root" && subscriptionId != "thread-replies" && subscriptionId != "thread-walk") return@collect

                // Route kind 5 deletions through EventRepository so they mark the target deleted
                // and fire removedEvents; the observer above will prune threadEvents.
                if (event.kind == 5) {
                    eventRepo.addEvent(event)
                    return@collect
                }

                // Admit NIP-22 comments (kind 1111). Clients increasingly reply with
                // comments rather than kind 1, so a kind-1-only gate shows those
                // threads as empty — every reply on some notes is a 1111.
                if (event.kind != 1 && event.kind != Nip22.KIND_COMMENT) return@collect

                // Silently drop events the user has already deleted on some other client/session.
                if (eventRepo.deletedEventsRepo?.isDeleted(event.id) == true) return@collect

                eventRepo.cacheEvent(event)
                eventRepo.addEventRelay(event.id, relayUrl)

                if (Nip10.isStandaloneQuote(event)) return@collect

                if (event.id == rootId) {
                    val isNew = event.id !in threadEvents
                    threadEvents[event.id] = event
                    _rootEvent.value = event
                    gatherer.scope = ConversationScope.of(event)
                    if (isNew) scheduleRebuild()
                    return@collect
                }
                // It belongs if it names the post, or answers a reply that does (#75). One whose
                // parent hasn't arrived waits for it. Some relays ignore the filters, so this is
                // checked here.
                admit(event)
            }
        }

        // Also collect thread reactions/engagement + deletions for replies
        viewModelScope.launch {
            relayPool.relayEvents.collect { (event, _, subscriptionId) ->
                if (!subscriptionId.startsWith("thread-reactions")) return@collect
                when (event.kind) {
                    5, 7, 6, 1018 -> eventRepo.addEvent(event)
                    9735 -> {
                        eventRepo.addEvent(event)
                        val zapperPubkey = eventRepo.resolveZapSender(event).first
                        if (zapperPubkey != null && eventRepo.getProfileData(zapperPubkey) == null) {
                            metadataFetcher.addToPendingProfiles(zapperPubkey)
                        }
                    }
                }
            }
        }

        // Two-phase loading with outbox routing
        loadJob = viewModelScope.launch {
            // Phase 1: Fetch root if not cached
            val needsFetchRoot = _rootEvent.value == null || _rootEvent.value?.id != rootId
            if (needsFetchRoot) {
                relayPool.sendToAll(ClientMessage.req("thread-root", Filter(ids = listOf(rootId))))
                subManager.awaitEoseWithTimeout("thread-root", 5_000)
            }

            // Phase 2: now we (hopefully) have the root, so use outbox routing for replies.
            // By root (#75): lowercase #e for notes and top-level comments, uppercase #E for
            // comments however deep, and #A and #a by address for a post that can be edited.
            // Separate filters, since one object would AND the conditions.
            val rootEvent = _rootEvent.value
            val conversation = rootEvent?.let { ConversationScope.of(it) } ?: ConversationScope(rootId, null)
            gatherer.scope = conversation
            sendThreadReq("thread-replies", conversation.filters(), rootEvent?.pubkey)
            subManager.awaitEoseWithTimeout("thread-replies", 5_000)
            _isLoading.value = false

            // By parent (#75): apps that leave the uppercase tags out are found through the reply
            // they answer. Walk down from what's known, a level a round.
            walkReplies(rootEvent?.pubkey)

            // Baseline metadata subscription for all events known at this point
            subscribeThreadMetadata(relayPool, eventRepo, subManager)

            // Start incremental metadata batching for late arrivals
            startMetadataBatching(relayPool)
        }
    }

    /**
     * Adds [event] if it belongs to the conversation: it names the post, or answers a reply
     * already here. Then adds the replies that were waiting for it, however deep.
     */
    private fun admit(event: NostrEvent) {
        val joined = gatherer.offer(event)
        if (joined.isEmpty()) return
        for (e in joined) {
            threadEvents[e.id] = e
            if (eventRepoRef?.getProfileData(e.pubkey) == null) metadataFetcherRef?.addToPendingProfiles(e.pubkey)
            synchronized(pendingMetadataIds) { pendingMetadataIds.add(e.id) }
        }
        scheduleRebuild()
    }

    /** Sends [filters] as [subId] to the post author's read relays (or all) and the top relays. */
    private fun sendThreadReq(subId: String, filters: List<Filter>, authorPubkey: String?) {
        val relayPool = relayPoolRef ?: return
        val outboxRouter = outboxRouterRef ?: return
        if (authorPubkey != null) {
            outboxRouter.subscribeToUserReadRelays(subId, authorPubkey, filters)
        } else {
            relayPool.sendToAll(ClientMessage.req(subId, filters))
        }
        for (url in topRelayUrls) {
            relayPool.sendToRelayOrEphemeral(url, ClientMessage.req(subId, filters))
        }
    }

    /**
     * Asks for the answers to every reply not asked about yet, a level a round, until nothing new
     * comes back, [ConversationScope.MAX_ROUNDS] rounds, or [MAX_THREAD_EVENTS] events.
     */
    private suspend fun walkReplies(authorPubkey: String?) {
        val subManager = subManagerRef ?: return
        val asked = hashSetOf(rootId)
        repeat(ConversationScope.MAX_ROUNDS) {
            if (threadEvents.size >= MAX_THREAD_EVENTS) return
            val frontier = threadEvents.keys.filter { it !in asked }
            if (frontier.isEmpty()) return
            asked += frontier
            sendThreadReq("thread-walk", ConversationScope.answersTo(frontier), authorPubkey)
            subManager.awaitEoseWithTimeout("thread-walk", 4_000)
        }
    }

    /**
     * Debounced tree rebuild — cancels any pending rebuild and waits 100ms.
     * 50 rapid events = 1 rebuild instead of 50.
     */
    private fun scheduleRebuild() {
        rebuildJob?.cancel()
        rebuildJob = viewModelScope.launch {
            delay(100)
            rebuildTree()
        }
    }

    /**
     * Get the best relay URLs for a pubkey: NIP-65 read relays, falling back to relay hints.
     */
    private fun getAuthorRelays(pubkey: String): List<String> {
        val nip65 = relayListRepoRef?.getReadRelays(pubkey)
        if (!nip65.isNullOrEmpty()) return nip65
        val hints = relayHintStoreRef?.getHints(pubkey)
        if (!hints.isNullOrEmpty()) return hints.toList()
        return emptyList()
    }

    /**
     * Send a subscription to author relays + top scored relays.
     */
    private fun sendToEngagementRelays(
        relayPool: RelayPool, subId: String, filter: Filter, authorPubkey: String?
    ) {
        val msg = ClientMessage.req(subId, filter)
        val sent = mutableSetOf<String>()
        if (authorPubkey != null) {
            for (url in getAuthorRelays(authorPubkey)) {
                if (relayPool.sendToRelayOrEphemeral(url, msg)) sent.add(url)
            }
        }
        for (url in topRelayUrls) {
            if (url !in sent) relayPool.sendToRelayOrEphemeral(url, msg)
        }
    }

    private suspend fun subscribeThreadMetadata(
        relayPool: RelayPool,
        eventRepo: EventRepository,
        subManager: SubscriptionManager
    ) {
        for (subId in activeMetadataSubs) relayPool.closeOnAllRelays(subId)
        activeMetadataSubs.clear()

        val eventIds = threadEvents.keys.toList()
        if (eventIds.isEmpty()) return

        for (event in threadEvents.values) {
            if (event.id == rootId) continue
            val parentId = Nip10.getReplyTarget(event) ?: rootId
            eventRepo.addReplyCount(parentId, event.id, event)
        }

        // Track these as already subscribed
        metadataSubscribedIds.addAll(eventIds)

        val rootAuthorPubkey = _rootEvent.value?.pubkey

        // Phase 1: Root note engagement (high priority) — await EOSE for reliable counts
        val rootSubId = "thread-reactions"
        activeMetadataSubs.add(rootSubId)
        // Include kind 5 so reply deletions (which reference the reply id, not the root) also arrive here.
        val rootFilter = Filter(kinds = listOf(5, 7, 6, 1018, 9735), eTags = listOf(rootId))
        sendToEngagementRelays(relayPool, rootSubId, rootFilter, rootAuthorPubkey)
        subManager.awaitEoseWithTimeout(rootSubId, 3_500)

        // Phase 2: Reply engagement (lower priority) — fire-and-forget
        val replyIds = eventIds.filter { it != rootId }
        if (replyIds.isNotEmpty()) {
            replyIds.chunked(50).forEachIndexed { index, batch ->
                val subId = "thread-reactions-${index + 1}"
                activeMetadataSubs.add(subId)
                val filter = Filter(kinds = listOf(5, 7, 6, 1018, 9735), eTags = batch)
                sendToEngagementRelays(relayPool, subId, filter, rootAuthorPubkey)
            }
        }
    }

    /**
     * Batch pending metadata IDs every 500ms into new subscriptions.
     * Late-arriving events get their engagement data fetched incrementally.
     */
    private fun startMetadataBatching(relayPool: RelayPool) {
        metadataBatchJob = viewModelScope.launch {
            while (true) {
                delay(500)
                val batch = synchronized(pendingMetadataIds) {
                    val newIds = pendingMetadataIds.filter { it !in metadataSubscribedIds }
                    pendingMetadataIds.clear()
                    if (newIds.isEmpty()) null
                    else {
                        metadataSubscribedIds.addAll(newIds)
                        newIds.toList()
                    }
                } ?: continue
                metadataBatchIndex++
                val subId = "thread-reactions-b$metadataBatchIndex"
                activeMetadataSubs.add(subId)
                val filter = Filter(kinds = listOf(5, 7, 6, 1018, 9735), eTags = batch)
                sendToEngagementRelays(relayPool, subId, filter, _rootEvent.value?.pubkey)
            }
        }
    }

    override fun onCleared() {
        collectorJob?.cancel()
        loadJob?.cancel()
        rebuildJob?.cancel()
        metadataBatchJob?.cancel()
        muteObserverJob?.cancel()
        foldObserverJob?.cancel()
        deletionObserverJob?.cancel()
        relayPoolRef?.let { pool ->
            pool.closeOnAllRelays("thread-root")
            pool.closeOnAllRelays("thread-replies")
            pool.closeOnAllRelays("thread-walk")
            for (subId in activeMetadataSubs) pool.closeOnAllRelays(subId)
        }
        activeMetadataSubs.clear()
    }

    /** Built when needed, because the repositories are set after construction. */
    private fun replyRules() = ReplyRules(spamSignals)

    private fun rebuildTree() {
        val parentToChildren = mutableMapOf<String, MutableList<NostrEvent>>()
        val replyRules = replyRules()
        val spamEvents = mutableListOf<NostrEvent>()

        val deletedRepo = eventRepoRef?.deletedEventsRepo
        for (event in threadEvents.values) {
            if (event.id == rootId) continue
            if (deletedRepo?.isDeleted(event.id) == true) continue
            if (muteRepo?.isBlocked(event.pubkey) == true) continue
            if (Nip10.isStandaloneQuote(event)) continue

            // The same rule the reply counts under posts use.
            if (replyRules.likelySpam(event)) {
                spamEvents.add(event)
                continue
            }

            var parentId = ConversationScope.parentOf(event) ?: rootId
            if (parentId != rootId && parentId !in threadEvents) {
                parentId = rootId
            }
            parentToChildren.getOrPut(parentId) { mutableListOf() }.add(event)
        }

        spamEvents.sortBy { it.created_at }
        _spamThread.value = spamEvents.map { it to 0 }

        // The reply you opened, and what it answers, never fold: you came to read them.
        // Walked on every rebuild, since what it answers may arrive later.
        val path = HashSet<String>()
        var pinned = seedEventId
        while (pinned != null && path.add(pinned)) {
            openedFolds.add(pinned)
            pinned = threadEvents[pinned]?.let { ConversationScope.parentOf(it) }
        }
        val folded = foldedReplies(threadEvents.values, eventRepoRef, openedFolds)
        // Folded replies sink below the others, as on desktop (D114).
        for (children in parentToChildren.values) {
            children.sortWith(compareBy({ it.id in folded }, { it.created_at }))
        }

        val root = threadEvents[rootId]
        val flattened = ThreadFlattener.flatten(
            rootId = rootId,
            rootEvent = root,
            parentToChildren = parentToChildren,
            expandedIds = expandedIds,
            foldedIds = folded,
            scrollTargetId = scrollTargetId,
            // Fan-out ("show more replies") cap lands with its UI toggle in a follow-up.
            maxSiblingsInline = Int.MAX_VALUE
        )
        _flatThread.value = flattened

        val targetId = scrollTargetId
        if (targetId != null) {
            val index = flattened.indexOfFirst { it is ThreadItem.Post && it.event.id == targetId }
            if (index >= 0) {
                _scrollToIndex.value = index
            }
        }
    }
}

/** Replies one thread stops walking for more at, as desktop's MAX_REPLIES (#75). */
private const val MAX_THREAD_EVENTS = 2000
