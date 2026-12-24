package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.uiText
import io.github.letdown2491.satori.util.CleanMedia
import io.github.letdown2491.satori.util.PickedFile
import io.github.letdown2491.satori.util.uploadFailure
import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import android.app.Application
import android.webkit.MimeTypeMap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.graphics.BitmapFactory
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.DmMessage
import io.github.letdown2491.satori.nostr.DmReaction
import io.github.letdown2491.satori.nostr.EncryptedMedia
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.Nip13
import io.github.letdown2491.satori.nostr.Nip17
import io.github.letdown2491.satori.nostr.Nip19
import io.github.letdown2491.satori.nostr.Nip51
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.nostr.SignerCancelledException
import io.github.letdown2491.satori.repo.MuteRepository
import io.github.letdown2491.satori.nostr.hexToByteArray
import io.github.letdown2491.satori.nostr.toHex
import io.github.letdown2491.satori.relay.RelayConfig
import io.github.letdown2491.satori.relay.RelayEvent
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.repo.DmRepository
import io.github.letdown2491.satori.repo.BlossomRepository
import io.github.letdown2491.satori.repo.KeyRepository
import io.github.letdown2491.satori.repo.PowPreferences
import io.github.letdown2491.satori.repo.RelayListRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import android.widget.Toast
import io.github.letdown2491.satori.ui.util.asString
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private val DM_BARE_BECH32_REGEX = Regex("(?<!nostr:)(?<![a-z0-9/.:#])((note1|nevent1|npub1|nprofile1)[a-z0-9]{10,})")

enum class DeliveryRelaySource { DM_RELAYS, READ_RELAYS, WRITE_RELAYS, OWN_RELAYS }

data class PeerDeliveryRelays(
    val urls: List<String> = emptyList(),
    val source: DeliveryRelaySource = DeliveryRelaySource.DM_RELAYS
)

class DmConversationViewModel(app: Application) : AndroidViewModel(app) {
    private val keyRepo = KeyRepository(app)
    private val blossomRepo = BlossomRepository(app, keyRepo.getPubkeyHex())

    private val _messages = MutableStateFlow<List<DmMessage>>(emptyList())
    val messages: StateFlow<List<DmMessage>> = _messages

    private val _messageText = MutableStateFlow("")
    val messageText: StateFlow<String> = _messageText

    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending

    private val _sendError = MutableStateFlow<UiText?>(null)
    val sendError: StateFlow<UiText?> = _sendError

    private val _uploadProgress = MutableStateFlow<UiText?>(null)
    val uploadProgress: StateFlow<UiText?> = _uploadProgress

    private val _peerDeliveryRelays = MutableStateFlow(PeerDeliveryRelays())
    val peerDeliveryRelays: StateFlow<PeerDeliveryRelays> = _peerDeliveryRelays

    /** Relay info for every participant (pubkey → relays), used by the relay panel in group DMs. */
    private val _allParticipantRelays = MutableStateFlow<Map<String, PeerDeliveryRelays>>(emptyMap())
    val allParticipantRelays: StateFlow<Map<String, PeerDeliveryRelays>> = _allParticipantRelays

    private val _userDmRelays = MutableStateFlow<List<String>>(emptyList())
    val userDmRelays: StateFlow<List<String>> = _userDmRelays

    private val _decrypting = MutableStateFlow(false)
    val decrypting: StateFlow<Boolean> = _decrypting

    private val _pendingDecryptCount = MutableStateFlow(0)
    val pendingDecryptCount: StateFlow<Int> = _pendingDecryptCount

    private val _miningStatus = MutableStateFlow<PowStatus>(PowStatus.Idle)
    val miningStatus: StateFlow<PowStatus> = _miningStatus

    private val _replyingToMessage = MutableStateFlow<DmMessage?>(null)
    val replyingToMessage: StateFlow<DmMessage?> = _replyingToMessage

    private val _selectedMessageId = MutableStateFlow<String?>(null)
    val selectedMessageId: StateFlow<String?> = _selectedMessageId

    private var peerPubkey: String = ""
    private var conversationKey: String = ""
    /** All participants in this conversation, excluding the local user. */
    private var participants: List<String> = emptyList()
    val isGroup: Boolean get() = participants.size > 1

    private var dmRepo: DmRepository? = null
    private var relayListRepo: RelayListRepository? = null
    private var powPrefs: PowPreferences? = null

    fun setReplyingTo(message: DmMessage?) {
        _replyingToMessage.value = message
        if (message != null) _selectedMessageId.value = null
    }

    fun clearReply() {
        _replyingToMessage.value = null
    }

    fun selectMessage(id: String?) {
        _selectedMessageId.value = if (_selectedMessageId.value == id) null else id
    }

    /**
     * For sending. It goes on when the user leaves the conversation, because waiting for a relay
     * to accept a message can take a while, and it stops when the account changes.
     */
    private lateinit var accountWork: CoroutineScope

    /** Puts [text] back to try again, or says so if the user has left the conversation. */
    private suspend fun sendFailed(text: String?, reason: UiText) {
        if (viewModelScope.isActive) {
            if (text != null) _messageText.value = text
            _sendError.value = reason
        } else withContext(Dispatchers.Main) {
            Toast.makeText(getApplication(), reason.asString(getApplication<Application>()), Toast.LENGTH_LONG).show()
        }
    }

