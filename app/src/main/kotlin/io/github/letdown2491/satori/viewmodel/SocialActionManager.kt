package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.ui.util.scrupleProblem
import io.github.letdown2491.satori.repo.ScrupleException
import io.github.letdown2491.satori.nostr.NipScruple
import androidx.annotation.StringRes
import io.github.letdown2491.satori.nostr.Attestation
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.CustomEmoji
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.Nip13
import io.github.letdown2491.satori.nostr.Nip25
import io.github.letdown2491.satori.nostr.Nip30
import io.github.letdown2491.satori.nostr.Nip51
import io.github.letdown2491.satori.nostr.TagEdits
import io.github.letdown2491.satori.nostr.TagEdits.eventTag
import io.github.letdown2491.satori.repo.CurrentRevision
import io.github.letdown2491.satori.repo.InvoiceRejectedException
import io.github.letdown2491.satori.repo.Replacement
import io.github.letdown2491.satori.repo.ReplaceableEventSaver
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.nostr.Nip18
import io.github.letdown2491.satori.nostr.Nip09
import io.github.letdown2491.satori.nostr.Nip57
import io.github.letdown2491.satori.nostr.Nip88
import io.github.letdown2491.satori.relay.OutboxRouter
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.repo.ContactRepository
import io.github.letdown2491.satori.repo.DmRepository
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.MuteRepository
import io.github.letdown2491.satori.repo.NotificationRepository
import io.github.letdown2491.satori.repo.PrivateReactionPublisher
import io.github.letdown2491.satori.repo.RelayListRepository
import io.github.letdown2491.satori.repo.WalletProvider
import io.github.letdown2491.satori.repo.PinRepository
import io.github.letdown2491.satori.repo.CustomEmojiRepository
import io.github.letdown2491.satori.repo.DeletedEventsRepository
import io.github.letdown2491.satori.repo.InterfacePreferences
import io.github.letdown2491.satori.repo.PowPreferences
import io.github.letdown2491.satori.repo.ZapSender
import io.github.letdown2491.satori.repo.messageRes
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.uiText
import io.github.letdown2491.satori.ui.util.uiTextOr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Handles user-initiated social actions: follow/block, reactions, reposts, zaps, pins, mutes.
 * Extracted from FeedViewModel to reduce its size.
 */
