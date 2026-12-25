package io.github.letdown2491.satori.viewmodel

import androidx.core.content.edit
import io.github.letdown2491.satori.repo.NoWallet
import io.github.letdown2491.satori.R
import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.letdown2491.satori.nostr.Keys
import io.github.letdown2491.satori.nostr.LocalSigner
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.uiText
import io.github.letdown2491.satori.util.AnonNameGenerator
import io.github.letdown2491.satori.relay.HttpClientFactory
import io.github.letdown2491.satori.relay.OutgoingGuard
import io.github.letdown2491.satori.relay.Relay
import io.github.letdown2491.satori.relay.RelayLifecycleManager
import io.github.letdown2491.satori.relay.OutboxRouter
import io.github.letdown2491.satori.relay.RelayConfig
import io.github.letdown2491.satori.relay.RelayHealthTracker
import io.github.letdown2491.satori.nostr.TagEdits
import io.github.letdown2491.satori.relay.PoolReplaceableEventRelays
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.repo.AccountStorage
import io.github.letdown2491.satori.repo.AlreadyExistsException
import io.github.letdown2491.satori.repo.CurrentRevision
import io.github.letdown2491.satori.repo.EditResult
import io.github.letdown2491.satori.repo.Replacement
import io.github.letdown2491.satori.repo.ReplaceableEventEditor
import io.github.letdown2491.satori.repo.ReplaceableEventSaver
import io.github.letdown2491.satori.repo.RevisionPreferences
import io.github.letdown2491.satori.relay.RelayScoreBoard
import io.github.letdown2491.satori.relay.ScoredRelay
import io.github.letdown2491.satori.relay.SubscriptionManager
import io.github.letdown2491.satori.repo.BlossomRepository
import io.github.letdown2491.satori.repo.BookmarkRepository
import io.github.letdown2491.satori.repo.BookmarkSetRepository
import io.github.letdown2491.satori.repo.ContactRepository
import io.github.letdown2491.satori.repo.DmRepository
import io.github.letdown2491.satori.repo.GroupRepository
import io.github.letdown2491.satori.db.EventPersistence
import io.github.letdown2491.satori.db.SatoriObjectBox
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.ExtendedNetworkRepository
import io.github.letdown2491.satori.repo.SocialGraphDb
import io.github.letdown2491.satori.repo.Nip05Repository
import io.github.letdown2491.satori.repo.KeyRepository
import io.github.letdown2491.satori.repo.InterestRepository
import io.github.letdown2491.satori.repo.ListRepository
import io.github.letdown2491.satori.repo.MetadataFetcher
import io.github.letdown2491.satori.repo.DeletedEventsRepository
import io.github.letdown2491.satori.repo.LiveStreamRepository
import io.github.letdown2491.satori.repo.MuteRepository
import io.github.letdown2491.satori.repo.NotificationRepository
import io.github.letdown2491.satori.repo.PinRepository
import io.github.letdown2491.satori.repo.ProfileRepository
import io.github.letdown2491.satori.repo.NwcRepository
import io.github.letdown2491.satori.repo.PrefsSecretStore
import io.github.letdown2491.satori.repo.ScrupleRepository
import io.github.letdown2491.satori.repo.TorPreferences
import io.github.letdown2491.satori.repo.WalletModeRepository
import io.github.letdown2491.satori.repo.WalletProvider
import io.github.letdown2491.satori.repo.CustomEmojiRepository
import io.github.letdown2491.satori.repo.InterfacePreferences
import io.github.letdown2491.satori.repo.PowPreferences
import io.github.letdown2491.satori.repo.SafetyPreferences
import io.github.letdown2491.satori.repo.ZapPreferences
import io.github.letdown2491.satori.repo.RelayHintStore
import io.github.letdown2491.satori.repo.RelayInfoRepository
import io.github.letdown2491.satori.repo.PaymentTargetRepository
import io.github.letdown2491.satori.repo.RelayListRepository
import io.github.letdown2491.satori.repo.RelaySetRepository
import io.github.letdown2491.satori.repo.ZapSender
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.Nip51
import io.github.letdown2491.satori.nostr.NipA3
import io.github.letdown2491.satori.nostr.RelaySet
import android.content.Context
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.toHex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Home feeds. FOLLOWS is the default. Saved names from older versions that no longer exist,
 * such as FOR_YOU and TRENDING, open the default instead.
 */
enum class FeedType { FOLLOWS, EXTENDED_FOLLOWS, RELAY, LIST }


sealed interface RelayFeedStatus {
    data object Idle : RelayFeedStatus
    data object Connecting : RelayFeedStatus
    data object Subscribing : RelayFeedStatus
    data object Streaming : RelayFeedStatus
    data object NoEvents : RelayFeedStatus
    data object TimedOut : RelayFeedStatus
    data object RateLimited : RelayFeedStatus
    data class BadRelay(val reason: UiText) : RelayFeedStatus
    data class Cooldown(val remainingSeconds: Int) : RelayFeedStatus
    data class ConnectionFailed(val message: UiText) : RelayFeedStatus
    data object Disconnected : RelayFeedStatus
}

sealed class InitLoadingState {
    // Cold-start only (skipped when cached):
    data object SearchingProfile : InitLoadingState()
    data class FoundProfile(val name: String, val picture: String?) : InitLoadingState()
    data class FindingFriends(val found: Int, val total: Int) : InitLoadingState()

    // Common path (both cold and warm):
    data class DiscoveringNetwork(val fetched: Int, val total: Int) : InitLoadingState()
    data class ExpandingRelays(val relayCount: Int) : InitLoadingState()

    // Warm-start path (no progress bar, rotating text):
    data object WarmLoading : InitLoadingState()

    data object Subscribing : InitLoadingState()
    data object Done : InitLoadingState()
}

data class AnonSession(
    val keypair: Keys.Keypair,
    val name: String
)