    fun init(
        accountWork: CoroutineScope,
        peerPubkeyHex: String,
        dmRepository: DmRepository,
        relayListRepository: RelayListRepository? = null,
        relayPool: RelayPool? = null,
        powPreferences: PowPreferences? = null,
        myPubkeyHex: String? = null,
        participantPubkeys: List<String> = emptyList()
    ) {
        this.accountWork = accountWork
        peerPubkey = peerPubkeyHex
        participants = participantPubkeys.ifEmpty { listOf(peerPubkeyHex) }
        val myKey = myPubkeyHex ?: keyRepo.identity.pubkeyHex ?: ""
        conversationKey = DmRepository.conversationKey(participants + myKey)

        dmRepo = dmRepository
        relayListRepo = relayListRepository
        powPrefs = powPreferences
        _messages.value = dmRepository.getConversation(conversationKey)

        // Expose user's own DM relays
        if (relayPool != null) {
            _userDmRelays.value = relayPool.getDmRelayUrls()
        }

        // Fetch DM relays for all participants; populate allParticipantRelays for the relay panel
        if (relayPool != null) {
            viewModelScope.launch {
                val map = mutableMapOf<String, PeerDeliveryRelays>()

                // Seed from cache for all participants
                for (p in participants) {
                    val cached = dmRepository.getCachedDmRelays(p)
                    if (!cached.isNullOrEmpty()) {
                        map[p] = PeerDeliveryRelays(cached, DeliveryRelaySource.DM_RELAYS)
                    }
                }
                if (map.isNotEmpty()) _allParticipantRelays.value = map.toMap()

                // Fetch fresh for primary peer
                val cached = dmRepository.getCachedDmRelays(peerPubkeyHex)
                if (cached != null) {
                    _peerDeliveryRelays.value = PeerDeliveryRelays(cached, DeliveryRelaySource.DM_RELAYS)
                }
                val fetched = fetchRecipientDmRelays(relayPool, forceRefresh = true)
                val primaryRelays = when {
                    fetched.isNotEmpty() -> PeerDeliveryRelays(fetched, DeliveryRelaySource.DM_RELAYS)
                    cached.isNullOrEmpty() -> resolveRecipientRelaysWithSource(emptyList(), relayPool)
                    else -> _peerDeliveryRelays.value
                }
                _peerDeliveryRelays.value = primaryRelays
                map[peerPubkeyHex] = primaryRelays
                _allParticipantRelays.value = map.toMap()

                // Fetch fresh for additional participants (group DMs)
                for (p in participants.filter { it != peerPubkeyHex }) {
                    val relays = fetchRelaysForParticipant(p, relayPool)
                    if (relays.isNotEmpty()) {
                        map[p] = PeerDeliveryRelays(relays, DeliveryRelaySource.DM_RELAYS)
                    }
                }
                if (participants.size > 1) _allParticipantRelays.value = map.toMap()
            }
        }

        viewModelScope.launch {
            dmRepository.conversationList.collect {
                _messages.value = dmRepository.getConversation(conversationKey)
            }
        }

        // Mirror the repo's decrypting/pending state for the UI
        viewModelScope.launch {
            dmRepository.decrypting.collect { _decrypting.value = it }
        }
        viewModelScope.launch {
            dmRepository.pendingDecryptCount.collect { _pendingDecryptCount.value = it }
        }

        // Fetch historical zap receipts for messages already in this conversation
        if (relayPool != null) {
            viewModelScope.launch {
                fetchDmZapReceipts(relayPool)
            }
        }
    }

    /**
     * Query relays for 9735 zap receipts targeting any known rumorId in this conversation.
     * Runs once on open to restore badges from previous sessions.
     */
    private suspend fun fetchDmZapReceipts(relayPool: RelayPool) {
        val rumorIds = _messages.value.mapNotNull { it.rumorId.ifEmpty { null } }
        if (rumorIds.isEmpty()) return
        val subId = "zap-rcpt-dm-${conversationKey.take(16)}"
        val filter = Filter(kinds = listOf(9735), eTags = rumorIds)
        val msg = ClientMessage.req(subId, filter)
        relayPool.sendToReadRelays(msg)
        if (relayPool.hasDmRelays()) relayPool.sendToDmRelays(msg)
        // Close after a short window — results arrive via EventRouter's zap-rcpt-* handler
        delay(8000)
        relayPool.closeOnAllRelays(subId)
    }

