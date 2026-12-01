package io.github.letdown2491.satori.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import io.github.letdown2491.satori.nostr.DmConversation
import io.github.letdown2491.satori.nostr.DmMessage
import io.github.letdown2491.satori.nostr.DmReaction
import io.github.letdown2491.satori.nostr.EncryptedMedia
import io.github.letdown2491.satori.nostr.Nip17
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.repo.DmRepository
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.NotificationRepository
import io.github.letdown2491.satori.repo.PrivateRumorHandler
import io.github.letdown2491.satori.repo.MuteRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class DmListViewModel(app: Application) : AndroidViewModel(app) {
    val conversationList: StateFlow<List<DmConversation>>
        get() = dmRepo?.conversationList ?: MutableStateFlow(emptyList())

    val hasUnreadDms: StateFlow<Boolean>
        get() = dmRepo?.hasUnreadDms ?: MutableStateFlow(false)

    private var dmRepo: DmRepository? = null
    private var muteRepo: MuteRepository? = null
    private var eventRepo: EventRepository? = null
    private var notifRepo: NotificationRepository? = null

    fun init(
        dmRepository: DmRepository,
        muteRepository: MuteRepository? = null,
        eventRepository: EventRepository? = null,
        notificationRepository: NotificationRepository? = null
    ) {
        dmRepo = dmRepository
        muteRepo = muteRepository
        eventRepo = eventRepository
        notifRepo = notificationRepository
    }

    /** Route a non-DM rumor (kind 1 private reply, or a kind 7 reaction on one) out of the
     *  DM pipeline. Returns true when the rumor was consumed. */
    private fun routePrivateRumor(rumor: Nip17.Rumor, myPubkey: String): Boolean {
        val isPrivateReplyReaction = PrivateRumorHandler.isPrivateReplyReaction(rumor)
        if (rumor.kind != 1 && !isPrivateReplyReaction) return false
        val eRepo = eventRepo ?: return true   // can't materialise without repos — drop, don't misfile as DM
        val nRepo = notifRepo ?: return true
        if (isPrivateReplyReaction) {
            PrivateRumorHandler.handlePrivateReaction(rumor, myPubkey, eRepo, nRepo, muteRepo)
        } else {
            PrivateRumorHandler.handlePrivateReply(rumor, myPubkey, eRepo, nRepo, muteRepo)
        }
        return true
    }

    fun markDmsRead() {
        dmRepo?.markDmsRead()
    }

    val decrypting: StateFlow<Boolean>
        get() = dmRepo?.decrypting ?: MutableStateFlow(false)

    val pendingDecryptCount: StateFlow<Int>
        get() = dmRepo?.pendingDecryptCount ?: MutableStateFlow(0)

    // ---- Group DM creation ----

    private val _selectedContacts = MutableStateFlow<Set<String>>(emptySet())
    val selectedContacts: StateFlow<Set<String>> = _selectedContacts

    fun toggleContactSelection(pubkey: String) {
        _selectedContacts.value = _selectedContacts.value.let {
            if (it.contains(pubkey)) it - pubkey else it + pubkey
        }
    }

    fun clearContactSelection() {
        _selectedContacts.value = emptySet()
    }

    /**
     * Pre-create a group conversation and return the conversationKey for navigation.
     * [myPubkey] is the local user's pubkey included in the key computation.
     */
    fun createGroupConversation(participantPubkeys: List<String>, myPubkey: String): String {
        val repo = dmRepo ?: return ""
        val allParticipants = (participantPubkeys + myPubkey).distinct()
        val convKey = DmRepository.conversationKey(allParticipants)
        val participants = allParticipants.filter { it != myPubkey }
        repo.initConversation(convKey, participants)
        return convKey
    }

    /**
     * Decrypt pending gift wraps using the remote signer, one at a time.
     * Called when user navigates to the DM list screen in remote signer mode.
     * [scope] must stop before the account changes.
     */
    fun decryptPending(scope: CoroutineScope, signer: NostrSigner, userStarted: Boolean) {
        val repo = dmRepo ?: return
        val myPubkey = signer.pubkeyHex

        scope.launch(Dispatchers.Default) {
            repo.processPendingGiftWraps(
                owner = myPubkey,
                userStarted = userStarted,
                decrypt = { Nip17.unwrapGiftWrapRemote(signer, it.event) }
            ) { wrap, rumor ->

                // NIP-17 private reply (kind 1 rumor) or a reaction on one (k=1): belongs in threads, not DMs
                if (routePrivateRumor(rumor, myPubkey)) return@processPendingGiftWraps

                if (Nip17.isReaction(rumor)) {
                    val targetId = rumor.tags.firstOrNull { it.size >= 2 && it[0] == "e" }?.get(1)
                        ?: return@processPendingGiftWraps
                    val participants = Nip17.getConversationParticipants(rumor, myPubkey)
                    val convKey = DmRepository.conversationKey(participants + myPubkey)
                    repo.addReaction(myPubkey, convKey, targetId, DmReaction(rumor.pubkey, rumor.content.trim(), rumor.createdAt))
                    return@processPendingGiftWraps
                }

                val participants = Nip17.getConversationParticipants(rumor, myPubkey)
                if (participants.any { muteRepo?.isBlocked(it) == true }) return@processPendingGiftWraps

                val convKey = DmRepository.conversationKey(participants + myPubkey)
                val replyToId = rumor.tags.firstOrNull { it.size >= 2 && it[0] == "e" && it.any { v -> v == "reply" } }?.get(1)
                val rumorId = Nip17.computeRumorId(rumor)
                val fileMetadata = if (Nip17.isFileMessage(rumor)) {
                    EncryptedMedia.parseKind15Tags(rumor.tags, rumor.content)
                } else null
                val msg = DmMessage(
                    id = "${wrap.event.id}:${rumor.createdAt}",
                    senderPubkey = rumor.pubkey,
                    content = rumor.content,
                    createdAt = rumor.createdAt,
                    giftWrapId = wrap.event.id,
                    relayUrls = if (wrap.relayUrl.isNotEmpty()) setOf(wrap.relayUrl) else emptySet(),
                    rumorId = rumorId,
                    replyToId = replyToId,
                    participants = participants,
                    encryptedFileMetadata = fileMetadata,
                    debugGiftWrapJson = wrap.event.toJson(),
                    debugRumorJson = Nip17.rumorToJson(rumor)
                )
                repo.addMessage(myPubkey, msg, convKey)
            }
        }
    }
}