class FeedViewModel(app: Application) : AndroidViewModel(app) {
    private val accountScope = AccountSessionScope(viewModelScope)
    /** For work that must finish or stop before the account changes. */
    val accountWork: CoroutineScope get() = accountScope
    private val _accountSwitching = MutableStateFlow(false)
    val accountSwitching: StateFlow<Boolean> = _accountSwitching
    private val _accountGeneration = MutableStateFlow(0L)
    val accountGeneration: StateFlow<Long> = _accountGeneration
    // -- Infrastructure --
    // An anonymous session can't continue after a restart because its key is never saved
    val keyRepo = KeyRepository(app).also {
        it.endAnonSession()
        it.deleteSavedAnonSession()
    }
    // Wraps the application context only, so it cannot leak an activity.
    @android.annotation.SuppressLint("StaticFieldLeak")
    private val accountStorage = AccountStorage(app)
    private val pubkeyHex: String? = keyRepo.getPubkeyHex()

    /** True when the account has a local private key (i.e. not a remote/NIP-07 signer).
     *  DIP-03 private zaps require local signing for both ephemeral derivation and
     *  ECDH decryption, so this gates the UI toggle. Read live so account switches
     *  with different signing modes report correctly. */
    val hasLocalKeypair: Boolean get() = keyRepo.identity.keypair != null

    var signer: NostrSigner? = null
        private set

    private val _anonMode = MutableStateFlow<AnonSession?>(null)
    val anonMode: StateFlow<AnonSession?> = _anonMode.asStateFlow()

    fun setSigner(s: NostrSigner) {
        if (_accountSwitching.value) return
        if (s.pubkeyHex != getUserPubkey()) return
        signer = s
        zapSender.signer = s
        registerAuthSigner()
        eventRouter.onSignerAvailable()
    }

    fun clearSigner() {
        signer = null
        zapSender.signer = null
        relayPool.setAuthSigner(null)
    }

    /**
     * Starts an anonymous session with temporary storage. [beforeSwitch] runs once the account's
     * work has stopped. Returns false if a switch is already running.
     */
    fun enterAnonMode(beforeSwitch: suspend () -> Unit): Boolean {
        if (_anonMode.value != null) return false
        return beginSwitch {
            beforeSwitch()
            val session = AnonSession(Keys.generate(), AnonNameGenerator.generate())
            val anonPubkey = session.keypair.pubkey.toHex()
            // From here on, no relay message may name the signed-in account.
            keyRepo.getPubkeyHex()?.let { OutgoingGuard.block(it) }
            try {
                withContext(Dispatchers.IO) {
                    resetForAccountSwitch()
                    accountStorage.startTemporary()
                    startup.reloadForAnonymous(anonPubkey)
                    groupRepo.reload(null)
                    // The real account's relay sign-in approvals don't apply to this session
                    relayPool.rekeyAuthPrefs(
                        accountStorage.getSharedPreferences("relay_auth_prefs_anon", Context.MODE_PRIVATE)
                    )
                }
            } catch (e: Throwable) {
                OutgoingGuard.unblock()
                throw e
            }
            keyRepo.startAnonSession(session.keypair, session.name)
            _anonMode.value = session
            accountScope.start()
            _accountSwitching.value = false
            // Set it here because starting the relays publishes the anonymous profile
            setSigner(LocalSigner(session.keypair.privkey, session.keypair.pubkey))
        }
    }

    /**
     * Ends the anonymous session and goes back to the signed-in account. [afterSwitch] runs once
     * that account is ready.
     */
    fun exitAnonMode(beforeSwitch: suspend () -> Unit, afterSwitch: () -> Unit): Boolean {
        if (_anonMode.value == null) return false
        return beginSwitch {
            beforeSwitch()
            endAnonymousSession()
            accountScope.start()
            _accountSwitching.value = false
            afterSwitch()
        }
    }

    /** Goes back to the account's saved data. Only call this after its work has stopped. */
    private suspend fun endAnonymousSession() {
        val session = _anonMode.value ?: return
        withContext(Dispatchers.IO) {
            resetForAccountSwitch()
            // The anonymous session's relay work has stopped.
            OutgoingGuard.unblock()
            accountStorage.stopTemporary()
            reloadRepositories()
        }
        keyRepo.endAnonSession()
        _anonMode.value = null
        session.keypair.wipe()
    }

    private fun registerAuthSigner() {
        val s = signer ?: return
        relayPool.setAuthSigner { relayUrl, challenge ->
            s.signEvent(
                kind = 22242,
                content = "",
                tags = listOf(
                    listOf("relay", relayUrl),
                    listOf("challenge", challenge)
                )
            )
        }
    }