    /**
     * Decrypt pending gift wraps using the remote signer.
     * Shares the same pending queue as DmListViewModel — both screens can drive
     * decryption and progress is visible from either.
     * [scope] must stop before the account changes.
     */
    fun decryptPending(
        scope: kotlinx.coroutines.CoroutineScope,
        signer: NostrSigner,
        muteRepo: MuteRepository? = null,
        eventRepo: io.github.letdown2491.satori.repo.EventRepository? = null,
        notifRepo: io.github.letdown2491.satori.repo.NotificationRepository? = null
    ) {
        val repo = dmRepo ?: return
        val myPubkey = signer.pubkeyHex

        scope.launch(Dispatchers.Default) {
            repo.processPendingGiftWraps(
                owner = myPubkey,
                userStarted = true,
                decrypt = { Nip17.unwrapGiftWrapRemote(signer, it.event) }
            ) { wrap, rumor ->

                // NIP-17 private reply (kind 1 rumor) or a reaction on one (k=1),
                // belongs in threads, not DMs
                val isPrivateReplyReaction =
                    io.github.letdown2491.satori.repo.PrivateRumorHandler.isPrivateReplyReaction(rumor)
                if (rumor.kind == 1 || isPrivateReplyReaction) {
                    if (eventRepo != null && notifRepo != null) {
                        if (isPrivateReplyReaction) {
                            io.github.letdown2491.satori.repo.PrivateRumorHandler.handlePrivateReaction(
                                rumor, myPubkey, eventRepo, notifRepo, muteRepo
                            )
                        } else {
                            io.github.letdown2491.satori.repo.PrivateRumorHandler.handlePrivateReply(
                                rumor, myPubkey, eventRepo, notifRepo, muteRepo
                            )
                        }
                    }
                    return@processPendingGiftWraps
                }

                if (Nip17.isReaction(rumor)) {
                    val targetId = rumor.tags.firstOrNull { it.size >= 2 && it[0] == "e" }?.get(1)
                        ?: return@processPendingGiftWraps
                    val pList = Nip17.getConversationParticipants(rumor, myPubkey)
                    val convKey = DmRepository.conversationKey(pList + myPubkey)
                    val emojiContent = rumor.content.trim()
                    val emojiUrl = if (emojiContent.startsWith(":") && emojiContent.endsWith(":")) {
                        io.github.letdown2491.satori.nostr.Nip30.parseEmojiTags(rumor.tags)[emojiContent.removeSurrounding(":")]
                    } else null
                    repo.addReaction(myPubkey, convKey, targetId, DmReaction(rumor.pubkey, emojiContent, rumor.createdAt, emojiUrl))
                    return@processPendingGiftWraps
                }

                val pList = Nip17.getConversationParticipants(rumor, myPubkey)
                if (pList.any { muteRepo?.isBlocked(it) == true }) return@processPendingGiftWraps

                val convKey = DmRepository.conversationKey(pList + myPubkey)
                val replyToId = rumor.tags.firstOrNull { it.size >= 2 && it[0] == "e" && it.any { v -> v == "reply" } }?.get(1)
                val rumorId = Nip17.computeRumorId(rumor)
                val emojiMap = io.github.letdown2491.satori.nostr.Nip30.parseEmojiTags(rumor.tags)
                val fileMetadata = if (Nip17.isFileMessage(rumor)) {
                    io.github.letdown2491.satori.nostr.EncryptedMedia.parseKind15Tags(rumor.tags, rumor.content)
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
                    participants = pList,
                    emojiMap = emojiMap,
                    encryptedFileMetadata = fileMetadata
                )
                repo.addMessage(myPubkey, msg, convKey)
            }
        }
    }

    fun updateMessageText(value: String) {
        val prefixed = DM_BARE_BECH32_REGEX.find(value)?.let { match ->
            val bare = match.groupValues[1]
            val valid = try { Nip19.decodeNostrUri("nostr:$bare") != null } catch (_: Exception) { false }
            if (valid) value.substring(0, match.range.first) + "nostr:" + value.substring(match.range.first)
            else value
        } ?: value
        _messageText.value = prefixed
    }

    fun clearSendError() {
        _sendError.value = null
    }

    fun uploadMedia(uris: List<Uri>, contentResolver: ContentResolver, relayPool: RelayPool, signer: NostrSigner? = null) {
        accountWork.launch(Dispatchers.Default) {
            val total = uris.size
            for ((index, uri) in uris.withIndex()) {
                try {
                    _uploadProgress.value = if (total > 1) uiText(R.string.dm_uploading_n, index + 1, total) else uiText(R.string.dm_uploading)
                    val file = CleanMedia.of(PickedFile.read(contentResolver, uri), CleanMedia.Use.POST, getApplication())
                    val dimensions = dimsTagFor(file.bytes, file.mime)

                    val result = blossomRepo.uploadEncryptedMedia(file, signer)
                    sendFileMessage(result, file.mime, dimensions, file.bytes.size.toLong(), relayPool, signer)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    _uploadProgress.value = null
                    throw e
                } catch (e: Exception) {
                    sendFailed(null, uploadFailure(e))
                    break
                }
            }
            _uploadProgress.value = null
        }
    }

