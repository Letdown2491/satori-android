package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Nip53
import io.github.letdown2491.satori.nostr.Nip57
import io.github.letdown2491.satori.nostr.NostrEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

data class LiveChatMessage(
    val id: String,
    val senderPubkey: String,
    val content: String,
    val createdAt: Long,
    val replyToId: String? = null,
    val reactions: Map<String, List<String>> = emptyMap(),
    val emojiTags: Map<String, String> = emptyMap(),
    val isZapAnnouncement: Boolean = false,
    val zapAmountSats: Long = 0
)

data class LiveStream(
    val activity: Nip53.LiveActivity,
    val aTagValue: String,
    val chatters: Set<String> = emptySet(),
    val lastChatAt: Long = 0L
)

class LiveStreamRepository {
    private val streams = ConcurrentHashMap<String, LiveStream>()
    // Chat is kept only for the stream that's open (#41): its subscriptions close when you leave
    // it, and opening it again fetches the chat again.
    private val seenChatIds = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var currentStreamKey: String? = null
    private val chatLock = Any()

    private val _liveStreams = MutableStateFlow<Map<String, LiveStream>>(emptyMap())
    val liveStreams: StateFlow<Map<String, LiveStream>> = _liveStreams

    private val _currentChatMessages = MutableStateFlow<List<LiveChatMessage>>(emptyList())
    val currentChatMessages: StateFlow<List<LiveChatMessage>> = _currentChatMessages

    private val _streamZapTotal = MutableStateFlow(0L)
    val streamZapTotal: StateFlow<Long> = _streamZapTotal

    private val chatMessages = ConcurrentHashMap<String, MutableList<LiveChatMessage>>()
    private val pendingFollowChatters = ConcurrentHashMap<String, MutableSet<String>>()
    private val pendingFollowChatAt = ConcurrentHashMap<String, Long>()

    fun addActivity(event: NostrEvent) {
        val activity = Nip53.parseLiveActivity(event) ?: return
        val key = Nip53.aTagValue(activity.hostPubkey, activity.dTag)
        val existing = streams[key]
        // Only keep if status is "live", remove if ended
        if (activity.status != "live") {
            if (existing != null) {
                streams.remove(key)
                emitStreams()
            }
            return
        }
        // Update or insert — keep follow chatter data from existing entry
        if (existing != null) {
            streams[key] = existing.copy(activity = activity)
        } else {
            // Apply any pending follow chatter data from messages that arrived before the activity
            val pending = pendingFollowChatters.remove(key) ?: emptySet()
            val pendingAt = pendingFollowChatAt.remove(key) ?: 0L
            streams[key] = LiveStream(
                activity = activity,
                aTagValue = key,
                chatters = pending.toSet(),
                lastChatAt = pendingAt
            )
        }
        emitStreams()
    }

    /**
     * Discovery-only: track chatter counts for pill ranking without consuming events
     * from the RelayPool dedup set. Does NOT add messages to the chat list.
     */
    fun trackChatter(event: NostrEvent) {
        val aTagValue = Nip53.getChatActivityRef(event) ?: return
        val stream = streams[aTagValue]
        if (stream != null) {
            if (event.pubkey !in stream.chatters) {
                streams[aTagValue] = stream.copy(
                    chatters = stream.chatters + event.pubkey,
                    lastChatAt = maxOf(stream.lastChatAt, event.created_at)
                )
                emitStreams()
            }
        } else {
            pendingFollowChatters.getOrPut(aTagValue) { mutableSetOf() }.add(event.pubkey)
            pendingFollowChatAt[aTagValue] = maxOf(
                pendingFollowChatAt[aTagValue] ?: 0L, event.created_at
            )
        }
    }

    /**
     * Full chat processing: add message to the chat list for display.
     * Used by the dedicated per-stream subscription.
     */
    fun addChatMessage(event: NostrEvent) {
        val aTagValue = Nip53.getChatActivityRef(event) ?: return
        if (aTagValue == currentStreamKey && !seenChatIds.add(event.id)) return
        val replyToId = event.tags.firstOrNull {
            it.size >= 2 && it[0] == "e" && (it.size < 4 || it[3] == "reply")
        }?.get(1)
        val emojiTags = io.github.letdown2491.satori.nostr.Nip30.parseEmojiTags(event.tags)
        val msg = LiveChatMessage(
            id = event.id,
            senderPubkey = event.pubkey,
            content = event.content,
            createdAt = event.created_at,
            replyToId = replyToId,
            emojiTags = emojiTags
        )

        // Also update chatter counts
        val stream = streams[aTagValue]
        if (stream != null && event.pubkey !in stream.chatters) {
            streams[aTagValue] = stream.copy(
                chatters = stream.chatters + event.pubkey,
                lastChatAt = maxOf(stream.lastChatAt, event.created_at)
            )
            emitStreams()
        }

        // A late message for a stream you've left isn't kept.
        if (addToChat(aTagValue, msg)) emitCurrentChat()
    }