    val relayPool = RelayPool(
        prefs = app.getSharedPreferences("relay_auth_prefs_$pubkeyHex", android.content.Context.MODE_PRIVATE)
    )
    val healthTracker = RelayHealthTracker(accountStorage, pubkeyHex)
    val profileRepo = ProfileRepository(app)
    val muteRepo = MuteRepository(accountStorage, pubkeyHex)
    val nip05Repo = Nip05Repository()
    val relayHintStore = RelayHintStore(app)
    val deletedEventsRepo = DeletedEventsRepository(accountStorage, pubkeyHex)
    val eventPersistence: EventPersistence? = if (SatoriObjectBox.isInitialized) {
        EventPersistence(pubkeyHex)
    } else null
    val dmPersistence: io.github.letdown2491.satori.db.DmPersistence? = if (SatoriObjectBox.isInitialized) {
        io.github.letdown2491.satori.db.DmPersistence()
    } else null
    val eventRepo = EventRepository(profileRepo, muteRepo, relayHintStore).also {
        it.currentUserPubkey = pubkeyHex
        it.deletedEventsRepo = deletedEventsRepo
        it.eventPersistence = eventPersistence
        it.keyRepo = keyRepo
    }
    val contactRepo = ContactRepository(accountStorage, pubkeyHex).also {
        eventRepo.contactRepo = it
    }
    val listRepo = ListRepository(accountStorage, pubkeyHex)
    val dmRepo = DmRepository(app, pubkeyHex, dmPersistence)
    val groupRepo = GroupRepository(accountStorage, pubkeyHex)
    val liveStreamRepo = LiveStreamRepository()
    val notifRepo = NotificationRepository(accountStorage, pubkeyHex, muteRepo, eventRepo)
    val relayListRepo = RelayListRepository(app)
    val paymentTargetRepo = PaymentTargetRepository(app)
    val bookmarkRepo = BookmarkRepository(accountStorage, pubkeyHex)
    val bookmarkSetRepo = BookmarkSetRepository(accountStorage, pubkeyHex)
    val relaySetRepo = RelaySetRepository(accountStorage, pubkeyHex)
    val pinRepo = PinRepository(accountStorage, pubkeyHex)
    val blossomRepo = BlossomRepository(app, pubkeyHex)
    val interestRepo = InterestRepository(accountStorage, pubkeyHex, deletedEventsRepo)
    val relayInfoRepo = RelayInfoRepository()
    val relayScoreBoard = RelayScoreBoard(accountStorage, relayListRepo, contactRepo, pubkeyHex)
    val outboxRouter = OutboxRouter(relayPool, relayListRepo, relayHintStore, relayScoreBoard)
    val subManager = SubscriptionManager(relayPool)
    val lifecycleManager = RelayLifecycleManager(
        connectivity = { io.github.letdown2491.satori.relay.ConnectivityFlow.observe(app) },
        relayPool = relayPool,
        scope = viewModelScope,
        onReconnected = { force ->
            Log.d("RLC", "[FeedVM] onReconnected(force=$force) feedType=${feedSub.feedType.value} selectedRelay=${feedSub.selectedRelay.value} feedSize=${eventRepo.feed.value.size}")
            feedSub.subscribeFeed()
            val myPubkey = getUserPubkey()
            if (myPubkey != null) startup.subscribeDmsAndNotifications(myPubkey)
            if (force) {
                startup.fetchRelayListsForFollows()
                // After a long pause, NIP-51 lists (bookmarks, hashtag sets, media servers, etc.)
                // may be stale. Re-fetch self-data so they're up to date.
                startup.refreshSelfData()
            }
            onGroupReconnect?.invoke()
        }
    )
    val socialGraphDb = SocialGraphDb(accountStorage, pubkeyHex)
    val extendedNetworkRepo = ExtendedNetworkRepository(
        accountStorage, contactRepo, muteRepo, relayListRepo, relayPool, subManager, relayScoreBoard, pubkeyHex, socialGraphDb,
        io.github.letdown2491.satori.repo.TrustGraph(accountStorage, pubkeyHex)
    )
    val safetyPrefs = SafetyPreferences(app, pubkeyHex)
    val spamSignals = io.github.letdown2491.satori.repo.SpamSignals(
        safetyPrefs, contactRepo,
        ledger = app.getSharedPreferences("satori_repeat_posters", Context.MODE_PRIVATE)
    ) { eventRepo.currentUserPubkey }

    /** Reads people's media servers, so a picture from a dead Blossom server can be found (#82). */
    private val mediaServerLookup: suspend (String) -> List<String> =
        io.github.letdown2491.satori.repo.MediaServerLookup(relayPool, relayListRepo)::serversOf

    init {
        io.github.letdown2491.satori.repo.MediaServers.lookup = mediaServerLookup
        eventRepo.safetyPrefs = safetyPrefs
        eventRepo.extendedNetworkRepo = extendedNetworkRepo
        notifRepo.spamSignals = spamSignals
        notifRepo.safetyPrefs = safetyPrefs
        notifRepo.contactRepo = contactRepo
        notifRepo.extendedNetworkRepo = extendedNetworkRepo
        // Reply counts leave out muted, likely spam and folded replies, by the same rules as
        // threads (#38) and as desktop's counts do (#63).
        val replyRules = io.github.letdown2491.satori.repo.ReplyRules(spamSignals)
        eventRepo.replyVisible = { reply ->
            !muteRepo.isBlocked(reply.pubkey) && !muteRepo.isEventMuted(reply) &&
                !replyRules.likelySpam(reply) && !eventRepo.startsFolded(reply.pubkey)
        }
        viewModelScope.launch {
            kotlinx.coroutines.flow.merge(
                eventRepo.foldChanges() ?: kotlinx.coroutines.flow.emptyFlow(),
                safetyPrefs.spamSafelist, contactRepo.followList
            ).collect {
                eventRepo.invalidateReplyCounts()
                notifRepo.onFoldRulesChanged()
            }
        }
        viewModelScope.launch {
            kotlinx.coroutines.flow.merge(
                muteRepo.blockedPubkeys, muteRepo.mutedWords, muteRepo.mutedThreads,
                safetyPrefs.spamFilterEnabled, safetyPrefs.spamSafelist, contactRepo.followList
            ).collect { eventRepo.invalidateReplyCounts() }
        }
    }
    val customEmojiRepo = CustomEmojiRepository(accountStorage, pubkeyHex)
    val zapPrefs = ZapPreferences(app, pubkeyHex)
    val powPrefs = PowPreferences(app)
    private val processingDispatcher = Dispatchers.Default

    val metadataFetcher = MetadataFetcher(
        relayPool, outboxRouter, subManager, profileRepo, eventRepo,
        accountScope, processingDispatcher
    ).also {
        eventRepo.metadataFetcher = it
        it.quoteRelayProvider = {
            relayScoreBoard.getScoredRelays().take(5).map { sr -> sr.url }
        }
    }

    val interfacePrefs = InterfacePreferences(app).also {
        io.github.letdown2491.satori.nostr.Attestation.useAttestrRelay = it.isAttestrRelayEnabled()
    }
    val nwcRepo = NwcRepository(app, relayPool, pubkeyHex)
    val walletModeRepo = WalletModeRepository(app, pubkeyHex)
    val scrupleRepo = ScrupleRepository(
        folder = { java.io.File(app.filesDir, "scruple/$it") },
        secrets = { PrefsSecretStore.forAccount(app, it) },
        isTorOn = TorPreferences::isEnabled
    ).also { it.reload(pubkeyHex) }

    /** The account's wallet, or [NoWallet] in anonymous mode. */
    val activeWalletProvider: WalletProvider
        get() = if (keyRepo.identity.isAnonymous) NoWallet else nwcRepo

