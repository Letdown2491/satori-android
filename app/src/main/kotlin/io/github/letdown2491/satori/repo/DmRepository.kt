package io.github.letdown2491.satori.repo

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import android.util.LruCache
import io.github.letdown2491.satori.db.DmStore
import io.github.letdown2491.satori.nostr.DmConversation
import io.github.letdown2491.satori.nostr.DmMessage
import io.github.letdown2491.satori.nostr.DmReaction
import io.github.letdown2491.satori.nostr.DmZap
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.wipe
import io.github.letdown2491.satori.nostr.FlatNotificationItem
import io.github.letdown2491.satori.nostr.NotificationType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class DmRepository(
    private val context: Context? = null,
    pubkeyHex: String? = null,
    private val persistence: DmStore? = null
) {

    companion object {
        /**
         * Stable conversation key computed from all participant pubkeys (including the
         * local user's own pubkey). Sort + join so the same set always produces the same key.
         */
        fun conversationKey(participants: List<String>): String =
            participants.toSortedSet().joinToString(",")
    }

    /** Only changed while holding [lock]. */
    @Volatile private var myPubkey: String? = pubkeyHex
    /** False for anonymous sessions, whose messages only stay in memory. */
    @Volatile private var savesMessages = true
    @Volatile private var accountGeneration = 0L
    private var prefs: SharedPreferences? =
        context?.getSharedPreferences("satori_dm_${pubkeyHex ?: "anon"}", Context.MODE_PRIVATE)
    private var lastReadDmTimestamp: Long = prefs?.getLong("last_read_dm", 0L) ?: 0L
    private var latestGiftWrapTs: Long = prefs?.getLong("latest_gwrap_ts", 0L) ?: 0L
    private val lock = Any()
    // No LRU eviction — DM conversations must never be silently dropped since there's no
    // persistence layer to recover them from, and seenEvents dedup blocks re-delivery.
    private val conversations = ConcurrentHashMap<String, MutableList<DmMessage>>()
    // Stores known participants for conversations (needed for empty group convos before first message)
    private val conversationParticipants = ConcurrentHashMap<String, List<String>>()
    private val conversationKeyCache = object : LruCache<String, ByteArray>(200) {
        override fun entryRemoved(evicted: Boolean, key: String?, oldValue: ByteArray?, newValue: ByteArray?) {
            oldValue?.wipe()
        }
    }
    // Maps giftWrapId → messageId so we can merge relay URLs on duplicate receipt
    private val seenGiftWraps = ConcurrentHashMap<String, String>()
    // Maps rumorId → (convKey, msgId) for associating 9735 receipts with DM messages
    private val rumorIdIndex = ConcurrentHashMap<String, Pair<String, String>>()
    private val dmRelayCache = LruCache<String, List<String>>(200)

    // Waiting for a signer app, which decrypts them one at a time
    private val giftWrapQueue = GiftWrapQueue(pubkeyHex)

    private val _conversationList = MutableStateFlow<List<DmConversation>>(emptyList())
    val conversationList: StateFlow<List<DmConversation>> = _conversationList

    private val _hasUnreadDms = MutableStateFlow(false)
    val hasUnreadDms: StateFlow<Boolean> = _hasUnreadDms

    /** Number of gift wraps waiting to be decrypted (remote signer mode). */
    val pendingDecryptCount: StateFlow<Int> = giftWrapQueue.count

    /** True while any coroutine is actively decrypting pending gift wraps. */
    val decrypting: StateFlow<Boolean> = giftWrapQueue.decrypting

    /** Only play sounds for DMs created after this timestamp (set at subscription time). */
    @Volatile var soundEligibleAfter: Long = System.currentTimeMillis() / 1000

    /** In-app sounds only play while the app is in front (#43). */
    private val appIsActive: Boolean get() = io.github.letdown2491.satori.util.Foreground.app.inFront.value

    private val _dmReceived = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val dmReceived: SharedFlow<Unit> = _dmReceived

    private val dmNotifItems = mutableListOf<FlatNotificationItem>()
    private val dmNotifIds = mutableSetOf<String>()
    private val _dmNotifications = MutableStateFlow<List<FlatNotificationItem>>(emptyList())
    val dmNotifications: StateFlow<List<FlatNotificationItem>> = _dmNotifications

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // Seeding queries ObjectBox — dispatch off the main thread so cold-start UI isn't blocked.
        val generation = accountGeneration
        ioScope.launch { seedFromPersistence(pubkeyHex, generation) }
    }

    /**
     * Hydrate in-memory state from disk so we don't need to re-decrypt every gift wrap on
     * each cold start. Populates [conversations], [seenGiftWraps] and [rumorIdIndex]; the
     * existing dedup in [addPendingGiftWrap] then short-circuits relay-redelivered wraps
     * before they hit the signer.
     */
    private fun seedFromPersistence(pubkey: String?, generation: Long) {
        val owner = pubkey ?: return
        val p = persistence ?: return
        val loaded = p.loadAll(owner)
        if (loaded.isEmpty()) return
        var newestSeen = 0L
        synchronized(lock) {
            if (generation != accountGeneration || owner != myPubkey) return
            for ((convKey, msg) in loaded) {
                if (seenGiftWraps.containsKey(msg.giftWrapId)) continue
                seenGiftWraps[msg.giftWrapId] = msg.id
                if (msg.rumorId.isNotEmpty()) {
                    rumorIdIndex[msg.rumorId] = Pair(convKey, msg.id)
                }
                if (msg.participants.isNotEmpty()) {
                    conversationParticipants[convKey] = msg.participants
                }
                val list = conversations.getOrPut(convKey) { mutableListOf() }
                list.add(msg)
                if (msg.createdAt > latestGiftWrapTs) latestGiftWrapTs = msg.createdAt
                if (msg.createdAt > newestSeen) newestSeen = msg.createdAt
                rebuildNotifItemsLocked(convKey, msg)
            }
            for ((_, list) in conversations) list.sortBy { it.createdAt }
            val sorted = dmNotifItems.sortedByDescending { it.timestamp }
            _dmNotifications.value = if (sorted.size > 200) sorted.take(200) else sorted
            if (newestSeen > lastReadDmTimestamp) _hasUnreadDms.value = true
            updateConversationList()
        }
    }

    /**
     * Rebuild incoming-DM, reaction and zap notification items for a single persisted message.
     * Caller must hold [lock]. Used only for hydration — the live `addMessage` path inlines
     * the same logic with extra audio/haptic side-effects we want to skip on cold start.
     */
    private fun rebuildNotifItemsLocked(convKey: String, msg: DmMessage) {
        val owner = myPubkey ?: return
        if (msg.senderPubkey != owner) {
            val flatId = "dm:${msg.id}"
            if (dmNotifIds.add(flatId)) {
                val peerPubkey = msg.participants.firstOrNull() ?: convKey
                dmNotifItems.add(FlatNotificationItem(
                    id = flatId,
                    type = NotificationType.DM,
                    actorPubkey = msg.senderPubkey,
                    referencedEventId = msg.id,
                    timestamp = msg.createdAt,
                    dmContent = msg.content,
                    dmPeerPubkey = peerPubkey,
                    dmRumorId = msg.rumorId.ifEmpty { null }
                ))
            }
        } else {
            // Reactions and zaps appear in the notifications screen only for the user's own messages.
            for (reaction in msg.reactions) {
                val flatId = "dmreact:${reaction.authorPubkey}:${msg.rumorId.ifEmpty { msg.id }}"
                if (dmNotifIds.add(flatId)) {
                    val peerPubkey = if (msg.participants.size > 1) convKey
                                     else msg.participants.firstOrNull() ?: convKey
                    dmNotifItems.add(FlatNotificationItem(
                        id = flatId,
                        type = NotificationType.DM_REACTION,
                        actorPubkey = reaction.authorPubkey,
                        referencedEventId = msg.rumorId.ifEmpty { msg.id },
                        timestamp = reaction.timestamp,
                        emoji = reaction.emoji,
                        dmPeerPubkey = peerPubkey
                    ))
                }
            }
            for (zap in msg.zaps) {
                val flatId = "dmzap:${zap.zapperPubkey}:${msg.rumorId.ifEmpty { msg.id }}"
                if (dmNotifIds.add(flatId)) {
                    val peerPubkey = if (msg.participants.size > 1) convKey
                                     else msg.participants.firstOrNull() ?: convKey
                    dmNotifItems.add(FlatNotificationItem(
                        id = flatId,
                        type = NotificationType.DM_ZAP,
                        actorPubkey = zap.zapperPubkey,
                        referencedEventId = msg.rumorId.ifEmpty { msg.id },
                        timestamp = zap.timestamp,
                        zapSats = zap.sats,
                        dmPeerPubkey = peerPubkey
                    ))
                }
            }
        }
    }

    /** Ignored unless [owner] is the current account, because signing can finish after a switch. */
    fun addMessage(owner: String, msg: DmMessage, convKey: String) {
        var isNewIncoming = false
        synchronized(lock) {
            if (owner != myPubkey) return
            val existingMsgId = seenGiftWraps.get(msg.giftWrapId)
            if (existingMsgId != null) {
                if (msg.relayUrls.isNotEmpty()) {
                    mergeRelayUrlsLocked(convKey, existingMsgId, msg.relayUrls)
                }
                return
            }
            seenGiftWraps.put(msg.giftWrapId, msg.id)
            if (msg.createdAt > lastReadDmTimestamp) {
                _hasUnreadDms.value = true
            }

            // Track incoming DMs as notification items
            val incoming = myPubkey != null && msg.senderPubkey != myPubkey
            if (incoming) {
                val flatId = "dm:${msg.id}"
                if (dmNotifIds.add(flatId)) {
                    val peerPubkey = msg.participants.firstOrNull() ?: convKey
                    dmNotifItems.add(FlatNotificationItem(
                        id = flatId,
                        type = NotificationType.DM,
                        actorPubkey = msg.senderPubkey,
                        referencedEventId = msg.id,
                        timestamp = msg.createdAt,
                        dmContent = msg.content,
                        dmPeerPubkey = peerPubkey,
                        dmRumorId = msg.rumorId.ifEmpty { null }
                    ))
                    val sorted = dmNotifItems.sortedByDescending { it.timestamp }
                    _dmNotifications.value = if (sorted.size > 200) sorted.take(200) else sorted
                }
                if (msg.createdAt >= soundEligibleAfter && appIsActive) {
                    isNewIncoming = true
                }
            }

            if (msg.participants.isNotEmpty()) {
                conversationParticipants[convKey] = msg.participants
            }
            if (msg.rumorId.isNotEmpty()) {
                rumorIdIndex[msg.rumorId] = Pair(convKey, msg.id)
            }
            val messages = conversations.get(convKey) ?: mutableListOf<DmMessage>().also {
                conversations.put(convKey, it)
            }
            messages.add(msg)
            messages.sortBy { it.createdAt }
            saveLocked(msg)
        }
        if (isNewIncoming) {
            _dmReceived.tryEmit(Unit)
        }
        updateConversationList()
    }

    /** Look up which conversation/message owns a given rumorId (for associating 9735 receipts). */
    fun findByRumorId(rumorId: String): Pair<String, String>? = rumorIdIndex[rumorId]

    /**
     * Add a zap receipt to the DM message identified by [messageId] (rumorId or internal id)
     * in conversation [convKey].
     */
    fun addZap(convKey: String, messageId: String, zap: DmZap) {
        synchronized(lock) {
            val messages = conversations.get(convKey) ?: return
            val idx = messages.indexOfFirst { it.rumorId == messageId || it.id == messageId }
            if (idx < 0) return
            val existing = messages[idx]
            // Dedupe by zapperPubkey + timestamp
            if (existing.zaps.any { it.zapperPubkey == zap.zapperPubkey && it.timestamp == zap.timestamp }) return
            messages[idx] = existing.copy(zaps = existing.zaps + zap)
            saveLocked(messages[idx])

            // Notify if the original message was sent by the local user
            val isMine = myPubkey != null && existing.senderPubkey == myPubkey
            if (isMine) {
                val flatId = "dmzap:${zap.zapperPubkey}:${messageId}"
                if (dmNotifIds.add(flatId)) {
                    val peerPubkey = if (existing.participants.size > 1) convKey
                                     else existing.participants.firstOrNull() ?: convKey
                    dmNotifItems.add(FlatNotificationItem(
                        id = flatId,
                        type = NotificationType.DM_ZAP,
                        actorPubkey = zap.zapperPubkey,
                        referencedEventId = messageId,
                        timestamp = zap.timestamp,
                        zapSats = zap.sats,
                        dmPeerPubkey = peerPubkey
                    ))
                    val sorted = dmNotifItems.sortedByDescending { it.timestamp }
                    _dmNotifications.value = if (sorted.size > 200) sorted.take(200) else sorted
                }
            }
        }
        updateConversationList()
    }

    /**
     * Add a private DM reaction to the message with [messageId] in conversation [convKey].
     * If the original message was sent by the local user, also emits a DM_REACTION notification.
     * Ignored unless [owner] is the current account.
     */
    fun addReaction(owner: String, convKey: String, messageId: String, reaction: DmReaction) {
        synchronized(lock) {
            if (owner != myPubkey) return
            val messages = conversations.get(convKey) ?: return
            val idx = messages.indexOfFirst { it.rumorId == messageId || it.id == messageId }
            if (idx < 0) return
            val existing = messages[idx]
            val alreadyReacted = existing.reactions.any {
                it.authorPubkey == reaction.authorPubkey && it.emoji == reaction.emoji
            }
            if (alreadyReacted) return
            messages[idx] = existing.copy(reactions = existing.reactions + reaction)
            saveLocked(messages[idx])

            // Notify if the original message was sent by the local user
            val isMine = myPubkey != null && existing.senderPubkey == myPubkey
            if (isMine) {
                val flatId = "dmreact:${reaction.authorPubkey}:${messageId}"
                if (dmNotifIds.add(flatId)) {
                    // For 1:1 use the peer pubkey; for group use the full convKey so
                    // navigation can distinguish between single-pubkey and group routes.
                    val peerPubkey = if (existing.participants.size > 1) convKey
                                     else existing.participants.firstOrNull() ?: convKey
                    dmNotifItems.add(FlatNotificationItem(
                        id = flatId,
                        type = NotificationType.DM_REACTION,
                        actorPubkey = reaction.authorPubkey,
                        referencedEventId = messageId,
                        timestamp = reaction.timestamp,
                        emoji = reaction.emoji,
                        dmPeerPubkey = peerPubkey
                    ))
                    val sorted = dmNotifItems.sortedByDescending { it.timestamp }
                    _dmNotifications.value = if (sorted.size > 200) sorted.take(200) else sorted
                }
            }
        }
        updateConversationList()
    }

    /** Must be called while holding [lock], so a message can't be saved under the next account. */
    private fun saveLocked(msg: DmMessage) {
        if (savesMessages) myPubkey?.let { persistence?.queueMessage(it, msg) }
    }

    /** Must be called while holding [lock]. */
    private fun mergeRelayUrlsLocked(convKey: String, messageId: String, newUrls: Set<String>) {
        val messages = conversations.get(convKey) ?: return
        val idx = messages.indexOfFirst { it.id == messageId }
        if (idx >= 0) {
            val existing = messages[idx]
            messages[idx] = existing.copy(relayUrls = existing.relayUrls + newUrls)
        }
    }

    /**
     * Pre-create an empty conversation entry (for group DMs initiated locally before
     * any message has been sent/received).
     */
    fun initConversation(convKey: String, participants: List<String>) {
        synchronized(lock) {
            conversations.putIfAbsent(convKey, mutableListOf())
            conversationParticipants[convKey] = participants
        }
        updateConversationList()
    }

    /** Pre-register a gift wrap ID as seen so it gets deduped when received from relays. */
    fun markGiftWrapSeen(owner: String, giftWrapId: String, messageId: String) {
        synchronized(lock) {
            if (owner != myPubkey) return
            seenGiftWraps.put(giftWrapId, messageId)
        }
    }

    fun getConversation(convKey: String): List<DmMessage> {
        return synchronized(lock) {
            conversations.get(convKey)?.toList() ?: emptyList()
        }
    }

    fun getCachedConversationKey(pubkeyHex: String): ByteArray? {
        return conversationKeyCache.get(pubkeyHex)
    }

    fun cacheConversationKey(pubkeyHex: String, key: ByteArray) {
        conversationKeyCache.put(pubkeyHex, key)
    }

    fun getLatestGiftWrapTimestamp(): Long? = if (latestGiftWrapTs > 0) latestGiftWrapTs else null

    fun updateLatestGiftWrapTimestamp(ts: Long) {
        if (ts > latestGiftWrapTs) {
            latestGiftWrapTs = ts
            prefs?.edit { putLong("latest_gwrap_ts", ts) }
        }
    }

    fun markDmsRead() {
        _hasUnreadDms.value = false
        // Persist the latest message timestamp so we don't show stale indicators on relaunch
        val latestTimestamp = synchronized(lock) {
            conversations.values.flatMap { it }.maxOfOrNull { it.createdAt } ?: 0L
        }
        if (latestTimestamp > lastReadDmTimestamp) {
            lastReadDmTimestamp = latestTimestamp
            prefs?.edit { putLong("last_read_dm", latestTimestamp) }
        }
    }

    fun cacheDmRelays(pubkey: String, urls: List<String>) {
        if (urls.isNotEmpty()) dmRelayCache.put(pubkey, urls)
    }

    fun getCachedDmRelays(pubkey: String): List<String>? = dmRelayCache.get(pubkey)

    fun purgeUser(pubkey: String) {
        synchronized(lock) {
            // Remove all conversations that include this pubkey
            val keysToRemove = conversations.keys.filter { key -> key.split(",").contains(pubkey) }
            keysToRemove.forEach { convKey ->
                conversations.remove(convKey)?.forEach { msg ->
                    seenGiftWraps.remove(msg.giftWrapId)
                    if (msg.rumorId.isNotEmpty()) rumorIdIndex.remove(msg.rumorId)
                }
                conversationParticipants.remove(convKey)
            }
            conversationKeyCache.remove(pubkey)
        }
        myPubkey?.let { persistence?.deleteConversationsWithPubkey(it, pubkey) }
        updateConversationList()
    }

    fun addPendingGiftWrap(event: NostrEvent, relayUrl: String) {
        // Already-decrypted (and persisted) wraps must skip the queue — otherwise we'd
        // re-hit the signer for every wrap on every cold start.
        if (seenGiftWraps.containsKey(event.id)) {
            if (relayUrl.isNotEmpty()) {
                synchronized(lock) {
                    val msgId = seenGiftWraps[event.id] ?: return@synchronized
                    val convKey = conversations.entries.firstOrNull { (_, msgs) ->
                        msgs.any { it.id == msgId }
                    }?.key ?: return@synchronized
                    mergeRelayUrlsLocked(convKey, msgId, setOf(relayUrl))
                }
            }
            return
        }
        giftWrapQueue.add(event, relayUrl)
    }

    /** See [GiftWrapQueue.process]. */
    suspend fun <T : Any> processPendingGiftWraps(
        owner: String,
        userStarted: Boolean,
        decrypt: suspend (PendingGiftWrap) -> T?,
        deliver: (PendingGiftWrap, T) -> Unit
    ) = giftWrapQueue.process(owner, userStarted, decrypt, deliver)

    /** Call when switching accounts — clears all state and re-keys to the new pubkey. */
    fun reload(pubkeyHex: String) {
        clear(clearPersisted = false)
        synchronized(lock) { myPubkey = pubkeyHex }
        giftWrapQueue.switchTo(pubkeyHex)
        prefs = context?.getSharedPreferences("satori_dm_$pubkeyHex", Context.MODE_PRIVATE)
        lastReadDmTimestamp = prefs?.getLong("last_read_dm", 0L) ?: 0L
        latestGiftWrapTs = prefs?.getLong("latest_gwrap_ts", 0L) ?: 0L
        // Hydrate decrypted DMs for the new account so we don't re-decrypt on switch.
        val generation = accountGeneration
        ioScope.launch { seedFromPersistence(pubkeyHex, generation) }
    }

    /** Starts an anonymous session. Its messages are never saved on the phone. */
    fun startAnonymous(pubkeyHex: String) {
        clear(clearPersisted = false)
        synchronized(lock) {
            myPubkey = pubkeyHex
            savesMessages = false
        }
        prefs = null
    }

    fun clear(clearPersisted: Boolean) {
        synchronized(lock) {
            accountGeneration++
            if (clearPersisted) myPubkey?.let { persistence?.deleteAllForOwner(it) }
            myPubkey = null
            savesMessages = true
            conversations.clear()
            conversationParticipants.clear()
            conversationKeyCache.evictAll()
            seenGiftWraps.clear()
            rumorIdIndex.clear()
            dmRelayCache.evictAll()
            dmNotifItems.clear()
            dmNotifIds.clear()
        }
        giftWrapQueue.switchTo(null)
        _conversationList.value = emptyList()
        _hasUnreadDms.value = false
        _dmNotifications.value = emptyList()
        soundEligibleAfter = System.currentTimeMillis() / 1000
        latestGiftWrapTs = 0L
        lastReadDmTimestamp = 0L
        if (clearPersisted) prefs?.edit { clear() }
    }

    private fun updateConversationList() {
        val list = synchronized(lock) {
            conversations.map { (convKey, messages) ->
                val participants = conversationParticipants[convKey]
                    ?: messages.firstOrNull()?.participants
                    ?: emptyList()
                DmConversation(
                    conversationKey = convKey,
                    participants = participants,
                    messages = messages.toList(),
                    lastMessageAt = messages.maxOfOrNull { it.createdAt } ?: 0
                )
            }
        }.sortedByDescending { it.lastMessageAt }
        _conversationList.value = list
    }
}
