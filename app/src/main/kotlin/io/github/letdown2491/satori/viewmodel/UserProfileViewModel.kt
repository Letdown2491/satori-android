package io.github.letdown2491.satori.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.letdown2491.satori.nostr.Attestation
import io.github.letdown2491.satori.nostr.Nip18
import io.github.letdown2491.satori.nostr.ClientMessage
import kotlinx.coroutines.flow.update
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.Nip02
import io.github.letdown2491.satori.nostr.Nip09
import io.github.letdown2491.satori.nostr.Nip10
import io.github.letdown2491.satori.nostr.Nip22
import io.github.letdown2491.satori.nostr.Nip51
import io.github.letdown2491.satori.nostr.Nip65
import io.github.letdown2491.satori.nostr.NipA3
import io.github.letdown2491.satori.nostr.SimpleGroupEntry
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.ProfileData
import io.github.letdown2491.satori.relay.OutboxRouter
import io.github.letdown2491.satori.relay.RelayConfig
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.repo.ContactRepository
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.DiscoveryState
import io.github.letdown2491.satori.repo.ExtendedNetworkRepository
import io.github.letdown2491.satori.repo.KeyRepository
import io.github.letdown2491.satori.repo.PaymentTargetRepository
import io.github.letdown2491.satori.repo.Placement
import io.github.letdown2491.satori.repo.RelayHintStore
import io.github.letdown2491.satori.repo.RelayListRepository
import io.github.letdown2491.satori.repo.replaceVersion
import io.github.letdown2491.satori.relay.SubscriptionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class UserProfileViewModel(app: Application) : AndroidViewModel(app) {
    private val keyRepo = KeyRepository(app)

    private val _profile = MutableStateFlow<ProfileData?>(null)
    val profile: StateFlow<ProfileData?> = _profile


    private val _rootNotes = MutableStateFlow<List<NostrEvent>>(emptyList())
    val rootNotes: StateFlow<List<NostrEvent>> = _rootNotes

    private val _replies = MutableStateFlow<List<NostrEvent>>(emptyList())
    val replies: StateFlow<List<NostrEvent>> = _replies

    // Track which root notes are reposts: inner event id -> reposter pubkey
    private val _repostAuthors = mutableMapOf<String, String>()
    val repostAuthors: Map<String, String> get() = _repostAuthors

    // Track each profile repost event so NIP-09 can remove the correct embedded note.
    // Where a post sorts when not by its own time: a repost's time, or the first
    // version's time for an edited article (#74).
    private val _repostSortTime = mutableMapOf<String, Long>()
    private val _repostEventIdsByTarget = mutableMapOf<String, MutableSet<String>>()
    private val _repostEventTargets = mutableMapOf<String, String>()
    private val _repostEventTimes = mutableMapOf<String, MutableMap<String, Long>>()
    private val _deletedRepostEventIds = mutableSetOf<String>()

    private val _followList = MutableStateFlow<List<Nip02.FollowEntry>>(emptyList())
    val followList: StateFlow<List<Nip02.FollowEntry>> = _followList

    private val _relayList = MutableStateFlow<List<RelayConfig>>(emptyList())
    val relayList: StateFlow<List<RelayConfig>> = _relayList

    private val _paymentTargets = MutableStateFlow<List<NipA3.PaymentTarget>>(emptyList())
    val paymentTargets: StateFlow<List<NipA3.PaymentTarget>> = _paymentTargets

    private val _pinnedNoteIds = MutableStateFlow<Set<String>>(emptySet())
    val pinnedNoteIds: StateFlow<Set<String>> = _pinnedNoteIds

    private val _relayHints = MutableStateFlow<Set<String>>(emptySet())
    val relayHints: StateFlow<Set<String>> = _relayHints

    private val _followedBy = MutableStateFlow<List<String>>(emptyList())
    val followedBy: StateFlow<List<String>> = _followedBy

    private val _followProfileVersion = MutableStateFlow(0)
    val followProfileVersion: StateFlow<Int> = _followProfileVersion

    private val _followers = MutableStateFlow<List<Nip02.FollowEntry>>(emptyList())
    val followers: StateFlow<List<Nip02.FollowEntry>> = _followers

    private val _followersLoading = MutableStateFlow(false)
    val followersLoading: StateFlow<Boolean> = _followersLoading

    private val _galleryPosts = MutableStateFlow<List<NostrEvent>>(emptyList())
    val galleryPosts: StateFlow<List<NostrEvent>> = _galleryPosts

    private val _groups = MutableStateFlow<List<SimpleGroupEntry>>(emptyList())
    val groups: StateFlow<List<SimpleGroupEntry>> = _groups

    private val _groupsLoading = MutableStateFlow(false)
    val groupsLoading: StateFlow<Boolean> = _groupsLoading

    /**
     * Attestations about this person (#81, desktop D171): person attestations naming them and
     * attestations of the notes this profile has loaded, newest first, one version each.
     */
    private val _attestations = MutableStateFlow<List<NostrEvent>>(emptyList())
    val attestations: StateFlow<List<NostrEvent>> = _attestations
    private var attestedNotes: Set<String> = emptySet()
    /** Every attestation seen for this profile, before versions are settled ([addAttestations]). */
    private val seenAttestations = LinkedHashMap<String, NostrEvent>()

    private var targetPubkey: String = ""
    private var eventRepoRef: EventRepository? = null
    private var relayPoolRef: RelayPool? = null
    private var outboxRouterRef: OutboxRouter? = null
    private var subManagerRef: SubscriptionManager? = null
    private var relayHintStoreRef: RelayHintStore? = null
    private var paymentTargetRepoRef: PaymentTargetRepository? = null
    private val activeEngagementSubIds = mutableListOf<String>()
    private val activeFollowProfileSubIds = mutableListOf<String>()
    private var topRelayUrls: List<String> = emptyList()

    private var extendedNetworkRepoRef: ExtendedNetworkRepository? = null
    private var isLoadingMoreNotes = false
    private var isLoadingMoreReplies = false
    private var profileFollowersGen = 0
    private var profileFollowersJob: Job? = null
    // Track oldest event timestamps from the target user (kind 1/6) for pagination.
    // rootNotes contains repost inner events with different authors/timestamps,
    // so we track the user's own event timestamps separately.
    private var oldestNoteTimestamp: Long = Long.MAX_VALUE
    private var oldestReplyTimestamp: Long = Long.MAX_VALUE
    private var latestProfileTimestamp: Long = 0
    private var latestFollowListTimestamp: Long = 0
    private var latestRelayListTimestamp: Long = 0

    companion object {
        private val SUB_IDS = setOf("userprofile", "userposts", "usergallery", "userfollows", "userrelays", "userpins", "usergroups", "userpaytargets", "followprofiles")

        const val FOLLOWERS_SUB_PREFIX = "profile-followers-"
        private const val ATTEST_SUB = "user-attest"
        /** Newer versions of the attestations found, by author and `d`. */
        private const val ATTEST_VERSIONS_SUB = "user-attest-v"
        /** The notes whose attestations a profile asks for: the ones it shows first. */
        private const val ATTESTED_NOTES_CAP = 50
        private val FOLLOWERS_RELAYS = listOf("wss://nos.lol", "wss://relay.primal.net")
        private const val FOLLOWERS_PER_RELAY = 50
    }

    fun loadProfile(
        pubkey: String,
        eventRepo: EventRepository,
        contactRepo: ContactRepository,
        relayPool: RelayPool,
        outboxRouter: OutboxRouter? = null,
        relayListRepo: RelayListRepository? = null,
        subManager: SubscriptionManager? = null,
        topRelayUrls: List<String> = emptyList(),
        relayHintStore: RelayHintStore? = null,
        extendedNetworkRepo: ExtendedNetworkRepository? = null,
        paymentTargetRepo: PaymentTargetRepository? = null
    ) {
        targetPubkey = pubkey
        _repostAuthors.clear()
        _repostSortTime.clear()
        _repostEventIdsByTarget.clear()
        _repostEventTargets.clear()
        _repostEventTimes.clear()
        _deletedRepostEventIds.clear()
        eventRepoRef = eventRepo
        relayPoolRef = relayPool
        outboxRouterRef = outboxRouter
        subManagerRef = subManager
        relayHintStoreRef = relayHintStore
        this.topRelayUrls = topRelayUrls
        oldestNoteTimestamp = Long.MAX_VALUE
        oldestReplyTimestamp = Long.MAX_VALUE
        latestProfileTimestamp = 0
        latestFollowListTimestamp = 0
        latestRelayListTimestamp = 0
        profileFollowersJob?.cancel()
        profileFollowersJob = null
        _followers.value = emptyList()
        _followersLoading.value = false
        _galleryPosts.value = emptyList()
        _groups.value = emptyList()
        _groupsLoading.value = false
        _profile.value = eventRepo.getProfileData(pubkey)
        paymentTargetRepoRef = paymentTargetRepo
        _paymentTargets.value = paymentTargetRepo?.getTargets(pubkey) ?: emptyList()
        _relayHints.value = relayHintStore?.getHints(pubkey) ?: emptySet()
        extendedNetworkRepoRef = extendedNetworkRepo
        _followedBy.value = extendedNetworkRepo?.getFollowedBy(pubkey)?.toList() ?: emptyList()
        Log.d("UserProfileVM", "loadProfile: followedBy=${_followedBy.value.size} for $pubkey, discoveryState=${extendedNetworkRepo?.discoveryState?.value}")

        // If social graph is still being computed, re-query when discovery completes
        if (_followedBy.value.isEmpty() && extendedNetworkRepo != null) {
            viewModelScope.launch {
                extendedNetworkRepo.discoveryState.first { it is DiscoveryState.Complete || it is DiscoveryState.Failed }
                val result = extendedNetworkRepo.getFollowedBy(pubkey).toList()
                Log.d("UserProfileVM", "Discovery finished, followedBy=${result.size} for $pubkey")
                _followedBy.value = result
            }
        }

        // Close any prior subs (e.g. re-subscribe after relay list discovery)
        closeAllSubs(relayPool)

        // Request relay list for this user
        outboxRouter?.requestMissingRelayLists(listOf(pubkey))

        // Request fresh profile, posts, follow list, and relay list
        val profileFilter = Filter(kinds = listOf(0), authors = listOf(pubkey), limit = 1)
        val postsFilter = Filter(kinds = listOf(1, Nip22.KIND_COMMENT, 5, 6, 1068, 6969, 30023, 20, 21, 22, Attestation.KIND), authors = listOf(pubkey), limit = 50)
        // Gallery posts can be old and curated — fetch separately with no since filter, higher limit
        val galleryFilter = Filter(kinds = listOf(20, 21, 22), authors = listOf(pubkey), limit = 100)
        val followFilter = Filter(kinds = listOf(3), authors = listOf(pubkey), limit = 1)
        val relayFilter = Filter(kinds = listOf(10002), authors = listOf(pubkey), limit = 1)
        val pinFilter = Filter(kinds = listOf(10001), authors = listOf(pubkey), limit = 1)
        val groupsFilter = Filter(kinds = listOf(Nip51.KIND_SIMPLE_GROUPS), authors = listOf(pubkey), limit = 1)
        val payTargetsFilter = Filter(kinds = listOf(NipA3.KIND), authors = listOf(pubkey), limit = 1)

        if (outboxRouter != null) {
            outboxRouter.subscribeToUserWriteRelays("userprofile", pubkey, profileFilter)
            outboxRouter.subscribeToUserWriteRelays("userposts", pubkey, postsFilter)
            outboxRouter.subscribeToUserWriteRelays("usergallery", pubkey, galleryFilter)
            outboxRouter.subscribeToUserWriteRelays("userfollows", pubkey, followFilter)
            outboxRouter.subscribeToUserWriteRelays("userrelays", pubkey, relayFilter)
            outboxRouter.subscribeToUserWriteRelays("userpins", pubkey, pinFilter)
            outboxRouter.subscribeToUserWriteRelays("usergroups", pubkey, groupsFilter)
            outboxRouter.subscribeToUserWriteRelays("userpaytargets", pubkey, payTargetsFilter)
        } else {
            relayPool.sendToAll(ClientMessage.req("userprofile", profileFilter))
            relayPool.sendToAll(ClientMessage.req("userposts", postsFilter))
            relayPool.sendToAll(ClientMessage.req("usergallery", galleryFilter))
            relayPool.sendToAll(ClientMessage.req("userfollows", followFilter))
            relayPool.sendToAll(ClientMessage.req("userrelays", relayFilter))
            relayPool.sendToAll(ClientMessage.req("userpins", pinFilter))
            relayPool.sendToAll(ClientMessage.req("usergroups", groupsFilter))
            relayPool.sendToAll(ClientMessage.req("userpaytargets", payTargetsFilter))
        }
        // Also query top scored relays as safety net
        for (url in topRelayUrls) {
            relayPool.sendToRelayOrEphemeral(url, ClientMessage.req("userposts", postsFilter))
            relayPool.sendToRelayOrEphemeral(url, ClientMessage.req("usergallery", galleryFilter))
            relayPool.sendToRelayOrEphemeral(url, ClientMessage.req("userprofile", profileFilter))
            relayPool.sendToRelayOrEphemeral(url, ClientMessage.req("userfollows", followFilter))
        }
        // Query indexer relays for groups list (kind 10009)
        _groupsLoading.value = true
        for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
            relayPool.sendToRelayOrEphemeral(url, ClientMessage.req("usergroups", groupsFilter))
        }

        // After posts EOSE, subscribe for engagement data
        if (subManager != null) {
            viewModelScope.launch {
                withTimeoutOrNull(15_000) {
                    relayPool.eoseSignals.first { it == "userposts" }
                }
                subscribeEngagementForProfile(relayPool)
                subscribeAttestations(relayPool)
            }
        }

        // Stop groups loading after EOSE or timeout
        viewModelScope.launch {
            withTimeoutOrNull(8_000) {
                relayPool.eoseSignals.first { it == "usergroups" }
            }
            _groupsLoading.value = false
        }

        viewModelScope.launch {
            relayPool.relayEvents.collect { (event, relayUrl, subscriptionId) ->
                // Full follow lists, handled by loadFollowers()
                if (subscriptionId.startsWith(FOLLOWERS_SUB_PREFIX)) return@collect
                // Track relay hints for all events we see
                relayHintStore?.addAuthorRelay(event.pubkey, relayUrl)
                relayHintStore?.extractHintsFromTags(event)
                // Refresh hints for the profile being viewed
                if (event.pubkey == pubkey) {
                    _relayHints.value = relayHintStore?.getHints(pubkey) ?: emptySet()
                }
                // Only process events from our own subscriptions
                if (subscriptionId == ATTEST_SUB || subscriptionId == ATTEST_VERSIONS_SUB) {
                    if (event.kind == Attestation.KIND) addAttestations(listOf(event))
                    return@collect
                }
                if (subscriptionId !in SUB_IDS && !subscriptionId.startsWith("followprofiles") && !subscriptionId.startsWith("user-engage") && subscriptionId != "userposts-more" && subscriptionId != "userreplies-more") return@collect
                if (event.id in _deletedRepostEventIds) return@collect

                // Route engagement events — reactions, zaps, reply counts
                if (subscriptionId.startsWith("user-engage")) {
                    when (event.kind) {
                        7 -> eventRepo.addEvent(event)
                        9735 -> eventRepo.addEvent(event)
                        1, Nip22.KIND_COMMENT -> {
                            val parentId = Nip10.getReplyTarget(event)
                            if (parentId != null) eventRepo.addReplyCount(parentId, event.id, event)
                        }
                    }
                    return@collect
                }

                if (event.kind == 10002 && event.pubkey == pubkey) {
                    relayListRepo?.updateFromEvent(event)
                }
                if (event.kind == NipA3.KIND && event.pubkey == pubkey) {
                    paymentTargetRepoRef?.updateFromEvent(event)
                    _paymentTargets.value =
                        paymentTargetRepoRef?.getTargets(pubkey) ?: NipA3.parse(event)
                }
                if (event.pubkey == pubkey) {
                    when (event.kind) {
                        0 -> {
                            if (event.created_at > latestProfileTimestamp) {
                                latestProfileTimestamp = event.created_at
                                eventRepo.cacheEvent(event)
                                _profile.value = eventRepo.getProfileData(pubkey)
                            }
                        }
                        1, Nip22.KIND_COMMENT -> {
                            eventRepo.cacheEvent(event)
                            if (Nip10.getReplyTarget(event) == null) {
                                if (event.created_at < oldestNoteTimestamp) oldestNoteTimestamp = event.created_at
                                val current = _rootNotes.value.toMutableList()
                                if (current.none { it.id == event.id }) {
                                    current.add(event)
                                    current.sortByDescending { _repostSortTime[it.id] ?: it.created_at }
                                    _rootNotes.value = current
                                }
                            } else {
                                if (event.created_at < oldestReplyTimestamp) oldestReplyTimestamp = event.created_at
                                val current = _replies.value.toMutableList()
                                if (current.none { it.id == event.id }) {
                                    current.add(event)
                                    current.sortByDescending { it.created_at }
                                    _replies.value = current
                                }
                            }
                        }
                        30023, 1068, 6969, Attestation.KIND -> {
                            eventRepo.cacheEvent(event)
                            if (event.created_at < oldestNoteTimestamp) oldestNoteTimestamp = event.created_at
                            val current = _rootNotes.value.toMutableList()
                            if (current.none { it.id == event.id }) {
                                // An edited article takes the old version's place (#74).
                                val place = replaceVersion(current, null, event) { old ->
                                    _repostSortTime[event.id] = _repostSortTime[old.id] ?: old.created_at
                                }
                                when (place) {
                                    Placement.Older -> {}
                                    is Placement.Replace -> _rootNotes.value = current
                                    Placement.Add -> {
                                        current.add(event)
                                        current.sortByDescending { _repostSortTime[it.id] ?: it.created_at }
                                        _rootNotes.value = current
                                    }
                                }
                            }
                        }
                        20, 21, 22 -> {
                            eventRepo.cacheEvent(event)
                            if (event.created_at < oldestNoteTimestamp) oldestNoteTimestamp = event.created_at
                            // Add to gallery posts
                            val gallery = _galleryPosts.value.toMutableList()
                            if (gallery.none { it.id == event.id }) {
                                gallery.add(event)
                                gallery.sortByDescending { it.created_at }
                                _galleryPosts.value = gallery
                            }
                            // Also show in root notes feed
                            val current = _rootNotes.value.toMutableList()
                            if (current.none { it.id == event.id }) {
                                current.add(event)
                                current.sortByDescending { _repostSortTime[it.id] ?: it.created_at }
                                _rootNotes.value = current
                            }
                        }
                        5 -> {
                            // Feed the deletion through the shared repository as well, so
                            // the timeline and repost counters reconcile with this profile.
                            eventRepo.addEvent(event)
                            val currentRoots = _rootNotes.value.toMutableList()
                            val currentReplies = _replies.value.toMutableList()
                            var rootsChanged = false
                            var repliesChanged = false

                            for (deletedId in Nip09.getDeletedEventIds(event)) {
                                _deletedRepostEventIds.add(deletedId)
                                val targetId = _repostEventTargets.remove(deletedId)
                                if (targetId != null) {
                                    val repostIds = _repostEventIdsByTarget[targetId]
                                    repostIds?.remove(deletedId)
                                    _repostEventTimes[targetId]?.remove(deletedId)
                                    if (repostIds.isNullOrEmpty()) {
                                        _repostEventIdsByTarget.remove(targetId)
                                        _repostEventTimes.remove(targetId)
                                        _repostAuthors.remove(targetId)
                                        _repostSortTime.remove(targetId)
                                        val original = currentRoots.firstOrNull { it.id == targetId }
                                            ?: eventRepo.getEvent(targetId)
                                        // If the embedded note was authored by this profile,
                                        // it remains a normal note after its repost is undone.
                                        if (original?.pubkey != pubkey) {
                                            if (currentRoots.removeAll { it.id == targetId }) rootsChanged = true
                                        }
                                    } else {
                                        _repostSortTime[targetId] =
                                            _repostEventTimes[targetId]?.values?.maxOrNull() ?: 0L
                                    }
                                    rootsChanged = true
                                } else {
                                    if (currentRoots.removeAll { it.id == deletedId }) rootsChanged = true
                                    if (currentReplies.removeAll { it.id == deletedId }) repliesChanged = true
                                }
                            }

                            if (rootsChanged) {
                                currentRoots.sortByDescending { _repostSortTime[it.id] ?: it.created_at }
                                _rootNotes.value = currentRoots
                            }
                            if (repliesChanged) _replies.value = currentReplies
                        }
                        6 -> {
                            if (event.id in _deletedRepostEventIds) return@collect
                            // Check the embedded post off the main thread. The result is cached,
                            // so addEvent() doesn't check it again here.
                            val inner = withContext(Dispatchers.Default) { Nip18.embeddedEvent(event) }
                            eventRepo.addEvent(event)
                            if (event.created_at < oldestNoteTimestamp) oldestNoteTimestamp = event.created_at
                            // Show the reposted event in profile's root notes and retain the
                            // wrapper IDs/timestamps so a later kind-5 deletion can undo it.
                            if (inner != null) {
                                eventRepo.cacheEvent(inner)
                                _repostEventTargets[event.id] = inner.id
                                _repostEventIdsByTarget.getOrPut(inner.id) { mutableSetOf() }.add(event.id)
                                val times = _repostEventTimes.getOrPut(inner.id) { mutableMapOf() }
                                times[event.id] = event.created_at
                                _repostAuthors[inner.id] = event.pubkey
                                _repostSortTime[inner.id] = times.values.maxOrNull() ?: event.created_at
                                val current = _rootNotes.value.toMutableList()
                                current.removeAll { it.id == inner.id }
                                current.add(inner)
                                current.sortByDescending { _repostSortTime[it.id] ?: it.created_at }
                                _rootNotes.value = current
                            }
                        }
                        3 -> {
                            if (event.created_at <= latestFollowListTimestamp) return@collect
                            latestFollowListTimestamp = event.created_at
                            val follows = Nip02.parseFollowList(event)
                            _followList.value = follows
                            // Request profiles for followed users we haven't cached
                            val uncached = follows
                                .map { it.pubkey }
                                .filter { eventRepo.getProfileData(it) == null }
                            if (uncached.isNotEmpty()) {
                                // Close any prior follow profile subs
                                for (subId in activeFollowProfileSubIds) relayPool.closeOnAllRelays(subId)
                                activeFollowProfileSubIds.clear()
                                // Chunk into batches to stay within relay filter limits
                                val batches = uncached.chunked(50)
                                batches.forEachIndexed { index, batch ->
                                    val subId = if (index == 0) "followprofiles" else "followprofiles-$index"
                                    activeFollowProfileSubIds.add(subId)
                                    val profileReq = Filter(
                                        kinds = listOf(0),
                                        authors = batch,
                                        limit = batch.size
                                    )
                                    relayPool.sendToAll(
                                        ClientMessage.req(subId, profileReq)
                                    )
                                }
                                // Close all followprofiles subs after EOSE or timeout
                                viewModelScope.launch {
                                    withTimeoutOrNull(15_000) {
                                        relayPool.eoseSignals.first { it == "followprofiles" }
                                    }
                                    for (subId in activeFollowProfileSubIds) {
                                        relayPool.closeOnAllRelays(subId)
                                    }
                                    activeFollowProfileSubIds.clear()
                                }
                            }
                        }
                        10001 -> {
                            _pinnedNoteIds.value = Nip51.parsePinList(event)
                        }
                        10002 -> {
                            if (event.created_at <= latestRelayListTimestamp) return@collect
                            latestRelayListTimestamp = event.created_at
                            _relayList.value = Nip65.parseRelayList(event)
                            // Re-subscribe now that we know the user's write relays
                            outboxRouterRef?.let { router ->
                                // Close old subs before re-subscribing
                                relayPool.closeOnAllRelays("userposts")
                                relayPool.closeOnAllRelays("userprofile")
                                relayPool.closeOnAllRelays("userfollows")
                                router.subscribeToUserWriteRelays("userposts", pubkey, postsFilter)
                                router.subscribeToUserWriteRelays("userprofile", pubkey, profileFilter)
                                router.subscribeToUserWriteRelays("userfollows", pubkey, followFilter)
                            }
                        }
                        Nip51.KIND_SIMPLE_GROUPS -> {
                            val parsed = Nip51.parseSimpleGroups(event)
                            if (parsed.isNotEmpty()) {
                                _groups.value = parsed
                            }
                            _groupsLoading.value = false
                        }
                    }
                } else if (event.kind == 0) {
                    // Profile for a followed user
                    eventRepo.cacheEvent(event)
                    _followProfileVersion.value++
                }
            }
        }
    }

    /**
     * Asks for attestations about this person once their posts are in: `#p` = them, `#a` = their
     * profile (`0:<key>:`, the draft's way to name someone, often without a `p`), and `#e` = their
     * first notes (Attestr writes only `e` or `a`). Asked of your read relays and theirs, the
     * relays a profile already uses, never a provider, so it tells no one more than opening the
     * profile does. What's in memory shows first. Once the relays have answered, it asks for newer
     * versions of what was found by author and `d`: the draft's revocation can name nothing, so
     * it can't be found any other way.
     */
    private fun subscribeAttestations(relayPool: RelayPool) {
        val repo = eventRepoRef ?: return
        val who = targetPubkey
        attestedNotes = _rootNotes.value.asSequence()
            .filter { it.pubkey == who }
            .map { it.id }
            .take(ATTESTED_NOTES_CAP)
            .toSet()
        addAttestations(repo.cachedAttestations())
        val filters = buildList {
            add(Filter(kinds = listOf(Attestation.KIND), pTags = listOf(who), limit = 100))
            add(Filter(kinds = listOf(Attestation.KIND), aTags = listOf("0:$who:"), limit = 100))
            if (attestedNotes.isNotEmpty()) {
                add(Filter(kinds = listOf(Attestation.KIND), eTags = attestedNotes.toList(), limit = 100))
            }
        }
        relayPool.closeOnAllRelays(ATTEST_SUB)
        relayPool.sendToReadRelays(ClientMessage.req(ATTEST_SUB, filters))
        outboxRouterRef?.subscribeToUserReadRelays(ATTEST_SUB, who, filters)
        if (Attestation.useAttestrRelay) {
            relayPool.sendToRelayOrEphemeral(Attestation.ATTESTR_RELAY, ClientMessage.req(ATTEST_SUB, filters))
        }
        viewModelScope.launch {
            withTimeoutOrNull(8_000) { relayPool.eoseSignals.first { it == ATTEST_SUB } }
            val found = _attestations.value
            if (found.isEmpty()) return@launch
            val versions = listOf(
                Filter(
                    kinds = listOf(Attestation.KIND),
                    authors = found.map { it.pubkey }.distinct(),
                    dTags = found.map { Attestation.address(it).second }.distinct(),
                    since = found.minOf { it.created_at },
                    limit = 100
                )
            )
            relayPool.closeOnAllRelays(ATTEST_VERSIONS_SUB)
            relayPool.sendToReadRelays(ClientMessage.req(ATTEST_VERSIONS_SUB, versions))
            outboxRouterRef?.subscribeToUserReadRelays(ATTEST_VERSIONS_SUB, who, versions)
            if (Attestation.useAttestrRelay) {
                relayPool.sendToRelayOrEphemeral(Attestation.ATTESTR_RELAY, ClientMessage.req(ATTEST_VERSIONS_SUB, versions))
            }
        }
    }

    /** Shows the user's own new attestation at once (#81), before any relay echoes it. */
    fun addOwnAttestation(event: NostrEvent) = addAttestations(listOf(event))

    /**
     * Merges [incoming] into the panel: the current version of each attestation about this person
     * (a newer one may name nothing), then only those that may show.
     */
    private fun addAttestations(incoming: List<NostrEvent>) {
        val repo = eventRepoRef ?: return
        val who = targetPubkey
        var changed = false
        for (ev in incoming) {
            if (ev.kind == Attestation.KIND && seenAttestations.put(ev.id, ev) == null) changed = true
        }
        if (!changed) return
        val sorted = seenAttestations.values
            .sortedWith(compareByDescending<NostrEvent> { it.created_at }.thenBy { it.id })
        _attestations.value = Attestation.currentAbout(sorted, who, attestedNotes)
            .filter { repo.isAttestationShown(it) }
    }

    private fun subscribeEngagementForProfile(relayPool: RelayPool) {
        for (subId in activeEngagementSubIds) relayPool.closeOnAllRelays(subId)
        activeEngagementSubIds.clear()

        val eventIds = (_rootNotes.value.map { it.id } +
            _replies.value.map { it.id }).distinct()
        if (eventIds.isEmpty()) return

        // All events belong to targetPubkey — route to their inbox relays
        val router = outboxRouterRef
        if (router != null) {
            val eventsByAuthor = mapOf(targetPubkey to eventIds)
            router.subscribeEngagementByAuthors("user-engage", eventsByAuthor, activeEngagementSubIds)
        } else {
            // Fallback: no router available, use read relays
            eventIds.chunked(50).forEachIndexed { index, batch ->
                val subId = if (index == 0) "user-engage" else "user-engage-$index"
                activeEngagementSubIds.add(subId)
                val filters = listOf(
                    Filter(kinds = listOf(7), eTags = batch),
                    Filter(kinds = listOf(6), eTags = batch),
                    Filter(kinds = listOf(9735), eTags = batch),
                    Filter(kinds = listOf(1, Nip22.KIND_COMMENT), eTags = batch)
                )
                relayPool.sendToReadRelays(ClientMessage.req(subId, filters))
            }
        }
        // Also query top scored relays for engagement
        eventIds.chunked(50).forEachIndexed { index, batch ->
            val subId = "user-engage-top-$index"
            activeEngagementSubIds.add(subId)
            val filters = listOf(
                Filter(kinds = listOf(7), eTags = batch),
                Filter(kinds = listOf(6), eTags = batch),
                Filter(kinds = listOf(9735), eTags = batch),
                Filter(kinds = listOf(1, Nip22.KIND_COMMENT), eTags = batch)
            )
            for (url in topRelayUrls) {
                relayPool.sendToRelayOrEphemeral(url, ClientMessage.req(subId, filters))
            }
        }
    }

    private fun closeAllSubs(relayPool: RelayPool) {
        for (subId in SUB_IDS) {
            relayPool.closeOnAllRelays(subId)
        }
        relayPool.closeOnAllRelays("userposts-more")
        relayPool.closeOnAllRelays("userreplies-more")
        relayPool.closeOnAllRelays(ATTEST_SUB)
        relayPool.closeOnAllRelays(ATTEST_VERSIONS_SUB)
        for (subId in activeFollowProfileSubIds) {
            relayPool.closeOnAllRelays(subId)
        }
        activeFollowProfileSubIds.clear()
        for (subId in activeEngagementSubIds) {
            relayPool.closeOnAllRelays(subId)
        }
        activeEngagementSubIds.clear()
        profileFollowersJob?.cancel()
        profileFollowersJob = null
    }

    override fun onCleared() {
        relayPoolRef?.let { closeAllSubs(it) }
    }

    fun loadMoreNotes() {
        if (isLoadingMoreNotes) return
        isLoadingMoreNotes = true
        if (oldestNoteTimestamp == Long.MAX_VALUE) { isLoadingMoreNotes = false; return }

        val pool = relayPoolRef ?: run { isLoadingMoreNotes = false; return }
        val filter = Filter(kinds = listOf(1, Nip22.KIND_COMMENT, 5, 6, 1068, 6969, 30023, 20, 21, 22, Attestation.KIND), authors = listOf(targetPubkey), until = oldestNoteTimestamp - 1, limit = 50)

        val router = outboxRouterRef
        if (router != null) {
            router.subscribeToUserWriteRelays("userposts-more", targetPubkey, filter)
        } else {
            pool.sendToAll(ClientMessage.req("userposts-more", filter))
        }
        for (url in topRelayUrls) {
            pool.sendToRelayOrEphemeral(url, ClientMessage.req("userposts-more", filter))
        }

        viewModelScope.launch {
            withTimeoutOrNull(10_000) {
                pool.eoseSignals.first { it == "userposts-more" }
            }
            pool.closeOnAllRelays("userposts-more")
            isLoadingMoreNotes = false
        }
    }

    fun loadMoreReplies() {
        if (isLoadingMoreReplies) return
        isLoadingMoreReplies = true
        if (oldestReplyTimestamp == Long.MAX_VALUE) { isLoadingMoreReplies = false; return }

        val pool = relayPoolRef ?: run { isLoadingMoreReplies = false; return }
        val filter = Filter(kinds = listOf(1, Nip22.KIND_COMMENT), authors = listOf(targetPubkey), until = oldestReplyTimestamp - 1, limit = 50)

        val router = outboxRouterRef
        if (router != null) {
            router.subscribeToUserWriteRelays("userreplies-more", targetPubkey, filter)
        } else {
            pool.sendToAll(ClientMessage.req("userreplies-more", filter))
        }
        for (url in topRelayUrls) {
            pool.sendToRelayOrEphemeral(url, ClientMessage.req("userreplies-more", filter))
        }

        viewModelScope.launch {
            withTimeoutOrNull(10_000) {
                pool.eoseSignals.first { it == "userreplies-more" }
            }
            pool.closeOnAllRelays("userreplies-more")
            isLoadingMoreReplies = false
        }
    }

    /**
     * Finds followers from kind 3 follow lists that tag this profile. Each result is the
     * follower's full list, so this only runs when the tab is opened and is capped per
     * relay. The result is a sample, not every follower.
     */
    fun loadFollowers() {
        val pool = relayPoolRef ?: return
        if (profileFollowersJob?.isActive == true || _followers.value.isNotEmpty()) return

        val pubkey = targetPubkey
        val subId = "$FOLLOWERS_SUB_PREFIX${++profileFollowersGen}"
        // Without this, a follow list seen here would be dropped as a duplicate when the
        // follower's own profile asks for it.
        pool.registerDedupBypass(FOLLOWERS_SUB_PREFIX)
        _followersLoading.value = true

        profileFollowersJob = viewModelScope.launch {
            val seenPubkeys = mutableSetOf<String>()
            val profileSubIds = mutableListOf<String>()
            val collectJob = launch {
                pool.relayEvents.collect { (event, _, subscriptionId) ->
                    if (subscriptionId != subId || event.kind != 3 || event.pubkey == pubkey) return@collect
                    if (event.tags.none { it.size >= 2 && it[0] == "p" && it[1] == pubkey }) return@collect
                    if (!seenPubkeys.add(event.pubkey)) return@collect
                    _followers.value = _followers.value + Nip02.FollowEntry(event.pubkey)
                }
            }
            try {
                val req = ClientMessage.req(
                    subId,
                    Filter(kinds = listOf(3), pTags = listOf(pubkey), limit = FOLLOWERS_PER_RELAY)
                )
                val sent = FOLLOWERS_RELAYS.count { pool.sendToRelayOrEphemeral(it, req) }
                val sm = subManagerRef
                if (sm != null) sm.awaitEoseCount(subId, sent)
                else if (sent > 0) withTimeoutOrNull(15_000) { pool.eoseSignals.first { it == subId } }
                _followersLoading.value = false
                collectJob.cancel()
                pool.closeOnAllRelays(subId)

                // "followprofiles" subs refresh the rows as profiles arrive
                val missing = _followers.value.map { it.pubkey }
                    .filter { eventRepoRef?.getProfileData(it) == null }
                missing.chunked(50).forEachIndexed { index, batch ->
                    val profileSubId = "followprofiles-$subId-$index"
                    profileSubIds.add(profileSubId)
                    pool.sendToAll(
                        ClientMessage.req(
                            profileSubId,
                            Filter(kinds = listOf(0), authors = batch, limit = batch.size)
                        )
                    )
                }
                if (profileSubIds.isNotEmpty()) delay(10_000)
            } finally {
                collectJob.cancel()
                pool.closeOnAllRelays(subId)
                for (id in profileSubIds) pool.closeOnAllRelays(id)
            }
        }
    }
}