    val zapSender = ZapSender(keyRepo, { activeWalletProvider }, relayPool, relayListRepo, { HttpClientFactory.getLightningClient() }, interfacePrefs)
    val powManager = PowManager(powPrefs, relayPool, outboxRouter, eventRepo, accountScope)

    // -- Manager classes --
    val feedSub: FeedSubscriptionManager = FeedSubscriptionManager(
        relayPool, outboxRouter, subManager, eventRepo, contactRepo, listRepo, notifRepo,
        extendedNetworkRepo, keyRepo, healthTracker, relayScoreBoard, profileRepo,
        metadataFetcher, accountScope, processingDispatcher, pubkeyHex,
        getApplication<Application>().getSharedPreferences("satori_feed", android.content.Context.MODE_PRIVATE),
        getApplication<Application>().filesDir,
        savePosts = { eventPersistence?.flush() }
    )

    val eventRouter: EventRouter = EventRouter(
        relayPool, eventRepo, contactRepo, muteRepo, notifRepo, listRepo, bookmarkRepo,
        bookmarkSetRepo, pinRepo, blossomRepo, customEmojiRepo, relayListRepo, paymentTargetRepo, interestRepo, relaySetRepo,
        relayScoreBoard, relayHintStore, keyRepo, dmRepo, extendedNetworkRepo, groupRepo, liveStreamRepo, metadataFetcher,
        getUserPubkey = { getUserPubkey() },
        getSigner = { signer },
        decryptScope = accountScope,
        getFeedSubId = { feedSub.feedSubId },
        getRelayFeedSubId = { feedSub.relayFeedSubId },
        onRelayFeedEventReceived = { feedSub.onRelayFeedEventReceived() },
        onScrupleZap = { scrupleZaps.onIncoming(it) }
    )

    val replaceableEditor = ReplaceableEventEditor(
        PoolReplaceableEventRelays(relayPool), RevisionPreferences(app)
    )
    val scrupleZaps = ScrupleZaps(
        scrupleRepo, relayPool, outboxRouter, relayListRepo, eventRepo, notifRepo, replaceableEditor,
        getSigner = { signer },
        getUserPubkey = { getUserPubkey() }
    )
    val saver = ReplaceableEventSaver(replaceableEditor, accountScope) { signer }

    val socialActions: SocialActionManager = SocialActionManager(
        relayPool, outboxRouter, eventRepo, contactRepo, muteRepo, notifRepo, dmRepo,
        pinRepo, deletedEventsRepo, { activeWalletProvider }, customEmojiRepo, zapSender, powPrefs, interfacePrefs,
        relayListRepo, accountScope, saver,
        getSigner = { signer },
        getUserPubkey = { getUserPubkey() },
        scrupleZaps = scrupleZaps,
        zapsOffMessage = {
            if (keyRepo.identity.isAnonymous) uiText(R.string.zap_off_anonymous) else null
        }
    )

    val listCrud: ListCrudManager = ListCrudManager(
        relayPool, subManager, eventRepo, listRepo, interestRepo, bookmarkSetRepo, customEmojiRepo,
        metadataFetcher, outboxRouter, accountScope, processingDispatcher, saver,
        getSigner = { signer },
        getUserPubkey = { getUserPubkey() }
    )

    val startup: StartupCoordinator = StartupCoordinator(
        relayPool, outboxRouter, subManager, eventRepo, eventPersistence, contactRepo, muteRepo, notifRepo,
        listRepo, bookmarkRepo, bookmarkSetRepo, relaySetRepo, pinRepo, blossomRepo, deletedEventsRepo, interestRepo, customEmojiRepo,
        relayListRepo, relayScoreBoard, relayHintStore, healthTracker, keyRepo,
        extendedNetworkRepo, metadataFetcher, profileRepo, relayInfoRepo, nip05Repo,
        nwcRepo, scrupleRepo, scrupleZaps, walletModeRepo, dmRepo, liveStreamRepo, zapPrefs, lifecycleManager, eventRouter, feedSub,
        accountScope, processingDispatcher,
        getUserPubkey = { getUserPubkey() },
        registerAuthSigner = { registerAuthSigner() },
        fetchEmojiSets = { listCrud.fetchEmojiSets() },
        getSigner = { signer }
    )