    fun addReaction(aTagValue: String, messageId: String, reactorPubkey: String, emoji: String) {
        val msgs = chatMessages[aTagValue] ?: return
        synchronized(msgs) {
            val idx = msgs.indexOfFirst { it.id == messageId }
            if (idx < 0) return
            val msg = msgs[idx]
            val current = msg.reactions[emoji] ?: emptyList()
            if (reactorPubkey in current) return
            msgs[idx] = msg.copy(reactions = msg.reactions + (emoji to (current + reactorPubkey)))
        }
        if (aTagValue == currentStreamKey) {
            emitCurrentChat()
        }
    }

    /**
     * Handle a stream-level zap receipt (kind 9735 with a-tag).
     * Inserts a zap announcement message into the chat list.
     */
    fun addStreamZap(event: NostrEvent, aTagValue: String) {
        if (aTagValue != currentStreamKey) return
        if (!seenChatIds.add("zap-${event.id}")) return
        val sats = Nip57.getZapAmountSats(event)
        if (sats <= 0) return
        val zapperPubkey = Nip57.getZapperPubkey(event) ?: return
        val zapMessage = Nip57.getZapMessage(event)

        val msg = LiveChatMessage(
            id = "zap-${event.id}",
            senderPubkey = zapperPubkey,
            content = zapMessage,
            createdAt = event.created_at,
            isZapAnnouncement = true,
            zapAmountSats = sats
        )

        if (addToChat(aTagValue, msg) { _streamZapTotal.update { it + sats } }) emitCurrentChat()
    }

    fun setCurrentStream(aTagValue: String?) {
        synchronized(chatLock) {
            if (aTagValue != currentStreamKey) {
                // The chat of a stream you've left is no longer needed.
                chatMessages.clear()
                seenChatIds.clear()
            }
            currentStreamKey = aTagValue
            if (aTagValue != null) {
                // Recalculate stream zap total from existing messages, under the lock zaps take.
                val msgs = chatMessages[aTagValue]
                _streamZapTotal.value = if (msgs != null) {
                    synchronized(msgs) { msgs.filter { it.isZapAnnouncement }.sumOf { it.zapAmountSats } }
                } else 0L
            }
        }
        if (aTagValue != null) {
            emitCurrentChat()
        } else {
            _streamZapTotal.value = 0L
            _currentChatMessages.value = emptyList()
        }
    }

    fun getActivity(aTagValue: String): Nip53.LiveActivity? = streams[aTagValue]?.activity

    fun getChatRelayHint(aTagValue: String): String? =
        streams[aTagValue]?.activity?.relayHints?.firstOrNull()

    /**
     * Puts [msg] in the open stream's chat by time, keeping the newest [ChatLog.MAX_MESSAGES].
     * False when [aTagValue] isn't the open stream, or [msg] was older than all of a full chat.
     * Under [chatLock], so leaving a stream can't race a late message back in.
     */
    private fun addToChat(aTagValue: String, msg: LiveChatMessage, onAdded: () -> Unit = {}): Boolean = synchronized(chatLock) {
        if (aTagValue != currentStreamKey) return false
        val msgs = chatMessages.getOrPut(aTagValue) { mutableListOf() }
        val dropped = synchronized(msgs) { ChatLog.insert(msgs, msg) { it.createdAt } }
        dropped.forEach { if (it !== msg) seenChatIds.remove(it.id) }
        val added = dropped.none { it === msg }
        if (added) onAdded()
        added
    }

    private fun emitStreams() {
        _liveStreams.value = streams.toMap()
    }

    private fun emitCurrentChat() {
        val key = currentStreamKey ?: return
        val msgs = chatMessages[key]
        _currentChatMessages.value = if (msgs != null) {
            synchronized(msgs) { msgs.toList() }
        } else emptyList()
    }

    fun clear() {
        streams.clear()
        chatMessages.clear()
        seenChatIds.clear()
        pendingFollowChatters.clear()
        pendingFollowChatAt.clear()
        currentStreamKey = null
        _liveStreams.value = emptyMap()
        _currentChatMessages.value = emptyList()
        _streamZapTotal.value = 0L
    }
}