    private fun dimsTagFor(bytes: ByteArray, mime: String): String? {
        return try {
            if (mime.startsWith("image/")) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) "${opts.outWidth}x${opts.outHeight}" else null
            } else if (mime.startsWith("video/")) {
                val tmp = java.io.File.createTempFile("dmdims_", ".mp4", getApplication<Application>().cacheDir)
                try {
                    tmp.writeBytes(bytes)
                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(tmp.absolutePath)
                        val w = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                        val h = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                        if (w != null && h != null && w > 0 && h > 0) "${w}x${h}" else null
                    } finally {
                        retriever.release()
                    }
                } finally {
                    tmp.delete()
                }
            } else null
        } catch (_: Exception) { null }
    }

    /**
     * Send a Kind 15 encrypted file message to all conversation participants + self.
     */
    private suspend fun sendFileMessage(
        uploadResult: BlossomRepository.EncryptedUploadResult,
        mimeType: String,
        dimensions: String?,
        originalSize: Long,
        relayPool: RelayPool,
        signer: NostrSigner? = null
    ): Unit = coroutineScope {
        val fileTags = EncryptedMedia.buildKind15Tags(
            mimeType = mimeType,
            keyHex = uploadResult.keyHex,
            nonceHex = uploadResult.nonceHex,
            encryptedHash = uploadResult.encryptedSha256Hex,
            originalHash = uploadResult.originalSha256Hex,
            size = originalSize,
            dimensions = dimensions
        )

        val dmPowEnabled = powPrefs?.isDmPowEnabled() == true
        val dmDifficulty = if (dmPowEnabled) powPrefs?.getDmDifficulty() ?: 0 else 0
        val rumorCreatedAt = System.currentTimeMillis() / 1000

        val rumor = Nip17.buildRumor(
            senderPubkeyHex = signer?.pubkeyHex ?: keyRepo.identity.keypair?.pubkey?.toHex() ?: return@coroutineScope,
            message = uploadResult.url,
            pTag = peerPubkey,
            replyTags = fileTags,
            kind = 15,
            createdAt = rumorCreatedAt
        )
        val rumorId = Nip17.computeRumorId(rumor)
        val deliveries = mutableListOf<Deferred<Set<String>>>()

        if (signer != null) {
            // Remote signer path
            val recipientDmRelays = fetchRecipientDmRelays(relayPool)
            val deliveryRelays = resolveRecipientRelaysWithSource(recipientDmRelays, relayPool).urls

            for (recipient in participants) {
                val wrap = Nip17.createGiftWrapRemote(
                    signer = signer,
                    recipientPubkeyHex = recipient,
                    message = uploadResult.url,
                    replyTags = fileTags,
                    rumorPTag = peerPubkey,
                    rumorKind = 15,
                    targetDifficulty = if (recipient == peerPubkey) dmDifficulty else 0,
                    createdAt = rumorCreatedAt
                )
                val recipientRelays = if (recipient == peerPubkey) {
                    deliveryRelays
                } else {
                    val dmRelays = fetchRelaysForParticipant(recipient, relayPool)
                    dmRelays.ifEmpty { resolveRelaysForParticipant(recipient, relayPool) }
                }
                ensureActive()
                deliveries += async { relayPool.deliver(recipientRelays, wrap) }
            }
            if (deliveries.awaitAll().all { it.isEmpty() }) {
                sendFailed(null, uiText(R.string.dm_err_no_relay))
                return@coroutineScope
            }

            val selfWrap = Nip17.createGiftWrapRemote(
                signer = signer,
                recipientPubkeyHex = signer.pubkeyHex,
                message = uploadResult.url,
                replyTags = fileTags,
                rumorPTag = peerPubkey,
                rumorKind = 15,
                targetDifficulty = dmDifficulty,
                createdAt = rumorCreatedAt
            )
            val selfMsg = ClientMessage.event(selfWrap)
            if (relayPool.hasDmRelays()) relayPool.sendToDmRelays(selfMsg) else relayPool.sendToWriteRelays(selfMsg)

            val fileMetadata = EncryptedMedia.EncryptedFileMetadata(
                fileUrl = uploadResult.url,
                mimeType = mimeType,
                algorithm = EncryptedMedia.ALGORITHM,
                keyHex = uploadResult.keyHex,
                nonceHex = uploadResult.nonceHex,
                encryptedHash = uploadResult.encryptedSha256Hex,
                originalHash = uploadResult.originalSha256Hex,
                size = originalSize,
                dimensions = dimensions,
                thumbhash = null,
                blurhash = null
            )
            val dmMsg = DmMessage(
                id = "${selfWrap.id}:$rumorCreatedAt",
                senderPubkey = signer.pubkeyHex,
                content = uploadResult.url,
                createdAt = rumorCreatedAt,
                giftWrapId = selfWrap.id,
                rumorId = rumorId,
                participants = participants,
                encryptedFileMetadata = fileMetadata
            )
            dmRepo?.addMessage(dmMsg.senderPubkey, dmMsg, conversationKey)
            dmRepo?.markGiftWrapSeen(dmMsg.senderPubkey, selfWrap.id, dmMsg.id)
        } else {
            // Local signer path
            val keypair = keyRepo.identity.keypair ?: return@coroutineScope
            val recipientDmRelays = fetchRecipientDmRelays(relayPool)
            val deliveryRelays = resolveRecipientRelaysWithSource(recipientDmRelays, relayPool).urls

            for (recipient in participants) {
                val wrap = Nip17.createGiftWrap(
                    senderPrivkey = keypair.privkey,
                    senderPubkey = keypair.pubkey,
                    recipientPubkey = recipient.hexToByteArray(),
                    message = uploadResult.url,
                    replyTags = fileTags,
                    rumorPTag = peerPubkey,
                    rumorKind = 15,
                    targetDifficulty = if (recipient == peerPubkey) dmDifficulty else 0,
                    createdAt = rumorCreatedAt
                )
                val recipientRelays = if (recipient == peerPubkey) {
                    deliveryRelays
                } else {
                    val dmRelays = fetchRelaysForParticipant(recipient, relayPool)
                    dmRelays.ifEmpty { resolveRelaysForParticipant(recipient, relayPool) }
                }
                ensureActive()
                deliveries += async { relayPool.deliver(recipientRelays, wrap) }
            }
            if (deliveries.awaitAll().all { it.isEmpty() }) {
                sendFailed(null, uiText(R.string.dm_err_no_relay))
                return@coroutineScope
            }

            val selfWrap = Nip17.createGiftWrap(
                senderPrivkey = keypair.privkey,
                senderPubkey = keypair.pubkey,
                recipientPubkey = keypair.pubkey,
                message = uploadResult.url,
                replyTags = fileTags,
                rumorPTag = peerPubkey,
                rumorKind = 15,
                targetDifficulty = dmDifficulty,
                createdAt = rumorCreatedAt
            )
            val selfMsg = ClientMessage.event(selfWrap)
            if (relayPool.hasDmRelays()) relayPool.sendToDmRelays(selfMsg) else relayPool.sendToWriteRelays(selfMsg)

            val senderPubkeyHex = keypair.pubkey.toHex()
            val fileMetadata = EncryptedMedia.EncryptedFileMetadata(
                fileUrl = uploadResult.url,
                mimeType = mimeType,
                algorithm = EncryptedMedia.ALGORITHM,
                keyHex = uploadResult.keyHex,
                nonceHex = uploadResult.nonceHex,
                encryptedHash = uploadResult.encryptedSha256Hex,
                originalHash = uploadResult.originalSha256Hex,
                size = originalSize,
                dimensions = dimensions,
                thumbhash = null,
                blurhash = null
            )
            val dmMsg = DmMessage(
                id = "${selfWrap.id}:$rumorCreatedAt",
                senderPubkey = senderPubkeyHex,
                content = uploadResult.url,
                createdAt = rumorCreatedAt,
                giftWrapId = selfWrap.id,
                rumorId = rumorId,
                participants = participants,
                encryptedFileMetadata = fileMetadata
            )
            dmRepo?.addMessage(dmMsg.senderPubkey, dmMsg, conversationKey)
            dmRepo?.markGiftWrapSeen(dmMsg.senderPubkey, selfWrap.id, dmMsg.id)
        }
    }

    /**
     * Fetch recipient's kind 10050 DM relays from indexer relays.
     * When [forceRefresh] is false, returns cached relays if available.
     * When true, always queries indexer relays for the freshest relay set.
     */
    private suspend fun fetchRecipientDmRelays(relayPool: RelayPool, forceRefresh: Boolean = false): List<String> {
        val repo = dmRepo ?: return emptyList()
        return io.github.letdown2491.satori.repo.DmRelayLookup.fetch(peerPubkey, relayPool, repo, forceRefresh)
    }

    /**
     * Resolve which relays to send to for the recipient, with fallback chain:
     * 1. Recipient's kind 10050 DM relays
     * 2. Recipient's kind 10002 read/inbox relays
     * 3. Recipient's kind 10002 write relays
     * 4. Sender's own write relays
     *
     * If the peer's relay list (kind 10002) isn't cached, fetches it from indexers first.
     */
    private suspend fun resolveRecipientRelaysWithSource(
        recipientDmRelays: List<String>,
        relayPool: RelayPool
    ): PeerDeliveryRelays {
        if (recipientDmRelays.isNotEmpty())
            return PeerDeliveryRelays(recipientDmRelays, DeliveryRelaySource.DM_RELAYS)

        // Always fetch the freshest kind 10002 relay list — cached version may be stale
        fetchPeerRelayList(peerPubkey, relayPool)

        val readRelays = relayListRepo?.getReadRelays(peerPubkey)
        if (!readRelays.isNullOrEmpty())
            return PeerDeliveryRelays(readRelays, DeliveryRelaySource.READ_RELAYS)

        val writeRelays = relayListRepo?.getWriteRelays(peerPubkey)
        if (!writeRelays.isNullOrEmpty())
            return PeerDeliveryRelays(writeRelays, DeliveryRelaySource.WRITE_RELAYS)

        return PeerDeliveryRelays(relayPool.getWriteRelayUrls(), DeliveryRelaySource.OWN_RELAYS)
    }

    /**
     * Fetch a pubkey's kind 10002 relay list from indexer relays.
     */
    private suspend fun fetchPeerRelayList(pubkeyHex: String, relayPool: RelayPool) {
        val repo = relayListRepo ?: return

        val subId = "rl_${pubkeyHex.take(8)}"
        val filter = Filter(
            kinds = listOf(10002),
            authors = listOf(pubkeyHex),
            limit = 1
        )
        val reqMsg = ClientMessage.req(subId, filter)
        for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
            relayPool.sendToRelayOrEphemeral(url, reqMsg, skipBadCheck = true)
        }
        relayPool.sendToAll(reqMsg)

        // Collect all responses within 4s; pick the freshest (highest created_at)
        val results = mutableListOf<RelayEvent>()
        withTimeoutOrNull(4000L) {
            relayPool.relayEvents
                .filter { it.subscriptionId == subId }
                .collect { results.add(it) }
        }

        val closeMsg = ClientMessage.close(subId)
        for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
            relayPool.sendToRelay(url, closeMsg)
        }
        relayPool.sendToAll(closeMsg)

        val best = results.maxByOrNull { it.event.created_at }
        if (best != null) {
            repo.updateFromEvent(best.event)
        }
    }

    /**
     * Full fallback relay resolution for any group participant.
     * Used when kind 10050 fetch returns nothing: tries kind 10002 read → write → own write relays.
     */
    private suspend fun resolveRelaysForParticipant(pubkeyHex: String, relayPool: RelayPool): List<String> {
        fetchPeerRelayList(pubkeyHex, relayPool)
        val readRelays = relayListRepo?.getReadRelays(pubkeyHex)
        if (!readRelays.isNullOrEmpty()) return readRelays
        val writeRelays = relayListRepo?.getWriteRelays(pubkeyHex)
        if (!writeRelays.isNullOrEmpty()) return writeRelays
        return relayPool.getWriteRelayUrls()
    }

    fun sendMessage(relayPool: RelayPool, signer: NostrSigner? = null, resolvedEmojis: Map<String, String> = emptyMap()) {
        val text = _messageText.value.trim()
        if (text.isBlank() || _sending.value) return
        val replyingTo = _replyingToMessage.value

        val replyTags: List<List<String>> = if (replyingTo?.rumorId?.isNotEmpty() == true) {
            listOf(listOf("e", replyingTo.rumorId, "", "reply"))
        } else emptyList()

        // Build the full p-tag list for the rumor (all participants)
        val allParticipantTags: List<List<String>> = if (isGroup) {
            participants.drop(1).map { listOf("p", it) } // extra p-tags beyond the first
        } else emptyList()

        // Remote signer mode: use signer, no keypair needed
        if (signer != null) {
            _messageText.value = ""
            _sendError.value = null
            _sending.value = true
            accountWork.launch(Dispatchers.Default) {
                try {
                    val recipientDmRelays = fetchRecipientDmRelays(relayPool)
                    val deliveryRelays = resolveRecipientRelaysWithSource(recipientDmRelays, relayPool).urls

                    val dmPowEnabled = powPrefs?.isDmPowEnabled() == true
                    val dmDifficulty = if (dmPowEnabled) powPrefs?.getDmDifficulty() ?: 0 else 0
                    if (dmDifficulty > 0) {
                        _miningStatus.value = PowStatus.Mining(1059, 0, dmDifficulty)
                    }

                    val emojiTags = io.github.letdown2491.satori.nostr.Nip30.buildEmojiTagsForContent(text, resolvedEmojis)
                    val combinedTags = replyTags + allParticipantTags + emojiTags

                    // Fix rumorId consistency: compute timestamp before any wraps so all recipients
                    // decrypt the same rumor (identical tags + created_at → identical rumorId).
                    val rumorCreatedAt = System.currentTimeMillis() / 1000
                    val rumor = Nip17.buildRumor(
                        senderPubkeyHex = signer.pubkeyHex,
                        message = text,
                        pTag = peerPubkey,
                        replyTags = combinedTags,
                        createdAt = rumorCreatedAt
                    )
                    val rumorId = Nip17.computeRumorId(rumor)

                    val deliveries = mutableListOf<Deferred<Set<String>>>()

                    // Send a separate gift wrap to each participant.
                    // rumorPTag = peerPubkey so all wraps encode the same rumor (same ID).
                    for (recipient in participants) {
                        val wrap = Nip17.createGiftWrapRemote(
                            signer = signer,
                            recipientPubkeyHex = recipient,
                            message = text,
                            replyTags = combinedTags,
                            rumorPTag = peerPubkey,
                            targetDifficulty = if (recipient == peerPubkey) dmDifficulty else 0,
                            onProgress = if (recipient == peerPubkey) { attempts ->
                                _miningStatus.value = PowStatus.Mining(1059, attempts, dmDifficulty)
                            } else null,
                            createdAt = rumorCreatedAt
                        )
                        val recipientRelays = if (recipient == peerPubkey) {
                            deliveryRelays
                        } else {
                            val dmRelays = fetchRelaysForParticipant(recipient, relayPool)
                            dmRelays.ifEmpty { resolveRelaysForParticipant(recipient, relayPool) }
                        }
                        ensureActive()
                        deliveries += async { relayPool.deliver(recipientRelays, wrap) }
                    }
                    val deliveredTo = deliveries.awaitAll().flatten().toSet()

                    // Nobody can have it, so it isn't shown as sent, and the text stays to try again.
                    if (deliveredTo.isEmpty()) {
                        sendFailed(text, uiText(R.string.dm_err_no_relay))
                        return@launch
                    }

                    val selfWrap = Nip17.createGiftWrapRemote(
                        signer = signer,
                        recipientPubkeyHex = signer.pubkeyHex,
                        message = text,
                        replyTags = combinedTags,
                        rumorPTag = peerPubkey,
                        targetDifficulty = dmDifficulty,
                        createdAt = rumorCreatedAt
                    )
                    val selfMsg = ClientMessage.event(selfWrap)
                    if (relayPool.hasDmRelays()) {
                        relayPool.sendToDmRelays(selfMsg)
                    } else {
                        relayPool.sendToWriteRelays(selfMsg)
                    }

                    val sentEmojiMap = io.github.letdown2491.satori.nostr.Nip30.buildEmojiTagsForContent(text, resolvedEmojis)
                        .associate { it[1] to it[2] }
                    val dmMsg = DmMessage(
                        id = "${selfWrap.id}:$rumorCreatedAt",
                        senderPubkey = signer.pubkeyHex,
                        content = text,
                        createdAt = rumorCreatedAt,
                        giftWrapId = selfWrap.id,
                        relayUrls = deliveredTo,
                        rumorId = rumorId,
                        replyToId = replyingTo?.rumorId,
                        participants = participants,
                        emojiMap = sentEmojiMap
                    )
                    dmRepo?.addMessage(dmMsg.senderPubkey, dmMsg, conversationKey)
                    dmRepo?.markGiftWrapSeen(dmMsg.senderPubkey, selfWrap.id, dmMsg.id)
                    clearReply()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SignerCancelledException) {
                    sendFailed(text, uiText(R.string.dm_err_sign_cancelled))
                } catch (e: Exception) {
                    sendFailed(text, uiText(R.string.dm_err_send))
                    Log.w("DmConversation", "Send failed (remote signer)", e)
                } finally {
                    _sending.value = false
                    _miningStatus.value = PowStatus.Idle
                }
            }
            return
        }

        // Local signer mode
        val keypair = keyRepo.identity.keypair ?: return

        _messageText.value = ""
        _sendError.value = null
        _sending.value = true

        accountWork.launch(Dispatchers.Default) {
            try {
                val senderPubkeyHex = keypair.pubkey.toHex()
                val emojiTags2 = io.github.letdown2491.satori.nostr.Nip30.buildEmojiTagsForContent(text, resolvedEmojis)
                val combinedTags = replyTags + allParticipantTags + emojiTags2

                val recipientDmRelays = fetchRecipientDmRelays(relayPool)
                val deliveryRelays = resolveRecipientRelaysWithSource(recipientDmRelays, relayPool).urls

                val dmPowEnabled = powPrefs?.isDmPowEnabled() == true
                val dmDifficulty = if (dmPowEnabled) powPrefs?.getDmDifficulty() ?: 0 else 0
                if (dmDifficulty > 0) {
                    _miningStatus.value = PowStatus.Mining(1059, 0, dmDifficulty)
                }

                // Fix rumorId consistency: compute timestamp before any wraps so all recipients
                // decrypt the same rumor (identical tags + created_at → identical rumorId).
                val rumorCreatedAt = System.currentTimeMillis() / 1000
                val rumor = Nip17.buildRumor(
                    senderPubkeyHex = senderPubkeyHex,
                    message = text,
                    pTag = peerPubkey,
                    replyTags = combinedTags,
                    createdAt = rumorCreatedAt
                )
                val rumorId = Nip17.computeRumorId(rumor)

                val deliveries = mutableListOf<Deferred<Set<String>>>()

                // Send a separate gift wrap to each participant.
                // rumorPTag = peerPubkey so all wraps encode the same rumor (same ID).
                for (recipient in participants) {
                    val wrap = Nip17.createGiftWrap(
                        senderPrivkey = keypair.privkey,
                        senderPubkey = keypair.pubkey,
                        recipientPubkey = recipient.hexToByteArray(),
                        message = text,
                        replyTags = combinedTags,
                        rumorPTag = peerPubkey,
                        targetDifficulty = if (recipient == peerPubkey) dmDifficulty else 0,
                        onProgress = if (recipient == peerPubkey) { attempts ->
                            _miningStatus.value = PowStatus.Mining(1059, attempts, dmDifficulty)
                        } else null,
                        createdAt = rumorCreatedAt
                    )
                    val recipientRelays = if (recipient == peerPubkey) {
                        deliveryRelays
                    } else {
                        val dmRelays = fetchRelaysForParticipant(recipient, relayPool)
                        dmRelays.ifEmpty { resolveRelaysForParticipant(recipient, relayPool) }
                    }
                    ensureActive()
                    deliveries += async { relayPool.deliver(recipientRelays, wrap) }
                }
                val deliveredTo = deliveries.awaitAll().flatten().toSet()

                // Nobody can have it, so it isn't shown as sent, and the text stays to try again.
                if (deliveredTo.isEmpty()) {
                    sendFailed(text, uiText(R.string.dm_err_no_relay))
                    return@launch
                }

                val selfWrap = Nip17.createGiftWrap(
                    senderPrivkey = keypair.privkey,
                    senderPubkey = keypair.pubkey,
                    recipientPubkey = keypair.pubkey,
                    message = text,
                    replyTags = combinedTags,
                    rumorPTag = peerPubkey,
                    targetDifficulty = dmDifficulty,
                    createdAt = rumorCreatedAt
                )
                val selfMsg = ClientMessage.event(selfWrap)
                if (relayPool.hasDmRelays()) {
                    relayPool.sendToDmRelays(selfMsg)
                } else {
                    relayPool.sendToWriteRelays(selfMsg)
                }

                val sentEmojiMap = io.github.letdown2491.satori.nostr.Nip30.buildEmojiTagsForContent(text, resolvedEmojis)
                    .associate { it[1] to it[2] }
                val dmMsg = DmMessage(
                    id = "${selfWrap.id}:$rumorCreatedAt",
                    senderPubkey = senderPubkeyHex,
                    content = text,
                    createdAt = rumorCreatedAt,
                    giftWrapId = selfWrap.id,
                    relayUrls = deliveredTo,
                    rumorId = rumorId,
                    replyToId = replyingTo?.rumorId,
                    participants = participants,
                    emojiMap = sentEmojiMap
                )
                dmRepo?.addMessage(dmMsg.senderPubkey, dmMsg, conversationKey)
                dmRepo?.markGiftWrapSeen(dmMsg.senderPubkey, selfWrap.id, dmMsg.id)
                clearReply()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sendFailed(text, uiText(R.string.dm_err_send))
                Log.w("DmConversation", "Send failed (local signer)", e)
            } finally {
                _sending.value = false
                _miningStatus.value = PowStatus.Idle
            }
        }
    }

    /**
     * Send a private DM reaction (gift-wrapped kind 14) to all conversation participants.
     */
    fun sendReaction(targetRumorId: String, emoji: String, relayPool: RelayPool, signer: NostrSigner? = null, resolvedEmojis: Map<String, String> = emptyMap()) {
        val originalSenderPubkey = _messages.value.firstOrNull { it.rumorId == targetRumorId }?.senderPubkey
            ?: return

        accountWork.launch(Dispatchers.Default) {
            try {
                val myPubkey = signer?.pubkeyHex ?: keyRepo.identity.keypair?.pubkey?.toHex() ?: return@launch
                // Resolve custom emoji URL if this is a shortcode reaction
                val emojiUrl = if (emoji.startsWith(":") && emoji.endsWith(":")) {
                    resolvedEmojis[emoji.removeSurrounding(":")]
                } else null
                // Optimistic local update — show the reaction immediately
                dmRepo?.addReaction(myPubkey, conversationKey, targetRumorId, DmReaction(myPubkey, emoji, System.currentTimeMillis() / 1000))

                if (signer != null) {
                    for (recipient in participants) {
                        val wrap = Nip17.createDmReactionRemote(signer, recipient, targetRumorId, originalSenderPubkey, emoji, emojiUrl)
                        val relays = fetchRelaysForParticipant(recipient, relayPool)
                            .ifEmpty { resolveRelaysForParticipant(recipient, relayPool) }
                        relayPool.deliver(relays, wrap)
                    }
                    // Self-copy
                    val selfWrap = Nip17.createDmReactionRemote(signer, signer.pubkeyHex, targetRumorId, originalSenderPubkey, emoji, emojiUrl)
                    if (relayPool.hasDmRelays()) relayPool.sendToDmRelays(ClientMessage.event(selfWrap))
                    else relayPool.sendToWriteRelays(ClientMessage.event(selfWrap))
                } else {
                    val keypair = keyRepo.identity.keypair ?: return@launch
                    for (recipient in participants) {
                        val wrap = Nip17.createDmReaction(keypair.privkey, keypair.pubkey, recipient.hexToByteArray(), targetRumorId, originalSenderPubkey, emoji, emojiUrl)
                        val relays = fetchRelaysForParticipant(recipient, relayPool)
                            .ifEmpty { resolveRelaysForParticipant(recipient, relayPool) }
                        relayPool.deliver(relays, wrap)
                    }
                    // Self-copy
                    val selfWrap = Nip17.createDmReaction(keypair.privkey, keypair.pubkey, keypair.pubkey, targetRumorId, originalSenderPubkey, emoji, emojiUrl)
                    if (relayPool.hasDmRelays()) relayPool.sendToDmRelays(ClientMessage.event(selfWrap))
                    else relayPool.sendToWriteRelays(ClientMessage.event(selfWrap))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("DmConversation", "sendReaction failed", e)
            }
        }
    }

    /**
     * Fetch kind 10050 DM relays for any participant.
     * Always goes to the network (no cache short-circuit) and broadcasts to all connected
     * relays in addition to indexers, matching the aggressiveness of fetchRecipientDmRelays.
     */
    private suspend fun fetchRelaysForParticipant(pubkey: String, relayPool: RelayPool): List<String> {
        val subId = "dm_relay_${pubkey.take(8)}"
        val filter = Filter(kinds = listOf(Nip51.KIND_DM_RELAYS), authors = listOf(pubkey), limit = 1)
        val reqMsg = ClientMessage.req(subId, filter)
        for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
            relayPool.sendToRelayOrEphemeral(url, reqMsg, skipBadCheck = true)
        }
        relayPool.sendToAll(reqMsg)

        // Collect all responses within 4s; pick the freshest (highest created_at)
        val results = mutableListOf<RelayEvent>()
        withTimeoutOrNull(4000L) {
            relayPool.relayEvents
                .filter { it.subscriptionId == subId }
                .collect { results.add(it) }
        }

        val closeMsg = ClientMessage.close(subId)
        for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) relayPool.sendToRelay(url, closeMsg)
        relayPool.sendToAll(closeMsg)

        val best = results.maxByOrNull { it.event.created_at }
        if (best != null) {
            val urls = Nip51.parseRelaySet(best.event)
            if (urls.isNotEmpty()) {
                dmRepo?.cacheDmRelays(pubkey, urls)
                return urls
            }
        }
        return emptyList()
    }
}