    // -- Exposed state --
    val feed: StateFlow<List<NostrEvent>> = combine(
        feedSub.feedType, eventRepo.feed, eventRepo.relayFeed, accountSwitching
    ) { type, main, relay, switching ->
        if (switching) emptyList()
        else if (type == FeedType.RELAY) relay else main
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val liveNowStreams: StateFlow<List<io.github.letdown2491.satori.repo.LiveStream>> = liveStreamRepo.liveStreams
        .map { streams ->
            streams.values
                .filter { it.chatters.isNotEmpty() }
                .sortedByDescending { it.chatters.size }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val newNoteCount: StateFlow<Int> = eventRepo.newNoteCount

    // -- New notes button visibility --
    private val settingsPrefs = app.getSharedPreferences("satori_settings", Context.MODE_PRIVATE)
    private val _newNotesButtonHidden = MutableStateFlow(
        settingsPrefs.getBoolean("new_notes_button_hidden", false)
    )
    val newNotesButtonHidden: StateFlow<Boolean> = _newNotesButtonHidden

    fun hideNewNotesButton(permanent: Boolean) {
        _newNotesButtonHidden.value = true
        if (permanent) {
            settingsPrefs.edit { putBoolean("new_notes_button_hidden", true) }
        }
    }

    fun showNewNotesButton() {
        _newNotesButtonHidden.value = false
        settingsPrefs.edit { putBoolean("new_notes_button_hidden", false) }
    }

    val initialLoadDone: StateFlow<Boolean> = feedSub.initialLoadDone
    val initLoadingState: StateFlow<InitLoadingState> = feedSub.initLoadingState
    val feedType: StateFlow<FeedType> = feedSub.feedType
    val selectedRelay: StateFlow<String?> = feedSub.selectedRelay
    val selectedRelaySet: StateFlow<RelaySet?> = feedSub.selectedRelaySet
    val isRefreshing: StateFlow<Boolean> = feedSub.isRefreshing
    val relayFeedStatus: StateFlow<RelayFeedStatus> = feedSub.relayFeedStatus
    val loadingScreenComplete: StateFlow<Boolean> = feedSub.loadingScreenComplete
    val loadingMore: StateFlow<Boolean> = feedSub.loadingMore
    val feedContentFilter: StateFlow<FeedContentFilter> = feedSub.feedContentFilter
    val selectedList: StateFlow<io.github.letdown2491.satori.nostr.FollowSet?> = listRepo.selectedList
    val zapInProgress: StateFlow<Set<String>> = socialActions.zapInProgress
    val zapSuccess: SharedFlow<String> = socialActions.zapSuccess
    val zapError: SharedFlow<UiText> = socialActions.zapError
    val reactionSent: SharedFlow<Unit> = socialActions.reactionSent

    suspend fun payInvoice(bolt11: String): Boolean =
        activeWalletProvider.payInvoice(bolt11).isSuccess
    val pendingFirstFollow: StateFlow<Set<String>> = socialActions.pendingFirstFollow

    /** Who the user is acting as. During an anonymous session, this is the anonymous key. */
    fun getUserPubkey(): String? = keyRepo.identity.pubkeyHex
    fun resetNewNoteCount() = eventRepo.resetNewNoteCount()
    fun queueProfileFetch(pubkey: String) = metadataFetcher.queueProfileFetch(pubkey)
    fun forceProfileFetch(pubkey: String) = metadataFetcher.forceProfileFetch(pubkey)
    fun markLoadingComplete() = feedSub.markLoadingComplete()

    // -- Startup delegates --
    /**
     * True while an account is being added, from when the current account's work stops until the
     * new account's data is opened. Nothing may start relays then, or the old account's requests
     * could start again and share connections with the new one.
     */
    @Volatile var isAddingAccount = false
        private set

    /**
     * Stops the current account's work before adding another one. Unlike a switch, nothing is
     * reloaded: the new account's data is opened later by [reloadForNewAccount], or the previous
     * account's by switching back to it. [afterStop] runs once everything has stopped.
     */
    fun beginAddAccount(beforeStop: suspend () -> Unit, afterStop: () -> Unit): Boolean {
        if (_accountSwitching.value) return false
        isAddingAccount = true
        return beginSwitch {
            beforeStop()
            endAnonymousSession()
            withContext(Dispatchers.IO) { resetForAccountSwitch() }
            _accountSwitching.value = false
            afterStop()
        }
    }

    fun initRelays() {
        if (_accountSwitching.value || isAddingAccount) return
        interfacePrefs.reload(keyRepo.getPubkeyHex())
        val starting = !startup.relaysInitialized
        startup.initRelays()
        // Anonymous mode has no wallet.
        if (starting && !keyRepo.identity.isAnonymous) accountScope.launch { scrupleZaps.run() }
    }
    fun setTorEnabled(enabled: Boolean) = startup.setTorEnabled(enabled)
    fun resetForAccountSwitch(clearPersisted: Boolean = false) {
        startup.resetForAccountSwitch(clearPersisted)
        groupRepo.clear()
        liveStreamRepo.clear()
        // Decrypted DM pictures belong to the previous account.
        io.github.letdown2491.satori.ui.component.clearDecryptedMediaCache()
    }
    fun reloadForNewAccount() {
        isAddingAccount = false
        reloadRepositories()
        accountScope.start()
    }

    /** Opens the signed-in account's saved data. This also runs just before a session ends. */
    private fun reloadRepositories() {
        val pk = keyRepo.getPubkeyHex()
        safetyPrefs.reload(pk)
        interfacePrefs.reload(pk)
        startup.reloadForNewAccount()
        groupRepo.reload(pk)
        relayPool.rekeyAuthPrefs(
            getApplication<Application>().getSharedPreferences("relay_auth_prefs_$pk", Context.MODE_PRIVATE)
        )
    }

    /** Blocks until every queued batch write is durable; failures are logged, not fatal. */
    private suspend fun flushPersistedWrites() {
        for ((name, block) in listOf<Pair<String, suspend () -> Unit>>(
            "events" to { eventPersistence?.flush() },
            "profiles" to { profileRepo.flush() },
            "relay lists" to { relayListRepo.flush() }
        )) {
            try {
                block()
            } catch (e: Exception) {
                Log.w("FeedVM", "Persisted write flush failed for $name during account switch", e)
            }
        }
    }

    private var pendingSwitchJob: kotlinx.coroutines.Job? = null

    /**
     * Stops the current account's work and saves its data, then runs [change]. [change] must
     * restart the account scope and set [_accountSwitching] to false.
     */
    private fun beginSwitch(change: suspend () -> Unit): Boolean {
        if (_accountSwitching.value) return false
        _accountSwitching.value = true
        _accountGeneration.value++
        clearSigner()
        pendingSwitchJob = viewModelScope.launch {
            // Join every old producer before changing the key or any repository owner.
            lifecycleManager.stopAndJoin()
            accountScope.stop()
            // Drain batched writes under the OLD owner before any repo is cleared or rekeyed.
            withContext(Dispatchers.IO) { flushPersistedWrites() }
            change()
        }
        return true
    }

    /** UI callbacks stay on Main; only repository reloads move off-thread. */
    fun beginAccountSwitch(
        beforeKeySwap: suspend () -> Unit,
        swapKey: () -> Unit,
        clearPersisted: Boolean = false,
        afterReload: () -> Unit = {}
    ): Boolean = beginSwitch {
        beforeKeySwap()
        // Must come first. Otherwise signing out would clear the temporary data instead.
        endAnonymousSession()
        isAddingAccount = false
        withContext(Dispatchers.IO) { resetForAccountSwitch(clearPersisted) }
        swapKey()
        withContext(Dispatchers.IO) { reloadForNewAccount() }
        _accountSwitching.value = false
        afterReload()
    }

    suspend fun awaitAccountSwitch() { pendingSwitchJob?.join() }
    /** Called after relay reconnect to re-subscribe notified group channels. */
    var onGroupReconnect: (() -> Unit)? = null
    fun refreshRelays() = startup.refreshRelays()
    fun refreshDmsAndNotifications() = startup.refreshDmsAndNotifications()
    fun integrateExtendedNetwork() = startup.integrateExtendedNetwork()
    fun refreshNotifRepliesEtag() = startup.refreshNotifRepliesEtag()

    // -- Feed subscription delegates --
    fun setFeedType(type: FeedType) = feedSub.setFeedType(type)
    fun setSelectedRelay(url: String) = feedSub.setSelectedRelay(url)
    fun refreshFeed() = feedSub.refreshFeed()
    fun retryRelayFeed() = feedSub.retryRelayFeed()
    fun loadMore() = feedSub.loadMore()
    fun onViewportChanged(visibleEventIds: List<String>) = feedSub.onViewportChanged(visibleEventIds)
    fun setFeedContentFilter(filter: FeedContentFilter) = feedSub.setFeedContentFilter(filter)
    fun pauseEngagement() = feedSub.pauseEngagement()
    fun resumeEngagement() = feedSub.resumeEngagement()

    // -- Relay info delegates --
    fun getRelayUrls(): List<String> = relayPool.getRelayUrls()
    fun getScoredRelays(): List<ScoredRelay> = relayScoreBoard.getScoredRelays()

    fun getRelayCoverageCounts(): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()
        for ((url, count) in relayScoreBoard.getCoverageCounts()) {
            counts[url] = (counts[url] ?: 0) + count
        }
        for ((url, count) in extendedNetworkRepo.getCoverageCounts()) {
            counts[url] = (counts[url] ?: 0) + count
        }
        return counts
    }

    suspend fun probeRelay(input: String): String? {
        // If the caller already provided a full URL, try only that
        if (input.startsWith("ws://") || input.startsWith("wss://")) {
            return if (tryConnect(input)) input else null
        }
        // Bare domain — try wss:// first, fall back to ws://
        val wssUrl = "wss://$input"
        if (tryConnect(wssUrl)) return wssUrl
        val wsUrl = "ws://$input"
        if (tryConnect(wsUrl)) return wsUrl
        return null
    }

    private suspend fun tryConnect(url: String): Boolean {
        // The shared client, so each test doesn't leave its own connection pool and threads behind
        val relay = Relay(RelayConfig(url, read = true, write = false), { HttpClientFactory.getRelayClient() })
        relay.autoReconnect = false
        return try {
            relay.connect()
            val connected = relay.awaitConnected(timeoutMs = 4_000L)
            relay.disconnect()
            connected
        } catch (e: Exception) {
            relay.disconnect()
            false
        }
    }

    // -- Social action delegates --
    fun toggleFollow(pubkey: String) = socialActions.toggleFollow(pubkey)
    fun confirmFirstFollow() = socialActions.confirmFirstFollow()
    fun dismissFirstFollow() = socialActions.dismissFirstFollow()
    fun blockUser(pubkey: String) = socialActions.blockUser(pubkey)
    fun unblockUser(pubkey: String) = socialActions.unblockUser(pubkey)
    fun addMutedWord(word: String) = socialActions.addMutedWord(word)
    fun removeMutedWord(word: String) = socialActions.removeMutedWord(word)
    fun sendRepost(event: NostrEvent) = socialActions.sendRepost(event)
    fun sendReaction(event: NostrEvent, content: String = "+") = socialActions.toggleReaction(event, content)
    fun toggleReaction(event: NostrEvent, emoji: String) = socialActions.toggleReaction(event, emoji)
    fun setVouch(
        subject: String,
        vouch: io.github.letdown2491.satori.nostr.Attestation.Vouch,
        reason: String,
        onSent: (NostrEvent) -> Unit
    ) = socialActions.setVouch(subject, vouch, reason, onSent)
    fun sendZap(event: NostrEvent, amountMsats: Long, message: String = "", isAnonymous: Boolean = false, isPrivate: Boolean = false, extraRelayHints: List<String> = emptyList(), recipientOverride: String? = null, eventATag: String? = null) = socialActions.sendZap(event, amountMsats, message, isAnonymous, isPrivate, extraRelayHints, recipientOverride, eventATag)
    fun togglePin(eventId: String) = socialActions.togglePin(eventId)
    fun deleteEvent(eventId: String, kind: Int) = socialActions.deleteEvent(eventId, kind)
    fun followAll(pubkeys: Set<String>) = socialActions.followAll(pubkeys)
    fun muteThread(rootEventId: String) = socialActions.muteThread(rootEventId)
    fun publishPollVote(pollEventId: String, optionIds: List<String>) = socialActions.publishPollVote(pollEventId, optionIds)
    fun sendZapPollVote(pollEvent: NostrEvent, optionIndex: Int, amountMsats: Long, message: String = "", isAnonymous: Boolean = false) =
        socialActions.sendZapPollVote(pollEvent, optionIndex, amountMsats, message, isAnonymous)

    /** Publish a NIP-38 user status (kind 30315). Empty string clears the status. */
    fun publishUserStatus(status: String) {
        val pubkey = getUserPubkey() ?: return
        saver.withSigner { s ->
            val event = s.signEvent(kind = 30315, content = status, tags = listOf(listOf("d", "general")))
            relayPool.sendToWriteRelays(ClientMessage.event(event))
            eventRepo.setUserStatus(pubkey, status.ifBlank { null })
            eventRepo.addEvent(event)
        }
    }

    // -- List CRUD delegates --
    fun createList(name: String, isPrivate: Boolean = false) = listCrud.createList(name, isPrivate)
    fun addToList(dTag: String, pubkey: String) = listCrud.addToList(dTag, pubkey)
    fun removeFromList(dTag: String, pubkey: String) = listCrud.removeFromList(dTag, pubkey)
    fun deleteList(dTag: String) = listCrud.deleteList(dTag)
    fun fetchUserLists(pubkey: String) = listCrud.fetchUserLists(pubkey)
    fun createBookmarkSet(name: String, isPrivate: Boolean = false) = listCrud.createBookmarkSet(name, isPrivate)
    fun addNoteToBookmarkSet(dTag: String, eventId: String) = listCrud.addNoteToBookmarkSet(dTag, eventId)
    fun removeNoteFromBookmarkSet(dTag: String, eventId: String) = listCrud.removeNoteFromBookmarkSet(dTag, eventId)
    fun deleteBookmarkSet(dTag: String) = listCrud.deleteBookmarkSet(dTag)
    fun fetchBookmarkSetEvents(dTag: String) = listCrud.fetchBookmarkSetEvents(dTag)

    fun fetchBookmarkEvents() {
        val ids = bookmarkRepo.getBookmarkedIds().toList()
        if (ids.isEmpty()) return
        val missing = ids.filter { eventRepo.getEvent(it) == null }
        if (missing.isEmpty()) return
        val subId = "fetch-bookmarks"
        val filter = io.github.letdown2491.satori.nostr.Filter(ids = missing)
        relayPool.sendToTopRelays(io.github.letdown2491.satori.nostr.ClientMessage.req(subId, filter))
        accountScope.launch {
            subManager.awaitEoseWithTimeout(subId)
            subManager.closeSubscription(subId)
            eventRepo.bumpEventCacheVersion()
            kotlinx.coroutines.withContext(processingDispatcher) {
                metadataFetcher.sweepMissingProfiles()
            }
        }
    }

    fun toggleBookmark(eventId: String) {
        if (bookmarkRepo.isBookmarked(eventId)) return removeBookmark(eventId)
        val tag = TagEdits.eventTag(eventId, eventRepo.getRelayHintsForEvents(setOf(eventId)))
        saver.save(Nip51.KIND_BOOKMARK_LIST, create = true, onSaved = ::showBookmarks) {
            TagEdits.addPublic(it, listOf(tag))
        }
    }

    /** The app only shows public bookmarks, so private ones are kept without being decrypted. */
    fun removeBookmark(eventId: String) =
        saver.save(Nip51.KIND_BOOKMARK_LIST, onSaved = ::showBookmarks) {
            TagEdits.removePublic(it, "e", setOf(eventId))
        }

    private fun showBookmarks(saved: EditResult.Saved) {
        eventRepo.cacheEvent(saved.event)
        bookmarkRepo.loadFromEvent(saved.event)
    }

    fun createEmojiSet(name: String, emojis: List<io.github.letdown2491.satori.nostr.CustomEmoji>) = listCrud.createEmojiSet(name, emojis)
    fun updateEmojiSet(shown: io.github.letdown2491.satori.nostr.EmojiSet, title: String, emojis: List<io.github.letdown2491.satori.nostr.CustomEmoji>) = listCrud.updateEmojiSet(shown, title, emojis)
    fun deleteEmojiSet(dTag: String) = listCrud.deleteEmojiSet(dTag)
    fun publishUserEmojiList(emojis: List<io.github.letdown2491.satori.nostr.CustomEmoji>, setRefs: List<String>) = listCrud.publishUserEmojiList(emojis, setRefs)
    fun addSetToEmojiList(pubkey: String, dTag: String) = listCrud.addSetToEmojiList(pubkey, dTag)
    fun removeSetFromEmojiList(pubkey: String, dTag: String) = listCrud.removeSetFromEmojiList(pubkey, dTag)

    // -- Interest set CRUD delegates --
    fun followHashtag(tag: String, dTag: String) = listCrud.followHashtag(tag, dTag)
    fun followHashtags(tags: Set<String>, dTag: String, setTitle: String? = null) =
        listCrud.followHashtags(tags, dTag, setTitle)
    fun unfollowHashtag(tag: String, dTag: String) = listCrud.unfollowHashtag(tag, dTag)
    fun createInterestSet(name: String) = listCrud.createInterestSet(name)
    fun renameInterestSet(dTag: String, newName: String) = listCrud.renameInterestSet(dTag, newName)
    fun deleteInterestSet(dTag: String) = listCrud.deleteInterestSet(dTag)

    private val _interestSetsFetched = MutableStateFlow(false)
    val interestSetsFetched: StateFlow<Boolean> = _interestSetsFetched

    private val _hashtagPickerRequested = MutableStateFlow(false)
    val hashtagPickerRequested: StateFlow<Boolean> = _hashtagPickerRequested
    fun requestHashtagPicker() { _hashtagPickerRequested.value = true }
    fun clearHashtagPickerRequest() { _hashtagPickerRequested.value = false }

    /**
     * Fetch interest sets (kind 30015) from relays if none are cached locally.
     * Called when entering hashtag feed to ensure we have up-to-date data.
     */
    suspend fun fetchInterestSetsIfMissing() {
        if (interestRepo.sets.value.isNotEmpty()) {
            _interestSetsFetched.value = true
            return
        }
        val myPubkey = getUserPubkey() ?: run {
            _interestSetsFetched.value = true
            return
        }

        val subId = "interest_fetch_${myPubkey.take(8)}"
        val filter = Filter(
            kinds = listOf(Nip51.KIND_INTEREST_SET),
            authors = listOf(myPubkey),
            limit = 50
        )

        // Query own write (outbox) relays first, with fallback to all connected relays
        outboxRouter.subscribeToUserWriteRelays(subId, myPubkey, filter)
        // Also try indexer relays as safety net
        val reqMsg = ClientMessage.req(subId, filter)
        for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
            relayPool.sendToRelayOrEphemeral(url, reqMsg, skipBadCheck = true)
        }

        // Wait for events or timeout
        withTimeoutOrNull(4000L) {
            relayPool.relayEvents.first { it.subscriptionId == subId }
        }

        val closeMsg = ClientMessage.close(subId)
        relayPool.closeOnAllRelays(subId)
        for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
            relayPool.sendToRelay(url, closeMsg)
        }
        _interestSetsFetched.value = true
    }

    fun setSelectedList(followSet: io.github.letdown2491.satori.nostr.FollowSet) {
        listRepo.selectList(followSet)
    }

    // -- Relay set delegates --
    fun setSelectedRelaySet(relaySet: RelaySet) = feedSub.setSelectedRelaySet(relaySet)

    fun toggleFavoriteRelay(url: String) {
        val favorite = relaySetRepo.isFavorite(url)
        saver.save(
            Nip51.KIND_FAVORITE_RELAYS,
            create = !favorite,
            onSaved = { relaySetRepo.updateFavoriteRelaysFromEvent(it.event) }
        ) { if (favorite) removeRelay(it, url) else addRelay(it, url) }
    }

    fun addRelayToSet(url: String, dTag: String) =
        saver.save(Nip51.KIND_RELAY_SET, dTag, onSaved = ::showRelaySet) { addRelay(it, url) }

    fun removeRelayFromSet(url: String, dTag: String) =
        saver.save(Nip51.KIND_RELAY_SET, dTag, onSaved = ::showRelaySet) { removeRelay(it, url) }

    fun createRelaySet(name: String, relays: Set<String> = emptySet()) {
        val dTag = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val urls = relays.map { it.trim().trimEnd('/') }.filter { RelayConfig.isValidUrl(it) }.toSet()
        saver.save(Nip51.KIND_RELAY_SET, dTag, create = true, onSaved = ::showRelaySet) { current ->
            if (current.event != null) throw AlreadyExistsException()
            Replacement(Nip51.buildRelaySetNamedTags(dTag, urls, name))
        }
    }

    fun removeRelaySet(dTag: String) {
        relaySetRepo.removeRelaySet(dTag)
    }

    private fun showRelaySet(saved: EditResult.Saved) = relaySetRepo.updateRelaySetFromEvent(saved.event)

    private fun savedSpellings(current: CurrentRevision, url: String): Set<String> =
        current.tags.filter { it.size >= 2 && it[0] in setOf("relay", "r") }
            .map { it[1] }
            .filterTo(mutableSetOf()) { it.trim().trimEnd('/') == url.trim().trimEnd('/') }

    private fun addRelay(current: CurrentRevision, url: String): Replacement? =
        if (savedSpellings(current, url).isNotEmpty()) null
        else TagEdits.addPublic(current, listOf(listOf("relay", url.trim().trimEnd('/'))))

    private fun removeRelay(current: CurrentRevision, url: String): Replacement? {
        val spellings = savedSpellings(current, url)
        val kept = current.tags.filterNot {
            it.size >= 2 && it[0] in setOf("relay", "r") && it[1] in spellings
        }
        return if (kept.size == current.tags.size) null else Replacement(kept)
    }

    /**
     * Fetch DM relays (kind 10050) for a pubkey if not already cached.
     * Returns true if the pubkey has DM relays (from cache or fresh fetch).
     */
    suspend fun fetchDmRelaysIfMissing(pubkey: String): Boolean {
        if (relayListRepo.hasDmRelays(pubkey)) return true

        val subId = "zap_dm_relay_${pubkey.take(8)}"
        val filter = Filter(
            kinds = listOf(Nip51.KIND_DM_RELAYS),
            authors = listOf(pubkey),
            limit = 1
        )
        val reqMsg = ClientMessage.req(subId, filter)
        for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
            relayPool.sendToRelayOrEphemeral(url, reqMsg, skipBadCheck = true)
        }
        relayPool.sendToAll(reqMsg)

        val result = withTimeoutOrNull(4000L) {
            relayPool.relayEvents.first { it.subscriptionId == subId }
        }

        val closeMsg = ClientMessage.close(subId)
        for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
            relayPool.sendToRelay(url, closeMsg)
        }
        relayPool.sendToAll(closeMsg)

        if (result != null) {
            relayListRepo.updateDmRelaysFromEvent(result.event)
        }

        return relayListRepo.hasDmRelays(pubkey)
    }

    private val paymentTargetFetchAttempted =
        java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /**
     * Returns the author's NIP-A3 payment targets, fetching their kind 10133 event
     * on demand (write relays + indexers) the first time it's needed this session.
     */
    suspend fun fetchPaymentTargets(pubkey: String): List<NipA3.PaymentTarget> {
        paymentTargetRepo.getTargets(pubkey)?.let { return it }
        if (!paymentTargetFetchAttempted.add(pubkey)) return emptyList()

        val subId = "paytgt_${pubkey.take(8)}"
        val filter = Filter(
            kinds = listOf(NipA3.KIND),
            authors = listOf(pubkey),
            limit = 1
        )
        outboxRouter.subscribeToUserWriteRelays(subId, pubkey, filter)
        val reqMsg = ClientMessage.req(subId, filter)
        for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
            relayPool.sendToRelayOrEphemeral(url, reqMsg, skipBadCheck = true)
        }

        val result = withTimeoutOrNull(4000L) {
            relayPool.relayEvents.first {
                it.subscriptionId == subId && it.event.kind == NipA3.KIND && it.event.pubkey == pubkey
            }
        }

        val closeMsg = ClientMessage.close(subId)
        for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
            relayPool.sendToRelay(url, closeMsg)
        }
        relayPool.sendToAll(closeMsg)

        if (result != null) {
            paymentTargetRepo.updateFromEvent(result.event)
        }
        return paymentTargetRepo.getTargets(pubkey) ?: emptyList()
    }

    override fun onCleared() {
        if (io.github.letdown2491.satori.repo.MediaServers.lookup === mediaServerLookup) {
            io.github.letdown2491.satori.repo.MediaServers.lookup = null
        }
        nwcRepo.disconnect()
        scrupleRepo.reload(null)
        relayPool.disconnectAll()
        notifRepo.shutdown()
        eventRepo.shutdown()
        // viewModelScope is already cancelled here, so drain writers on a detached IO scope.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()).launch(kotlinx.coroutines.Dispatchers.IO) {
            try { eventPersistence?.shutdown() } catch (e: Exception) { Log.w("FeedVM", "Event persistence shutdown failed", e) }
            try { profileRepo.shutdown() } catch (e: Exception) { Log.w("FeedVM", "Profile persistence shutdown failed", e) }
            try { relayListRepo.shutdown() } catch (e: Exception) { Log.w("FeedVM", "Relay list persistence shutdown failed", e) }
        }
    }
}