class SocialActionManager(
    private val relayPool: RelayPool,
    private val outboxRouter: OutboxRouter,
    private val eventRepo: EventRepository,
    private val contactRepo: ContactRepository,
    private val muteRepo: MuteRepository,
    private val notifRepo: NotificationRepository,
    private val dmRepo: DmRepository,
    private val pinRepo: PinRepository,
    private val deletedEventsRepo: DeletedEventsRepository,
    private val getWalletProvider: () -> WalletProvider,
    private val customEmojiRepo: CustomEmojiRepository,
    private val zapSender: ZapSender,
    private val powPrefs: PowPreferences,
    private val interfacePrefs: InterfacePreferences,
    private val relayListRepo: RelayListRepository,
    private val scope: CoroutineScope,
    private val saver: ReplaceableEventSaver,
    private val getSigner: () -> NostrSigner?,
    private val getUserPubkey: () -> String?,
    private val scrupleZaps: ScrupleZaps,
    /** Why zaps are off, or null if they can be sent. */
    private val zapsOffMessage: () -> UiText?
) {
    private val _zapInProgress = MutableStateFlow<Set<String>>(emptySet())
    val zapInProgress: StateFlow<Set<String>> = _zapInProgress

    private val _zapSuccess = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val zapSuccess: SharedFlow<String> = _zapSuccess

    private val _zapError = MutableSharedFlow<UiText>(extraBufferCapacity = 8)
    val zapError: SharedFlow<UiText> = _zapError

    // Prevent rapid repeated taps from publishing multiple kind-6 events for one note.
    private val repostActionsInProgress = ConcurrentHashMap.newKeySet<String>()

    private val _actionErrors = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    /** Why a reaction, repost, deletion or poll vote failed or wasn't sent, as a string resource. */
    val actionErrors: SharedFlow<Int> = _actionErrors

    private val signed = SignedAction(scope, getSigner, getUserPubkey) { _actionErrors.tryEmit(it) }

    private val _reactionSent = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val reactionSent: SharedFlow<Unit> = _reactionSent

    /** Accounts waiting for confirmation that a new follow list should be created. */
    private val _pendingFirstFollow = MutableStateFlow<Set<String>>(emptySet())
    val pendingFirstFollow: StateFlow<Set<String>> = _pendingFirstFollow

    fun toggleFollow(pubkey: String) {
        if (contactRepo.isFollowing(pubkey)) {
            val token = contactRepo.showPending(setOf(pubkey), following = false)
            saver.save(
                3,
                onDone = { contactRepo.settle(token) },
                onSaved = { contactRepo.updateFromEvent(it.event) }
            ) { TagEdits.removePublic(it, "p", setOf(pubkey)) }
        } else {
            follow(setOf(pubkey), create = false)
        }
    }

    fun followAll(pubkeys: Set<String>) = follow(pubkeys, create = false)

    fun confirmFirstFollow() {
        val pubkeys = _pendingFirstFollow.value
        _pendingFirstFollow.value = emptySet()
        follow(pubkeys, create = true)
    }

    fun dismissFirstFollow() {
        _pendingFirstFollow.value = emptySet()
    }

    private fun follow(pubkeys: Set<String>, create: Boolean) {
        if (pubkeys.isEmpty()) return
        val token = contactRepo.showPending(pubkeys, following = true)
        saver.save(
            3,
            create = create,
            // Only reached when enough relays answered and none has a follow list.
            onMissing = { _pendingFirstFollow.value = pubkeys },
            onDone = { contactRepo.settle(token) },
            onSaved = { contactRepo.updateFromEvent(it.event) }
        ) { current -> TagEdits.addPublic(current, pubkeys.map { listOf("p", it) }) }
    }

    fun blockUser(pubkey: String) = editMutes(
        onSaved = {
            eventRepo.purgeUser(pubkey)
            notifRepo.purgeUser(pubkey)
            dmRepo.purgeUser(pubkey)
        }
    ) { TagEdits.addPrivate(it, listOf(listOf("p", pubkey))) }

    fun unblockUser(pubkey: String) = editMutes { TagEdits.remove(it, "p", setOf(pubkey)) }

    fun addMutedWord(word: String) = editMutes(onSaved = { eventRepo.purgeMutedWords() }) {
        TagEdits.addPrivate(it, listOf(listOf("word", word.lowercase())))
    }

    fun removeMutedWord(word: String) = editMutes { current ->
        // Other clients may have saved the word with different capitalization.
        val spellings = (current.tags + current.privateTags())
            .filter { it.size >= 2 && it[0] == "word" && it[1].equals(word, ignoreCase = true) }
            .mapTo(mutableSetOf()) { it[1] }
        TagEdits.remove(current, "word", spellings)
    }

    /** Every mute edit reads the private tags, so a save always has the complete list. */
    private fun editMutes(
        onSaved: () -> Unit = {},
        transform: suspend (CurrentRevision) -> Replacement?
    ) = saver.save(Nip51.KIND_MUTE_LIST, create = true, onSaved = { saved ->
        saved.privateTags?.let { muteRepo.loadFromEvent(saved.event, it) }
        onSaved()
    }, transform = transform)

    fun muteThread(rootEventId: String) {
        muteRepo.muteThread(rootEventId)
        notifRepo.purgeThread(rootEventId)
        eventRepo.purgeThread(rootEventId)
    }

    /**
     * Toggle a public repost. The same action becomes "Undo repost" when the user
     * has already reposted the note: publish one NIP-09 deletion covering all of
     * the user's known kind-6 repost events for this target.
     */
    fun sendRepost(event: NostrEvent) {
        if (getSigner() == null) return
        if (!repostActionsInProgress.add(event.id)) return
        val job = signed.launch(onFinish = { repostActionsInProgress.remove(event.id) }) { s ->
            val wasAlreadyMarked = eventRepo.hasUserReposted(event.id)
            val knownRepostIds = eventRepo.getUserRepostEventIds(event.id)
            if (wasAlreadyMarked) {
                if (knownRepostIds.isEmpty()) {
                    _actionErrors.tryEmit(R.string.repost_undo_missing)
                    return@launch
                }

                val deletionTags = knownRepostIds.map { listOf("e", it) }.toMutableList()
                deletionTags.add(listOf("k", "6"))
                val deletionEvent = s.signEvent(kind = 5, content = "", tags = deletionTags)
                signed.checkSent(relayPool.sendToWriteRelays(ClientMessage.event(deletionEvent)))

                // Optimistic local update; later relay copies of the kind-5
                // event are idempotent and will reconcile the same records.
                knownRepostIds.forEach { deletedEventsRepo.markDeleted(it) }
                eventRepo.removeUserRepost(event.id)
            } else if (knownRepostIds.isNotEmpty()) {
                // A pre-existing repost was found in local persistence. Do not
                // publish another one: recordRepost() has already updated the
                // selected state, so the next action will offer Undo repost.
                return@launch
            } else {
                val hint = outboxRouter.getRelayHint(event.pubkey)
                val tags = Nip18.buildRepostTags(event, hint).toMutableList()
                if (interfacePrefs.isClientTagEnabled()) {
                    tags.add(listOf("client", "Satori"))
                }
                val repostEvent = s.signEvent(kind = 6, content = event.toJson(), tags = tags)
                val msg = ClientMessage.event(repostEvent)
                // If no relay is connected, it's queued and sent later, so the repost
                // still counts. That keeps another tap from making a second one.
                signed.checkSent(outboxRouter.publishToInbox(msg, event.pubkey))
                // addEvent records the signed repost event ID as well as the
                // target/author relationship used by Undo and exact counts.
                eventRepo.addEvent(repostEvent)
            }
        }
        if (job == null) repostActionsInProgress.remove(event.id)
    }

    /**
     * Vouch for [subject], withdraw the vouch, or say their key was compromised (#81): a kind 31871
     * attestation about their profile whose `d` is their key, so it replaces the last one
     * ([Attestation.vouchTags], the same as satori-core). Nothing is deleted, so each change
     * reaches everyone who saw the last. It goes to your write relays, and Attestr's when that's
     * on, and counts only once a relay answers OK: a send into a half-open socket isn't delivery.
     * [onSent] gets the signed event then; otherwise the user is told it didn't go through.
     */
    fun setVouch(subject: String, vouch: Attestation.Vouch, reason: String, onSent: (NostrEvent) -> Unit) {
        if (subject == getUserPubkey()) return
        signed.launch { s ->
            val event = s.signEvent(
                kind = Attestation.KIND,
                content = reason.trim(),
                tags = Attestation.vouchTags(subject, vouch)
            )
            val msg = ClientMessage.event(event)
            val send = {
                var sent = relayPool.sendToWriteRelays(msg)
                if (Attestation.useAttestrRelay &&
                    relayPool.sendToRelayOrEphemeral(Attestation.ATTESTR_RELAY, msg, write = true)
                ) sent++
                sent
            }
            var outcome = relayPool.publishWithConfirmation(event.id, send = send)
            if (outcome.sentCount == 0 && relayPool.ensureWriteRelaysConnected() > 0) {
                outcome = relayPool.publishWithConfirmation(event.id, send = send)
            }
            if (!outcome.confirmed) {
                _actionErrors.tryEmit(R.string.vouch_not_confirmed)
                return@launch
            }
            eventRepo.addEvent(event)
            withContext(Dispatchers.Main) { onSent(event) }
        }
    }

    fun sendReaction(event: NostrEvent, content: String = "+") {
        toggleReaction(event, content)
    }

    fun toggleReaction(event: NostrEvent, emoji: String) {
        val s = getSigner() ?: return
        val myPubkey = s.pubkeyHex

        // NIP-17 private replies are reacted to with a gift-wrapped kind-7 rumor so
        // the target rumor id never lands on a public relay. v1 is add-only: if the
        // user has already reacted with this emoji we no-op rather than publishing a
        // gift-wrapped NIP-09 deletion (gift-wrapped deletion is a future enhancement).
        if (eventRepo.isPrivate(event.id)) {
            val existingEmoji = eventRepo.getUserReactionEmoji(event.id, myPubkey)
            if (existingEmoji != null) return
            val shortcodeMatch = Nip30.shortcodeRegex.matchEntire(emoji)
            val emojiUrl = if (shortcodeMatch != null) {
                val shortcode = shortcodeMatch.groupValues[1]
                customEmojiRepo.resolvedEmojis.value[shortcode]
            } else null
            signed.launch { checked ->
                val result = PrivateReactionPublisher.send(
                    signer = checked,
                    relayPool = relayPool,
                    dmRepo = dmRepo,
                    relayListRepo = relayListRepo,
                    eventRepo = eventRepo,
                    targetEvent = event,
                    emoji = emoji,
                    emojiUrl = emojiUrl
                )
                // Private reactions aren't queued, so nothing will be sent later
                if (result.sentCount == 0) {
                    _actionErrors.tryEmit(R.string.action_failed)
                    return@launch
                }
                _reactionSent.tryEmit(Unit)
                customEmojiRepo.recordEmojiUsage(emoji)
            }
            return
        }

        val existingEventId = eventRepo.getUserReactionEventId(event.id, myPubkey, emoji)

        signed.launch { s ->
            if (existingEventId != null) {
                val tags = Nip09.buildDeletionTags(existingEventId, 7)
                val deletionEvent = s.signEvent(kind = 5, content = "", tags = tags)
                signed.checkSent(relayPool.sendToWriteRelays(ClientMessage.event(deletionEvent)))
                eventRepo.removeReaction(event.id, myPubkey, emoji)
            } else {
                val shortcodeMatch = Nip30.shortcodeRegex.matchEntire(emoji)
                var tags: List<List<String>> = if (shortcodeMatch != null) {
                    val shortcode = shortcodeMatch.groupValues[1]
                    val url = customEmojiRepo.resolvedEmojis.value[shortcode]
                    if (url != null) {
                        Nip25.buildReactionTagsWithEmoji(
                            event, CustomEmoji(shortcode, url)
                        )
                    } else {
                        Nip25.buildReactionTags(event)
                    }
                } else {
                    Nip25.buildReactionTags(event)
                }

                if (interfacePrefs.isClientTagEnabled()) {
                    tags = tags + listOf(listOf("client", "Satori"))
                }

                val createdAt: Long
                if (powPrefs.isReactionPowEnabled()) {
                    val pinned = System.currentTimeMillis() / 1000
                    val result = withContext(Dispatchers.Default) {
                        Nip13.mine(
                            pubkeyHex = myPubkey,
                            kind = 7,
                            content = emoji,
                            tags = tags,
                            targetDifficulty = powPrefs.getReactionDifficulty(),
                            createdAt = pinned
                        )
                    }
                    tags = result.tags
                    createdAt = result.createdAt
                } else {
                    createdAt = System.currentTimeMillis() / 1000
                }

                val reactionEvent = s.signEvent(kind = 7, content = emoji, tags = tags, createdAt = createdAt)
                val msg = ClientMessage.event(reactionEvent)
                signed.checkSent(outboxRouter.publishToInbox(msg, event.pubkey))
                eventRepo.addEvent(reactionEvent)
                _reactionSent.tryEmit(Unit)
                customEmojiRepo.recordEmojiUsage(emoji)
            }
        }
    }

    fun togglePin(eventId: String) {
        val pinned = pinRepo.isPinned(eventId)
        val tag = eventTag(eventId, eventRepo.getRelayHintsForEvents(setOf(eventId)))
        saver.save(Nip51.KIND_PIN_LIST, create = !pinned, onSaved = { pinRepo.loadFromEvent(it.event) }) {
            if (pinned) TagEdits.removePublic(it, "e", setOf(eventId)) else TagEdits.addPublic(it, listOf(tag))
        }
    }

    /** Hides the post only after the deletion is signed. If no relay is connected, it's queued. */
    fun deleteEvent(eventId: String, kind: Int) {
        signed.launch { s ->
            val tags = Nip09.buildDeletionTags(eventId, kind)
            val deletionEvent = s.signEvent(kind = 5, content = "", tags = tags)
            signed.checkSent(relayPool.sendToWriteRelays(ClientMessage.event(deletionEvent)))
            deletedEventsRepo.markDeleted(eventId)
            eventRepo.removeEvent(eventId)
        }
    }

    /**
     * Opens a subscription for zap receipts (kind 9735) targeting [eventId].
     * Kept open for 30s to catch the receipt whenever the LNURL provider publishes it.
     * Returns the subscription ID so the caller can close it early on failure.
     */
    fun subscribeZapReceipt(eventId: String): String {
        val subId = "zap-rcpt-${eventId.take(12)}"
        val filter = Filter(kinds = listOf(9735), eTags = listOf(eventId))
        relayPool.sendToReadRelays(ClientMessage.req(subId, filter))
        scope.launch {
            kotlinx.coroutines.delay(30_000)
            relayPool.closeOnAllRelays(subId)
        }
        return subId
    }

    /**
     * @param eventATag For parameterized replaceable events (e.g. kind 30311 live activities),
     *   pass the "a" tag value ("30311:pubkey:dTag"). Per NIP-57 the zap request must use an
     *   "a" tag instead of "e" so the receipt is associated with the addressable event.
     */
    fun sendZap(event: NostrEvent, amountMsats: Long, message: String = "", isAnonymous: Boolean = false, isPrivate: Boolean = false, extraRelayHints: List<String> = emptyList(), recipientOverride: String? = null, eventATag: String? = null) {
        zapsOffMessage()?.let {
            _zapError.tryEmit(it)
            return
        }
        // NIP-17 private reply targets must use DIP-03. The synthetic event's id is the
        // rumor id and its created_at is the rumor timestamp — both feed the existing
        // ephemeral derivation cleanly. Force the flag even if the caller forgot it so a
        // public-zap fallback can never leak the rumor id on public relays.
        @Suppress("NAME_SHADOWING")
        val isPrivate = isPrivate || eventRepo.isPrivate(event.id)
        val recipientPubkey = recipientOverride ?: event.pubkey
        val profileData = eventRepo.getProfileData(recipientPubkey)
        val lud16 = profileData?.lud16
        if (lud16.isNullOrBlank()) {
            _zapError.tryEmit(uiText(R.string.zap_err_no_lud16))
            return
        }
        // Reconnect wallet if credentials exist but not connected
        val wallet = getWalletProvider()
        if (wallet.hasConnection() && !wallet.isConnected.value) {
            wallet.connect()
        }
        scope.launch {
            _zapInProgress.value = _zapInProgress.value + event.id
            // Open receipt subscription BEFORE paying so we catch the 9735
            // even if the LNURL provider publishes it before NWC confirms
            val receiptSubId = if (eventATag != null) {
                // Addressable event — receipt will have an "a" tag, not "e"
                val subId = "zap-rcpt-${event.id.take(12)}"
                val filter = Filter(kinds = listOf(9735), aTags = listOf(eventATag))
                relayPool.sendToReadRelays(ClientMessage.req(subId, filter))
                scope.launch {
                    kotlinx.coroutines.delay(30_000)
                    relayPool.closeOnAllRelays(subId)
                }
                subId
            } else {
                subscribeZapReceipt(event.id)
            }
            // For private zaps, also subscribe on our DM relays — that's where
            // the LNURL will publish the receipt (per ZapSender's `relays` tag).
            // Subscriptions over DM relays go through NIP-42 AUTH automatically
            // via the relay's existing auth handshake.
            if (isPrivate && relayPool.hasDmRelays()) {
                val dmFilter = if (eventATag != null) {
                    Filter(kinds = listOf(9735), aTags = listOf(eventATag))
                } else {
                    Filter(kinds = listOf(9735), eTags = listOf(event.id))
                }
                relayPool.sendToDmRelays(ClientMessage.req("zap-rcpt-dm-${event.id.take(12)}", dmFilter))
            }
            // Also subscribe for receipt on extra relay hints (e.g. live stream chat relays)
            if (extraRelayHints.isNotEmpty()) {
                val hintFilter = if (eventATag != null) {
                    Filter(kinds = listOf(9735), aTags = listOf(eventATag))
                } else {
                    Filter(kinds = listOf(9735), eTags = listOf(event.id))
                }
                val hintSubId = "zap-rcpt-hint-${event.id.take(12)}"
                for (url in extraRelayHints) {
                    relayPool.sendToRelayOrEphemeral(url, ClientMessage.req(hintSubId, hintFilter))
                }
                scope.launch {
                    kotlinx.coroutines.delay(30_000)
                    relayPool.closeOnAllRelays(hintSubId)
                }
            }
            // For addressable events (e.g. live streams), use "a" tag instead of "e" tag
            // per NIP-57 so the receipt is properly associated with the event.
            val zapExtraTags = if (eventATag != null) listOf(listOf("a", eventATag)) else emptyList()
            val result = zapSender.sendZap(
                recipientLud16 = lud16,
                recipientPubkey = recipientPubkey,
                eventId = if (eventATag != null) null else event.id,
                amountMsats = amountMsats,
                message = message,
                isAnonymous = isAnonymous,
                isPrivate = isPrivate,
                extraTags = zapExtraTags,
                extraRelayHints = extraRelayHints,
                eventCreatedAt = event.created_at
            )
            _zapInProgress.value = _zapInProgress.value - event.id
            result.fold(
                onSuccess = {
                    val myPubkey = if (isAnonymous) "" else (getUserPubkey() ?: "")
                    eventRepo.addOptimisticZap(event.id, myPubkey, amountMsats / 1000, message, isPrivate)
                    _zapSuccess.tryEmit(event.id)
                },
                onFailure = { e ->
                    if (isPaymentInFlight(e)) {
                        // Payment was sent but we lost the connection before confirmation.
                        // Treat as success to avoid prompting the user to pay again.
                        val myPubkey = if (isAnonymous) "" else (getUserPubkey() ?: "")
                        eventRepo.addOptimisticZap(event.id, myPubkey, amountMsats / 1000, message, isPrivate)
                        _zapSuccess.tryEmit(event.id)
                    } else {
                        _zapError.tryEmit(zapFailure(e, R.string.zap_failed))
                        // Close receipt subscription on failure
                        relayPool.closeOnAllRelays(receiptSubId)
                        if (isPrivate) relayPool.closeOnAllRelays("zap-rcpt-dm-${event.id.take(12)}")
                    }
                }
            )
        }
    }

    /** Zaps in Scruple eCash. Progress is reported under the post's ID, or the person's key. */
    val scrupleZapper = object : ScrupleZapper {
        override val wallet get() = scrupleZaps.walletState
        override suspend fun configOf(pubkey: String) = scrupleZaps.configOf(pubkey)

        override fun zap(target: NipScruple.Target, grains: Long, message: String, isAnonymous: Boolean) {
            zapsOffMessage()?.let {
                _zapError.tryEmit(it)
                return
            }
            // Everyone can read a Scruple zap, so a private reply's ID must not get into one.
            if (target.eventId?.let(eventRepo::isPrivate) == true) return
            val key = target.eventId ?: target.recipient
            scope.launch {
                _zapInProgress.value += key
                try {
                    scrupleZaps.send(target, grains, message, isAnonymous)
                    _zapSuccess.tryEmit(key)
                } catch (e: ScrupleException) {
                    _zapError.tryEmit(scrupleProblem(e))
                } finally {
                    _zapInProgress.value -= key
                }
            }
        }
    }

    fun sendZapToPubkey(
        pubkey: String,
        amountMsats: Long,
        message: String = "",
        isAnonymous: Boolean = false,
        rumorId: String? = null
    ) {
        zapsOffMessage()?.let {
            _zapError.tryEmit(it)
            return
        }
        val lud16 = eventRepo.getProfileData(pubkey)?.lud16
        if (lud16.isNullOrBlank()) {
            _zapError.tryEmit(uiText(R.string.zap_err_no_lud16))
            return
        }
        val wallet = getWalletProvider()
        if (wallet.hasConnection() && !wallet.isConnected.value) wallet.connect()
        scope.launch {
            _zapInProgress.value = _zapInProgress.value + pubkey
            val result = zapSender.sendZap(
                recipientLud16 = lud16,
                recipientPubkey = pubkey,
                eventId = rumorId,
                amountMsats = amountMsats,
                message = message,
                isAnonymous = isAnonymous,
                isPrivate = false
            )
            _zapInProgress.value = _zapInProgress.value - pubkey
            result.fold(
                onSuccess = { _zapSuccess.tryEmit(pubkey) },
                onFailure = { e ->
                    if (isPaymentInFlight(e)) {
                        _zapSuccess.tryEmit(pubkey)
                    } else {
                        _zapError.tryEmit(zapFailure(e, R.string.zap_failed))
                    }
                }
            )
        }
    }

    /**
     * Returns true if the exception indicates the payment request was sent
     * but we lost the wallet response (e.g. connection drop, cancellation).
     * In this case the payment is likely in-flight and we should NOT show
     * an error to avoid prompting the user to pay again.
     */
    private fun isPaymentInFlight(e: Throwable): Boolean {
        // CancellationException means the coroutine/connection was cancelled
        // after the pay request was already dispatched to the wallet.
        if (e is kotlinx.coroutines.CancellationException) return true
        // Wallet-returned errors (INSUFFICIENT_BALANCE, etc.) are plain Exceptions
        // with the error code in the message — those are real failures.
        return false
    }

    fun publishPollVote(pollEventId: String, optionIds: List<String>) {
        signed.launch { s ->
            val tags = Nip88.buildResponseTags(pollEventId, optionIds).toMutableList()
            if (interfacePrefs.isClientTagEnabled()) {
                tags.add(listOf("client", "Satori"))
            }
            val event = s.signEvent(kind = Nip88.KIND_POLL_RESPONSE, content = "", tags = tags)
            val msg = ClientMessage.event(event)
            // Send to our write relays
            var sent = relayPool.sendToWriteRelays(msg)
            // Also send to the poll's specified relays per NIP-88
            val pollEvent = eventRepo.getEvent(pollEventId)
            if (pollEvent != null) {
                for (url in Nip88.parsePollRelays(pollEvent)) {
                    if (relayPool.sendToRelayOrEphemeral(url, msg)) sent++
                }
            }
            signed.checkSent(sent)
            // Optimistically add to eventRepo so UI updates immediately
            eventRepo.addEvent(event)
        }
    }

    fun sendZapPollVote(
        pollEvent: NostrEvent,
        optionIndex: Int,
        amountMsats: Long,
        message: String = "",
        isAnonymous: Boolean = false
    ) {
        zapsOffMessage()?.let {
            _zapError.tryEmit(it)
            return
        }
        val profileData = eventRepo.getProfileData(pollEvent.pubkey)
        val lud16 = profileData?.lud16
        if (lud16.isNullOrBlank()) {
            _zapError.tryEmit(uiText(R.string.zap_err_no_lud16))
            return
        }
        val wallet = getWalletProvider()
        if (wallet.hasConnection() && !wallet.isConnected.value) {
            wallet.connect()
        }
        scope.launch {
            _zapInProgress.value = _zapInProgress.value + pollEvent.id
            val receiptSubId = subscribeZapReceipt(pollEvent.id)
            val pollOptionTag = listOf("poll_option", optionIndex.toString())
            val result = zapSender.sendZap(
                recipientLud16 = lud16,
                recipientPubkey = pollEvent.pubkey,
                eventId = pollEvent.id,
                amountMsats = amountMsats,
                message = message,
                isAnonymous = isAnonymous,
                extraTags = listOf(pollOptionTag)
            )
            _zapInProgress.value = _zapInProgress.value - pollEvent.id
            result.fold(
                onSuccess = {
                    _zapSuccess.tryEmit(pollEvent.id)
                },
                onFailure = { e ->
                    if (isPaymentInFlight(e)) {
                        _zapSuccess.tryEmit(pollEvent.id)
                    } else {
                        _zapError.tryEmit(zapFailure(e, R.string.zap_poll_vote_failed))
                        relayPool.closeOnAllRelays(receiptSubId)
                    }
                }
            )
        }
    }

    /** What to tell the user when a zap fails: a translated reason for a bad invoice, else the error. */
    private fun zapFailure(e: Throwable, @StringRes fallback: Int): UiText =
        if (e is InvoiceRejectedException) uiText(e.problem.messageRes()) else uiTextOr(e.message, fallback)
}
