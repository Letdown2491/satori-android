package io.github.letdown2491.satori.repo

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import android.util.LruCache
import io.github.letdown2491.satori.nostr.Nip10
import io.github.letdown2491.satori.nostr.Nip22
import io.github.letdown2491.satori.nostr.Nip30
import io.github.letdown2491.satori.nostr.Nip57
import io.github.letdown2491.satori.nostr.Nip69
import io.github.letdown2491.satori.nostr.Nip88
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.FlatNotificationItem
import io.github.letdown2491.satori.nostr.NotificationGroup
import io.github.letdown2491.satori.nostr.NotificationSummary
import io.github.letdown2491.satori.nostr.NotificationType
import io.github.letdown2491.satori.nostr.ZapEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

class NotificationRepository(
    private val context: Context,
    pubkeyHex: String?,
    private val muteRepo: MuteRepository? = null,
    private val eventRepo: EventRepository? = null
) {
    var spamSignals: SpamSignals? = null
    var safetyPrefs: SafetyPreferences? = null
    var contactRepo: ContactRepository? = null
    var extendedNetworkRepo: io.github.letdown2491.satori.repo.ExtendedNetworkRepository? = null

    @Volatile private var currentPubkeyHex: String? = pubkeyHex

    private var prefs: SharedPreferences =
        context.getSharedPreferences("satori_notif_${pubkeyHex ?: "anon"}", Context.MODE_PRIVATE)

    private val seenEvents = LruCache<String, Boolean>(2000)

    /**
     * IDs of the user's own recent events, mirrored from EventRouter.myOwnEventIds.
     * Used as a fallback ownership check when the referenced event has been evicted
     * from the LRU cache (so eventRepo.getEvent() returns null).
     */
    @Volatile var myOwnEventIds: Set<String> = emptySet()

    private val lock = Any()
    private val groupMap = mutableMapOf<String, NotificationGroup>()
    private val zapEventIdsByGroup = mutableMapOf<String, MutableSet<String>>()
    private val rebuildScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val rebuildSignals = Channel<Unit>(Channel.CONFLATED)
    private val rebuildThrottle = RebuildThrottle(REBUILD_MIN_INTERVAL_MS)
    // Guarded by lock. A rebuild publishes only if no newer one has, and only for the
    // account it started with: clear() and reload() start a new epoch.
    private var rebuildEpoch = 0L
    private var rebuildSeq = 0L
    private var publishedSeq = 0L

    private val _notifications = MutableStateFlow<List<NotificationGroup>>(emptyList())
    val notifications: StateFlow<List<NotificationGroup>> = _notifications

    private val flatItems = mutableListOf<FlatNotificationItem>()
    private val flatItemIds = mutableSetOf<String>()
    private val _flatNotifications = MutableStateFlow<List<FlatNotificationItem>>(emptyList())
    val flatNotifications: StateFlow<List<FlatNotificationItem>> = _flatNotifications

    private val _outsideNotifications = MutableStateFlow<List<FlatNotificationItem>>(emptyList())
    /** Notifications from outside your network, which the screen folds into one row (#63). */
    val outsideNotifications: StateFlow<List<FlatNotificationItem>> = _outsideNotifications

    private val _summary24h = MutableStateFlow(NotificationSummary())
    val summary24h: StateFlow<NotificationSummary> = _summary24h

    private val _hasUnread = MutableStateFlow(false)
    val hasUnread: StateFlow<Boolean> = _hasUnread

    private val _zapReceived = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val zapReceived: SharedFlow<Unit> = _zapReceived

    /** In-app sounds only play while the app is in front (#43). */
    private val appIsActive: Boolean get() = io.github.letdown2491.satori.util.Foreground.app.inFront.value

    /** Only play sounds for events created after this timestamp (app start time). */
    @Volatile var soundEligibleAfter: Long = System.currentTimeMillis() / 1000

    @Volatile var isViewing: Boolean = false

    @Volatile private var lastReadTimestamp: Long = prefs.getLong(KEY_LAST_READ, 0L)
    @Volatile private var latestNotifTs: Long = prefs.getLong(KEY_LATEST_NOTIF_TS, 0L)

    private val _replyReceived = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val replyReceived: SharedFlow<Unit> = _replyReceived

    private val _notifReceived = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val notifReceived: SharedFlow<Int> = _notifReceived

    init {
        rebuildScope.launch {
            for (signal in rebuildSignals) {
                // One frame is enough to coalesce bursts from a single relay batch without
                // making single notifications feel slow. During a large load, rebuilds are
                // spaced out further. A signal that arrives meanwhile stays in the channel,
                // so the last change always gets its own rebuild.
                delay(16)
                val wait = rebuildThrottle.waitBefore(System.currentTimeMillis())
                if (wait > 0) delay(wait)
                while (rebuildSignals.tryReceive().isSuccess) { /* drain */ }
                rebuildThrottle.ran(System.currentTimeMillis())
                rebuildSortedList()
            }
        }
    }

    fun shutdown() {
        rebuildScope.cancel()
    }

    fun getLatestNotifTimestamp(): Long? = if (latestNotifTs > 0) latestNotifTs else null

    /**
     * Add a group chat reply (kind 9) as a reply notification.
     * Called from GroupListViewModel when a kind 9 message with a q-tag reply targets one of our messages.
     */
    fun addGroupChatReply(event: NostrEvent, myPubkey: String, replyToId: String, groupId: String) {
        if (event.pubkey == myPubkey) return
        if (muteRepo?.isBlocked(event.pubkey) == true) return
        synchronized(lock) {
            if (seenEvents.get(event.id) != null) return
            seenEvents.put(event.id, true)
            if (event.created_at > latestNotifTs) {
                latestNotifTs = event.created_at
                prefs.edit { putLong(KEY_LATEST_NOTIF_TS, event.created_at) }
            }

            val key = "reply:${event.id}"
            groupMap[key] = NotificationGroup.ReplyNotification(
                groupId = key,
                senderPubkey = event.pubkey,
                replyEventId = event.id,
                referencedEventId = replyToId,
                referencedEventHints = emptyList(),
                latestTimestamp = event.created_at
            )

            val flatReplyId = "reply:${event.id}"
            if (flatItemIds.add(flatReplyId)) {
                flatItems.add(FlatNotificationItem(
                    id = flatReplyId,
                    type = NotificationType.REPLY,
                    actorPubkey = event.pubkey,
                    referencedEventId = replyToId,
                    timestamp = event.created_at,
                    replyEventId = event.id,
                    groupChatId = groupId
                ))
            }

            if (event.created_at > lastReadTimestamp) {
                if (isViewing) {
                    lastReadTimestamp = event.created_at
                    prefs.edit { putLong(KEY_LAST_READ, event.created_at) }
                } else {
                    _hasUnread.value = true
                }
                if (event.created_at >= soundEligibleAfter && appIsActive) {
                    _replyReceived.tryEmit(Unit)
                }
            }
            scheduleRebuildSortedList()
        }
    }

    fun addEvent(event: NostrEvent, myPubkey: String, replyToMyEvent: Boolean = false, source: String = "") {
        // Reject events whose target pubkey does not match the active account.
        // Catches stale in-flight coroutines (e.g. ObjectBox seeding) that captured
        // a pubkey from a previous account and are still running after a switch.
        val currentOwner = currentPubkeyHex
        if (currentOwner != null && myPubkey != currentOwner) {
            if (DiagnosticLogger.isEnabled) {
                DiagnosticLogger.log("NOTIF", "REJECTED:stale_pubkey id=${event.id.take(12)} " +
                    "kind=${event.kind} myPubkey=${myPubkey.take(8)} currentOwner=${currentOwner.take(8)} source=$source")
            }
            return
        }
        if (event.pubkey == myPubkey) return
        // Defense-in-depth: reject events from blocked users even if the caller forgot to check.
        // For zap receipts, event.pubkey is the lightning service — check the actual zapper too.
        if (muteRepo?.isBlocked(event.pubkey) == true) return
        if (event.kind == 9735) {
            val zapperPubkey = eventRepo?.resolveZapSender(event)?.first
            if (zapperPubkey != null && muteRepo?.isBlocked(zapperPubkey) == true) return
        }
        if (safetyPrefs?.wotFilterEnabled?.value == true) {
            val netRepo = extendedNetworkRepo
            if (netRepo != null && netRepo.isNetworkReady()) {
                val pubkeyToCheck = if (event.kind == 9735) {
                    eventRepo?.resolveZapSender(event)?.first ?: event.pubkey
                } else event.pubkey
                if (!netRepo.isInQualifiedNetwork(pubkeyToCheck)) return
            }
        }
        val hasPTag = event.tags.any { it.size >= 2 && it[0] == "p" && it[1] == myPubkey }
        // Kind 6 reposts may omit the p-tag; callers must pre-filter kind 6 ownership.
        // replyToMyEvent bypasses p-tag check for kind 1 / 1111 replies found via e-tag subscription.
        if (!hasPTag && event.kind != 6 && event.kind != Nip88.KIND_POLL_RESPONSE &&
            !(replyToMyEvent && (event.kind == 1 || event.kind == Nip22.KIND_COMMENT))) {
            if (DiagnosticLogger.isEnabled) {
                DiagnosticLogger.log("NOTIF", "REJECTED:no_ptag id=${event.id.take(12)} kind=${event.kind} " +
                    "pubkey=${event.pubkey.take(8)} myPubkey=${myPubkey.take(8)} source=$source " +
                    "hasPTag=false replyToMyEvent=$replyToMyEvent")
            }
            return
        }
        // Kind 1018 poll votes: only notify if the poll is ours
        if (event.kind == Nip88.KIND_POLL_RESPONSE) {
            val pollId = Nip88.getPollEventId(event)
            val pollEvent = pollId?.let { eventRepo?.getEvent(it) }
            if (pollEvent == null || pollEvent.pubkey != myPubkey) return
        }
        // Reactions, reposts, and zaps: only notify if the referenced event is ours.
        // A p-tag on these events can come from thread inheritance (the original note
        // being reacted to was in a thread the user participated in), so a p-tag match
        // alone is not sufficient.
        // If the referenced event is cached we can check authorship directly. If it has
        // been evicted from the LRU cache, we fall back to myOwnEventIds (the set of IDs
        // used to build the notif-replies-etag subscription) — if the ID is not there
        // either, we reject rather than risk a false positive.
        if (event.kind == 6 || event.kind == 7 || event.kind == 9735) {
            val referencedId = event.tags.lastOrNull { it.size >= 2 && it[0] == "e" }?.get(1)
            val referencedEvent = referencedId?.let { eventRepo?.getEvent(it) }
            val isOwnEvent = when {
                referencedEvent != null -> referencedEvent.pubkey == myPubkey
                referencedId != null -> referencedId in myOwnEventIds
                // No e-tag: profile/DM zap addressed directly to us via p-tag.
                // The relay subscription already filtered by p-tag = myPubkey so this is safe.
                else -> event.kind == 9735 && event.tags.any { it.size >= 2 && it[0] == "p" && it[1] == myPubkey }
            }
            if (!isOwnEvent) {
                if (DiagnosticLogger.isEnabled) {
                    val refOwner = referencedEvent?.pubkey?.take(8) ?: if (referencedId != null) "not_cached" else "no_ref"
                    DiagnosticLogger.log("NOTIF", "REJECTED:not_our_event id=${event.id.take(12)} kind=${event.kind} " +
                        "refId=${referencedId?.take(12)} refOwner=$refOwner source=$source")
                }
                return
            }
        }

        // Spam checks run before taking the lock, which main-thread callers wait on.
        if (event.kind == 1 || event.kind == Nip22.KIND_COMMENT) {
            val spam = spamSignals?.check(event)
            if (spam != null) {
                if (DiagnosticLogger.isEnabled) {
                    DiagnosticLogger.log("NOTIF", "REJECTED:spam_$spam id=${event.id.take(12)} pubkey=${event.pubkey.take(8)} source=$source")
                }
                return
            }
        }

        // Someone outside your network waits behind a row, so they don't light the dot or
        // make a sound either. Zaps and group chats always do, as in NotificationListBuilder.
        val quiet = event.kind in FOLDABLE_KINDS && event.tags.none { it.size >= 2 && it[0] == "h" } &&
            isOutsideNetwork(event.pubkey)

        synchronized(lock) {
            // Atomic check-then-put inside lock to prevent race when the same
            // event arrives from multiple relays concurrently (e.g. user-engage
            // subscriptions bypass RelayPool dedup).
            if (seenEvents.get(event.id) != null) return
            seenEvents.put(event.id, true)
            if (event.created_at > latestNotifTs) {
                latestNotifTs = event.created_at
                prefs.edit { putLong(KEY_LATEST_NOTIF_TS, event.created_at) }
            }

            val threadRoot = resolveThreadRoot(event)
            if (threadRoot != null && muteRepo?.isThreadMuted(threadRoot) == true) return

            val merged = when (event.kind) {
                6 -> mergeRepost(event)
                7 -> mergeReaction(event)
                1, Nip22.KIND_COMMENT -> mergeKind1(event)
                9735 -> mergeZap(event)
                Nip88.KIND_POLL_RESPONSE -> mergeVote(event)
                else -> false
            }
            if (!merged) return

            if (DiagnosticLogger.isEnabled) {
                val ownershipStatus = if (event.kind in intArrayOf(6, 7, 9735)) {
                    val refId = event.tags.lastOrNull { it.size >= 2 && it[0] == "e" }?.get(1)
                    val refEvent = refId?.let { eventRepo?.getEvent(it) }
                    when {
                        refEvent?.pubkey == myPubkey -> "cached_ours"
                        refEvent != null -> "cached_others"
                        refId != null && refId in myOwnEventIds -> "fallback_ours"
                        else -> "not_cached"
                    }
                } else "n/a"
                val logMsg = "ACCEPTED id=${event.id.take(12)} kind=${event.kind} " +
                    "pubkey=${event.pubkey.take(8)} source=$source " +
                    "hasPTag=$hasPTag ownership=$ownershipStatus"
                DiagnosticLogger.log("NOTIF", logMsg)
                if (!hasPTag) {
                    DiagnosticLogger.log("CANARY", "accepted_without_ptag id=${event.id.take(12)} " +
                        "kind=${event.kind} source=$source replyToMyEvent=$replyToMyEvent")
                }
            }

            if (!quiet && event.created_at > lastReadTimestamp) {
                if (isViewing) {
                    lastReadTimestamp = event.created_at
                    prefs.edit { putLong(KEY_LAST_READ, event.created_at) }
                } else {
                    _hasUnread.value = true
                }
                if (event.created_at >= soundEligibleAfter && appIsActive) {
                    when (event.kind) {
                        9735 -> _zapReceived.tryEmit(Unit)
                        1, Nip22.KIND_COMMENT -> {
                            // Replies get the ICQ flower effect; quotes/mentions get generic blip
                            val isQuote = event.tags.any { it.size >= 2 && it[0] == "q" }
                            val isReply = !isQuote && Nip10.getReplyTarget(event) != null
                            if (isReply) _replyReceived.tryEmit(Unit)
                            else _notifReceived.tryEmit(event.kind)
                        }
                        else -> _notifReceived.tryEmit(event.kind)
                    }
                }
            }
            scheduleRebuildSortedList()
        }
    }

    fun markRead() {
        _hasUnread.value = false
        val latestTimestamp = _notifications.value.firstOrNull()?.latestTimestamp ?: return
        if (latestTimestamp > lastReadTimestamp) {
            lastReadTimestamp = latestTimestamp
            prefs.edit { putLong(KEY_LAST_READ, latestTimestamp) }
        }
    }

    fun clear(clearPersisted: Boolean = false) {
        synchronized(lock) {
            rebuildEpoch++
            seenEvents.evictAll()
            groupMap.clear()
            zapEventIdsByGroup.clear()
            flatItems.clear()
            flatItemIds.clear()
            _notifications.value = emptyList()
            _flatNotifications.value = emptyList()
            _outsideNotifications.value = emptyList()
            _summary24h.value = NotificationSummary()
            _hasUnread.value = false
            soundEligibleAfter = System.currentTimeMillis() / 1000
            myOwnEventIds = emptySet()
            if (clearPersisted) {
                prefs.edit { clear() }
                lastReadTimestamp = 0L
                latestNotifTs = 0L
            }
        }
        // DO NOT reset latestNotifTs or wipe prefs here — `prefs` may still
        // point to the outgoing account during switch. `reload()` re-points
        // prefs and re-reads these timestamps from the correct file.
    }

    /** Re-keys the repository to a new account: wipes in-memory state and
     *  re-points `prefs` to the new account's file. */
    fun reload(newPubkeyHex: String?) {
        clear()
        synchronized(lock) {
            rebuildEpoch++
            currentPubkeyHex = newPubkeyHex
            prefs = context.getSharedPreferences("satori_notif_${newPubkeyHex ?: "anon"}", Context.MODE_PRIVATE)
            @Suppress("ktlint:standard:property-naming")
            lastReadTimestamp = prefs.getLong("last_read_timestamp", 0L)
            @Suppress("ktlint:standard:property-naming")
            latestNotifTs = prefs.getLong("latest_notif_ts", 0L)
        }
    }

    fun purgeUser(pubkey: String) = synchronized(lock) {
        val toRemove = mutableListOf<String>()
        val toUpdate = mutableMapOf<String, NotificationGroup>()

        for ((key, group) in groupMap) {
            when (group) {
                is NotificationGroup.ReactionGroup -> {
                    val filtered = group.reactions.mapValues { (_, pks) -> pks.filter { it != pubkey } }
                        .filter { it.value.isNotEmpty() }
                    val filteredZaps = group.zapEntries.filter { it.pubkey != pubkey }
                    if (filtered.isEmpty() && filteredZaps.isEmpty()) toRemove.add(key)
                    else toUpdate[key] = group.copy(
                        reactions = filtered,
                        reactionTimestamps = group.reactionTimestamps - pubkey,
                        zapEntries = filteredZaps
                    )
                }
                is NotificationGroup.ReplyNotification -> {
                    if (group.senderPubkey == pubkey) toRemove.add(key)
                }
                is NotificationGroup.QuoteNotification -> {
                    if (group.senderPubkey == pubkey) toRemove.add(key)
                }
                is NotificationGroup.MentionNotification -> {
                    if (group.senderPubkey == pubkey) toRemove.add(key)
                }
            }
        }

        toRemove.forEach { groupMap.remove(it) }
        toUpdate.forEach { (k, v) -> groupMap[k] = v }
        val rowsRemoved = flatItems.removeAll { item ->
            if (item.actorPubkey == pubkey) { flatItemIds.remove(item.id); true } else false
        }
        if (rowsRemoved || toRemove.isNotEmpty() || toUpdate.isNotEmpty()) {
            scheduleRebuildSortedList()
        }
    }

    fun refreshSplits() = rebuildSortedList()

    private fun isOutsideNetwork(pubkey: String): Boolean = eventRepo?.startsFolded(pubkey) == true

    /**
     * Who starts folded may have changed: the trust graph finished, or the setting, your follows
     * or the people marked as not spam did. Sorts the list again, and puts the dot out if it was
     * only lit for people who are folded now.
     */
    fun onFoldRulesChanged() {
        synchronized(lock) {
            if (_hasUnread.value && flatItems.none {
                    it.timestamp > lastReadTimestamp &&
                        !NotificationListBuilder.startsFolded(it, ::isOutsideNetwork)
                }
            ) _hasUnread.value = false
        }
        scheduleRebuildSortedList()
    }

    private fun scheduleRebuildSortedList() {
        rebuildSignals.trySend(Unit)
    }

    /**
     * Copies the groups under the lock, then sorts and filters them without it, so new
     * notifications aren't held up by a rebuild.
     */
    private fun rebuildSortedList() {
        val epoch: Long
        val seq: Long
        val groups: List<NotificationGroup>
        val flat: List<FlatNotificationItem>
        synchronized(lock) {
            epoch = rebuildEpoch
            seq = ++rebuildSeq
            groups = groupMap.values.toList()
            flat = flatItems.toList()
        }
        val built = NotificationListBuilder.build(
            groups, flat, System.currentTimeMillis() / 1000, isOutside = ::isOutsideNetwork
        ) {
            muteRepo?.isBlocked(it) == true
        }
        synchronized(lock) {
            if (epoch != rebuildEpoch || seq <= publishedSeq) return
            publishedSeq = seq
            _notifications.value = built.groups
            _flatNotifications.value = built.flat
            _outsideNotifications.value = built.outside
            _summary24h.value = built.summary
        }
    }

    private fun mergeReaction(event: NostrEvent): Boolean {
        val emoji = event.content.ifBlank { "❤️" }
        val eTag = event.tags.lastOrNull { it.size >= 2 && it[0] == "e" } ?: return false
        val referencedId = eTag[1]
        val eTagHint = eTag.getOrNull(2)?.takeIf { it.startsWith("wss://") || it.startsWith("ws://") }
        val key = "reactions:$referencedId"
        val existing = groupMap[key] as? NotificationGroup.ReactionGroup

        // Extract custom emoji URLs from event tags
        val eventEmojiUrls = Nip30.parseEmojiTags(event)

        if (existing != null) {
            val currentPubkeys = existing.reactions[emoji] ?: emptyList()
            if (event.pubkey in currentPubkeys) return false
            val updatedReactions = existing.reactions.toMutableMap()
            updatedReactions[emoji] = currentPubkeys + event.pubkey
            val updatedTimestamps = existing.reactionTimestamps.toMutableMap()
            updatedTimestamps[event.pubkey] = event.created_at
            val updatedEmojiUrls = if (eventEmojiUrls.isNotEmpty()) {
                existing.emojiUrls + eventEmojiUrls.map { (k, v) -> ":$k:" to v }
            } else existing.emojiUrls
            groupMap[key] = existing.copy(
                reactions = updatedReactions,
                reactionTimestamps = updatedTimestamps,
                emojiUrls = updatedEmojiUrls,
                latestTimestamp = maxOf(existing.latestTimestamp, event.created_at)
            )
        } else {
            val emojiUrls = eventEmojiUrls.map { (k, v) -> ":$k:" to v }.toMap()
            groupMap[key] = NotificationGroup.ReactionGroup(
                groupId = key,
                referencedEventId = referencedId,
                reactions = mapOf(emoji to listOf(event.pubkey)),
                reactionTimestamps = mapOf(event.pubkey to event.created_at),
                emojiUrls = emojiUrls,
                relayHints = listOfNotNull(eTagHint),
                latestTimestamp = event.created_at
            )
        }

        val shortcode = Nip30.shortcodeRegex.matchEntire(emoji)?.groupValues?.get(1)
        val flatEmojiUrl = eventEmojiUrls[shortcode ?: ""]
        val groupChatId = event.tags.firstOrNull { it.size >= 2 && it[0] == "h" }?.get(1)
        val flatId = "reaction:${referencedId}:${event.pubkey}:${emoji.hashCode()}"
        if (flatItemIds.add(flatId)) {
            flatItems.add(FlatNotificationItem(
                id = flatId,
                type = NotificationType.REACTION,
                actorPubkey = event.pubkey,
                referencedEventId = referencedId,
                timestamp = event.created_at,
                emoji = emoji,
                emojiUrl = flatEmojiUrl,
                isPrivateReaction = eventRepo?.isPrivate(event.id) == true,
                groupChatId = groupChatId
            ))
        }

        return true
    }

    private fun mergeZap(event: NostrEvent): Boolean {
        val amount = Nip57.getZapAmountSats(event)
        if (amount <= 0) return false
        val (zapperPubkey, message) = eventRepo?.resolveZapSender(event) ?: (null to "")
        if (zapperPubkey == null) return false
        val zapETag = event.tags.firstOrNull { it.size >= 2 && it[0] == "e" }
            ?: return mergeProfileZap(event, zapperPubkey, amount)
        val referencedId = zapETag[1]
        val zapHint = zapETag.getOrNull(2)?.takeIf { it.startsWith("wss://") || it.startsWith("ws://") }
        val key = "reactions:$referencedId"
        // Secondary dedup: guard against LRU eviction in seenEvents allowing
        // the same 9735 event to be re-processed on periodic refresh cycles.
        val zapEventIds = zapEventIdsByGroup.getOrPut(key) { mutableSetOf() }
        if (!zapEventIds.add(event.id)) return false
        val isPrivate = Nip57.isPrivateZap(event)
        val entry = ZapEntry(pubkey = zapperPubkey, sats = amount, message = message, createdAt = event.created_at, receiptEventId = event.id, isPrivate = isPrivate)
        val emoji = NotificationGroup.ZAP_EMOJI
        val existing = groupMap[key] as? NotificationGroup.ReactionGroup

        if (existing != null) {
            val currentPubkeys = existing.reactions[emoji] ?: emptyList()
            val updatedReactions = existing.reactions.toMutableMap()
            if (zapperPubkey !in currentPubkeys) {
                updatedReactions[emoji] = currentPubkeys + zapperPubkey
            }
            val updatedTimestamps = existing.reactionTimestamps.toMutableMap()
            updatedTimestamps[zapperPubkey] = event.created_at
            groupMap[key] = existing.copy(
                reactions = updatedReactions,
                reactionTimestamps = updatedTimestamps,
                zapEntries = existing.zapEntries + entry,
                latestTimestamp = maxOf(existing.latestTimestamp, event.created_at)
            )
        } else {
            groupMap[key] = NotificationGroup.ReactionGroup(
                groupId = key,
                referencedEventId = referencedId,
                reactions = mapOf(emoji to listOf(zapperPubkey)),
                reactionTimestamps = mapOf(zapperPubkey to event.created_at),
                zapEntries = listOf(entry),
                relayHints = listOfNotNull(zapHint),
                latestTimestamp = event.created_at
            )
        }

        val groupChatId = event.tags.firstOrNull { it.size >= 2 && it[0] == "h" }?.get(1)
        // Check if this zap is a vote on a kind 6969 zap poll
        val referencedEvent = eventRepo?.getEvent(referencedId)
        val zapPollOptionIndex = if (referencedEvent?.kind == Nip69.KIND_ZAP_POLL) {
            Nip69.getZapPollOptionFromZapReceipt(event)
        } else null
        val flatZapId = "zap:${event.id}"
        if (flatItemIds.add(flatZapId)) {
            flatItems.add(FlatNotificationItem(
                id = flatZapId,
                type = NotificationType.ZAP,
                actorPubkey = zapperPubkey,
                referencedEventId = referencedId,
                timestamp = event.created_at,
                zapSats = amount,
                zapMessage = message,
                isPrivateZap = isPrivate,
                groupChatId = groupChatId,
                zapPollOptionIndex = zapPollOptionIndex
            ))
        }

        return true
    }

    /**
     * Adds a zap in Scruple eCash. Call it only once the money is in the wallet, because until then
     * nothing shows that the zap is real.
     */
    fun addScrupleZap(event: NostrEvent, sender: String, postId: String?, grains: Long, message: String, myPubkey: String) {
        val owner = currentPubkeyHex
        if (owner != null && myPubkey != owner) return
        if (sender == myPubkey || muteRepo?.isBlocked(sender) == true) return
        if (safetyPrefs?.wotFilterEnabled?.value == true) {
            val network = extendedNetworkRepo
            if (network != null && network.isNetworkReady() && !network.isInQualifiedNetwork(sender)) return
        }
        if (postId != null && muteRepo?.isThreadMuted(threadOf(postId)) == true) return
        // The sender names the post, so check it's really ours if we know it.
        val aboutMyPost = postId != null && (eventRepo?.getEvent(postId)?.pubkey ?: myPubkey) == myPubkey
        synchronized(lock) {
            if (seenEvents.get(event.id) != null) return
            seenEvents.put(event.id, true)
            val id = "scruplezap:${event.id}"
            if (!flatItemIds.add(id)) return
            // A date in the future would hide what comes after it.
            val at = minOf(event.created_at, System.currentTimeMillis() / 1000)
            flatItems.add(FlatNotificationItem(
                id = id,
                type = if (aboutMyPost) NotificationType.ZAP else NotificationType.PROFILE_ZAP,
                actorPubkey = sender,
                referencedEventId = postId.takeIf { aboutMyPost } ?: myPubkey,
                timestamp = at,
                zapGrains = grains,
                zapMessage = message
            ))
            if (at > lastReadTimestamp) {
                if (isViewing) {
                    lastReadTimestamp = at
                    prefs.edit { putLong(KEY_LAST_READ, at) }
                } else {
                    _hasUnread.value = true
                }
                if (at >= soundEligibleAfter && appIsActive) _zapReceived.tryEmit(Unit)
            }
            scheduleRebuildSortedList()
        }
    }

    private fun mergeProfileZap(event: NostrEvent, zapperPubkey: String, amount: Long): Boolean {
        val message = eventRepo?.resolveZapSender(event)?.second ?: Nip57.getZapMessage(event)
        val recipientPubkey = event.tags.firstOrNull { it.size >= 2 && it[0] == "p" }?.get(1) ?: return false
        val flatZapId = "profilezap:${event.id}"
        if (flatItemIds.add(flatZapId)) {
            flatItems.add(FlatNotificationItem(
                id = flatZapId,
                type = NotificationType.PROFILE_ZAP,
                actorPubkey = zapperPubkey,
                referencedEventId = recipientPubkey,
                timestamp = event.created_at,
                zapSats = amount,
                zapMessage = message
            ))
        }
        return true
    }

    private fun mergeKind1(event: NostrEvent): Boolean {
        val quotedId = event.tags.firstOrNull { it.size >= 2 && it[0] == "q" }?.get(1)
        if (quotedId != null) return mergeQuote(event, quotedId)

        val replyResult = Nip10.getReplyTargetWithHint(event)
        if (replyResult != null) return mergeReply(event, replyResult.first, replyResult.second)

        return mergeMention(event)
    }

    private fun mergeReply(event: NostrEvent, replyTarget: String, replyTargetHint: String?): Boolean {
        val key = "reply:${event.id}"
        val hints = listOfNotNull(replyTargetHint)
        groupMap[key] = NotificationGroup.ReplyNotification(
            groupId = key,
            senderPubkey = event.pubkey,
            replyEventId = event.id,
            referencedEventId = replyTarget,
            referencedEventHints = hints,
            latestTimestamp = event.created_at
        )

        val groupChatId = event.tags.firstOrNull { it.size >= 2 && it[0] == "h" }?.get(1)
        val flatReplyId = "reply:${event.id}"
        if (flatItemIds.add(flatReplyId)) {
            flatItems.add(FlatNotificationItem(
                id = flatReplyId,
                type = NotificationType.REPLY,
                actorPubkey = event.pubkey,
                referencedEventId = replyTarget,
                timestamp = event.created_at,
                replyEventId = event.id,
                isPrivateReply = eventRepo?.isPrivate(event.id) == true,
                groupChatId = groupChatId
            ))
        }

        return true
    }

    private fun mergeQuote(event: NostrEvent, quotedEventId: String): Boolean {
        val key = "quote:${event.id}"
        val qTag = event.tags.firstOrNull { it.size >= 2 && it[0] == "q" && it[1] == quotedEventId }
        val hint = qTag?.getOrNull(2)?.takeIf { it.startsWith("wss://") || it.startsWith("ws://") }
        groupMap[key] = NotificationGroup.QuoteNotification(
            groupId = key,
            senderPubkey = event.pubkey,
            quoteEventId = event.id,
            relayHints = listOfNotNull(hint),
            latestTimestamp = event.created_at
        )

        val flatQuoteId = "quote:${event.id}"
        if (flatItemIds.add(flatQuoteId)) {
            flatItems.add(FlatNotificationItem(
                id = flatQuoteId,
                type = NotificationType.QUOTE,
                actorPubkey = event.pubkey,
                referencedEventId = quotedEventId,
                timestamp = event.created_at,
                quoteEventId = event.id
            ))
        }

        return true
    }

    private fun mergeMention(event: NostrEvent): Boolean {
        val key = "mention:${event.id}"
        groupMap[key] = NotificationGroup.MentionNotification(
            groupId = key,
            senderPubkey = event.pubkey,
            eventId = event.id,
            latestTimestamp = event.created_at
        )

        val flatMentionId = "mention:${event.id}"
        if (flatItemIds.add(flatMentionId)) {
            flatItems.add(FlatNotificationItem(
                id = flatMentionId,
                type = NotificationType.MENTION,
                actorPubkey = event.pubkey,
                referencedEventId = event.id,
                timestamp = event.created_at
            ))
        }

        return true
    }

    private fun mergeRepost(event: NostrEvent): Boolean {
        val eTag = event.tags.lastOrNull { it.size >= 2 && it[0] == "e" } ?: return false
        val repostedId = eTag[1]
        val eTagHint = eTag.getOrNull(2)?.takeIf { it.startsWith("wss://") || it.startsWith("ws://") }
        val key = "reactions:$repostedId"
        val emoji = NotificationGroup.REPOST_EMOJI
        val existing = groupMap[key] as? NotificationGroup.ReactionGroup

        if (existing != null) {
            val currentPubkeys = existing.reactions[emoji] ?: emptyList()
            if (event.pubkey in currentPubkeys) return false
            val updatedReactions = existing.reactions.toMutableMap()
            updatedReactions[emoji] = currentPubkeys + event.pubkey
            val updatedTimestamps = existing.reactionTimestamps.toMutableMap()
            updatedTimestamps[event.pubkey] = event.created_at
            groupMap[key] = existing.copy(
                reactions = updatedReactions,
                reactionTimestamps = updatedTimestamps,
                latestTimestamp = maxOf(existing.latestTimestamp, event.created_at)
            )
        } else {
            groupMap[key] = NotificationGroup.ReactionGroup(
                groupId = key,
                referencedEventId = repostedId,
                reactions = mapOf(emoji to listOf(event.pubkey)),
                reactionTimestamps = mapOf(event.pubkey to event.created_at),
                relayHints = listOfNotNull(eTagHint),
                latestTimestamp = event.created_at
            )
        }

        val flatRepostId = "repost:${repostedId}:${event.pubkey}"
        if (flatItemIds.add(flatRepostId)) {
            flatItems.add(FlatNotificationItem(
                id = flatRepostId,
                type = NotificationType.REPOST,
                actorPubkey = event.pubkey,
                referencedEventId = repostedId,
                timestamp = event.created_at
            ))
        }

        return true
    }

    private fun mergeVote(event: NostrEvent): Boolean {
        val pollEventId = Nip88.getPollEventId(event) ?: return false
        val optionIds = Nip88.getResponseOptionIds(event)
        if (optionIds.isEmpty()) return false

        val flatVoteId = "vote:${event.id}"
        if (flatItemIds.add(flatVoteId)) {
            flatItems.add(FlatNotificationItem(
                id = flatVoteId,
                type = NotificationType.VOTE,
                actorPubkey = event.pubkey,
                referencedEventId = pollEventId,
                timestamp = event.created_at,
                voteOptionIds = optionIds
            ))
        }

        return true
    }

    /** Returns all event IDs that are rendered as PostCards in the notifications UI. */
    fun getAllPostCardEventIds(): List<String> = synchronized(lock) {
        groupMap.values.map { group ->
            when (group) {
                is NotificationGroup.ReactionGroup -> group.referencedEventId
                is NotificationGroup.ReplyNotification -> group.replyEventId
                is NotificationGroup.QuoteNotification -> group.quoteEventId
                is NotificationGroup.MentionNotification -> group.eventId
            }
        }.distinct()
    }

    fun purgeThread(rootEventId: String) = synchronized(lock) {
        val toRemove = mutableListOf<String>()
        for ((key, group) in groupMap) {
            val root = when (group) {
                is NotificationGroup.ReactionGroup -> {
                    val referenced = eventRepo?.getEvent(group.referencedEventId)
                    if (referenced != null) Nip10.getRootId(referenced) ?: referenced.id
                    else group.referencedEventId
                }
                is NotificationGroup.ReplyNotification -> {
                    val replyEvent = eventRepo?.getEvent(group.replyEventId)
                    if (replyEvent != null) Nip10.getRootId(replyEvent) ?: Nip10.getReplyTarget(replyEvent) ?: replyEvent.id
                    else group.referencedEventId ?: group.replyEventId
                }
                is NotificationGroup.QuoteNotification -> {
                    val quoteEvent = eventRepo?.getEvent(group.quoteEventId)
                    if (quoteEvent != null) Nip10.getRootId(quoteEvent) ?: quoteEvent.id else null
                }
                is NotificationGroup.MentionNotification -> {
                    val mentionEvent = eventRepo?.getEvent(group.eventId)
                    if (mentionEvent != null) Nip10.getRootId(mentionEvent) ?: mentionEvent.id else null
                }
            }
            if (root == rootEventId) toRemove.add(key)
        }
        toRemove.forEach { groupMap.remove(it) }
        // Some rows, such as Scruple zaps, have no group.
        val rowsRemoved = flatItems.removeAll { item ->
            if (threadOf(item.referencedEventId) == rootEventId) { flatItemIds.remove(item.id); true } else false
        }
        if (rowsRemoved || toRemove.isNotEmpty()) scheduleRebuildSortedList()
    }

    /** The first post of the thread [eventId] is in, or [eventId] itself if that isn't known. */
    private fun threadOf(eventId: String): String =
        eventRepo?.getEvent(eventId)?.let { Nip10.getRootId(it) } ?: eventId

    private fun resolveThreadRoot(event: NostrEvent): String? {
        return when (event.kind) {
            1 -> Nip10.getRootId(event) ?: Nip10.getReplyTarget(event)
            // NIP-22 replies-to-comments reference the thread root only via
            // uppercase E scope (lowercase e names the parent comment).
            Nip22.KIND_COMMENT -> Nip22.getRootScopeId(event)
                ?: Nip10.getRootId(event) ?: Nip10.getReplyTarget(event)
            7 -> {
                val refId = event.tags.lastOrNull { it.size >= 2 && it[0] == "e" }?.get(1)
                    ?: return null
                val refEvent = eventRepo?.getEvent(refId)
                if (refEvent != null) Nip10.getRootId(refEvent) ?: refId else refId
            }
            6 -> {
                val refId = event.tags.lastOrNull { it.size >= 2 && it[0] == "e" }?.get(1)
                    ?: return null
                val refEvent = eventRepo?.getEvent(refId)
                if (refEvent != null) Nip10.getRootId(refEvent) ?: refId else refId
            }
            9735 -> {
                val refId = Nip57.getZappedEventId(event) ?: return null
                val refEvent = eventRepo?.getEvent(refId)
                if (refEvent != null) Nip10.getRootId(refEvent) ?: refId else refId
            }
            else -> null
        }
    }

    fun getSeenEventsSize(): Int = seenEvents.size()

    companion object {
        /** Notes, reposts, reactions and comments: what folds from outside your network. */
        private val FOLDABLE_KINDS = setOf(1, 6, 7, Nip22.KIND_COMMENT)
        private const val KEY_LAST_READ = "last_read_timestamp"
        private const val KEY_LATEST_NOTIF_TS = "latest_notif_ts"
        private const val REBUILD_MIN_INTERVAL_MS = 250L
    }
}
