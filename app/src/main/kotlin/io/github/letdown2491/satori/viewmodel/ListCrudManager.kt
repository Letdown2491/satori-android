package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.CustomEmoji
import io.github.letdown2491.satori.nostr.EmojiSet
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.relay.OutboxRouter
import kotlinx.coroutines.delay
import io.github.letdown2491.satori.nostr.Nip09
import io.github.letdown2491.satori.nostr.Nip30
import io.github.letdown2491.satori.nostr.Nip51
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.nostr.TagEdits
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.relay.SubscriptionManager
import io.github.letdown2491.satori.repo.BookmarkSetRepository
import io.github.letdown2491.satori.repo.CustomEmojiRepository
import io.github.letdown2491.satori.repo.AlreadyExistsException
import io.github.letdown2491.satori.repo.EditResult
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.NewContent
import io.github.letdown2491.satori.repo.Replacement
import io.github.letdown2491.satori.repo.ReplaceableEventSaver
import io.github.letdown2491.satori.repo.InterestRepository
import io.github.letdown2491.satori.repo.ListRepository
import io.github.letdown2491.satori.repo.MetadataFetcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/**
 * Handles CRUD for follow-set lists, bookmark sets, and custom emoji sets.
 * Extracted from FeedViewModel to reduce its size.
 */
class ListCrudManager(
    private val relayPool: RelayPool,
    private val subManager: SubscriptionManager,
    private val eventRepo: EventRepository,
    private val listRepo: ListRepository,
    private val interestRepo: InterestRepository,
    private val bookmarkSetRepo: BookmarkSetRepository,
    private val customEmojiRepo: CustomEmojiRepository,
    private val metadataFetcher: MetadataFetcher,
    private val outboxRouter: OutboxRouter?,
    private val scope: CoroutineScope,
    private val processingContext: CoroutineContext,
    private val saver: ReplaceableEventSaver,
    private val getSigner: () -> NostrSigner?,
    private val getUserPubkey: () -> String?
) {
    // -- Follow Set (kind 30000) CRUD --

    /** Creates a list, but leaves an existing one with the same ID alone. */
    private fun createSet(
        kind: Int,
        name: String,
        isPrivate: Boolean,
        onSaved: (EditResult.Saved) -> Unit
    ) {
        val title = name.trim()
        val dTag = title.lowercase().replace(Regex("[^a-z0-9-_]"), "-")
        val titleTag = listOf("title", title)
        saver.save(kind, dTag, create = true, onSaved = onSaved) { current ->
            when {
                current.event != null -> throw AlreadyExistsException()
                isPrivate -> Replacement(listOf(listOf("d", dTag)), NewContent.Private(listOf(titleTag)))
                else -> Replacement(listOf(listOf("d", dTag), titleTag))
            }
        }
    }

    private fun showFollowSet(saved: EditResult.Saved) {
        eventRepo.cacheEvent(saved.event)
        listRepo.updateFromEvent(saved.event, saved.privateTags?.let(Nip51::buildPrivateContent))
    }

    private fun showBookmarkSet(saved: EditResult.Saved) {
        eventRepo.cacheEvent(saved.event)
        bookmarkSetRepo.updateFromEvent(saved.event, saved.privateTags?.let(Nip51::buildPrivateContent))
    }

    private fun showInterestSet(saved: EditResult.Saved) {
        eventRepo.cacheEvent(saved.event)
        interestRepo.updateFromEvent(saved.event)
    }

    fun createList(name: String, isPrivate: Boolean = false) =
        createSet(Nip51.KIND_FOLLOW_SET, name, isPrivate, ::showFollowSet)

    fun addToList(dTag: String, pubkey: String) =
        saver.save(Nip51.KIND_FOLLOW_SET, dTag, onSaved = ::showFollowSet) {
            TagEdits.add(it, listOf(listOf("p", pubkey)))
        }

    fun removeFromList(dTag: String, pubkey: String) =
        saver.save(Nip51.KIND_FOLLOW_SET, dTag, onSaved = ::showFollowSet) {
            TagEdits.remove(it, "p", setOf(pubkey))
        }

    fun deleteList(dTag: String) {
        val myPubkey = getUserPubkey() ?: return
        val deletionTags = Nip09.buildAddressableDeletionTags(Nip51.KIND_FOLLOW_SET, myPubkey, dTag)
        saver.withSigner { s ->
            val deleteEvent = s.signEvent(kind = 5, content = "", tags = deletionTags)
            relayPool.sendToWriteRelays(ClientMessage.event(deleteEvent))
            saver.onDeleted(myPubkey, Nip51.KIND_FOLLOW_SET, dTag)
            listRepo.removeList(myPubkey, dTag)
        }
    }

    fun fetchUserLists(pubkey: String) {
        val subId = "user-lists-${pubkey.take(8)}"
        val filter = Filter(kinds = listOf(Nip51.KIND_FOLLOW_SET), authors = listOf(pubkey), limit = 50)
        relayPool.sendToAll(ClientMessage.req(subId, filter))
        scope.launch {
            subManager.awaitEoseWithTimeout(subId)
            subManager.closeSubscription(subId)
        }
    }

    // -- Bookmark Set (kind 30003) CRUD --

    fun createBookmarkSet(name: String, isPrivate: Boolean = false) =
        createSet(Nip51.KIND_BOOKMARK_SET, name, isPrivate, ::showBookmarkSet)

    fun addNoteToBookmarkSet(dTag: String, eventId: String) {
        val tag = TagEdits.eventTag(eventId, eventRepo.getRelayHintsForEvents(setOf(eventId)))
        saver.save(Nip51.KIND_BOOKMARK_SET, dTag, onSaved = ::showBookmarkSet) {
            TagEdits.add(it, listOf(tag))
        }
    }

    fun removeNoteFromBookmarkSet(dTag: String, eventId: String) =
        saver.save(Nip51.KIND_BOOKMARK_SET, dTag, onSaved = ::showBookmarkSet) {
            TagEdits.remove(it, "e", setOf(eventId))
        }

    fun deleteBookmarkSet(dTag: String) {
        val myPubkey = getUserPubkey() ?: return
        val deletionTags = Nip09.buildAddressableDeletionTags(Nip51.KIND_BOOKMARK_SET, myPubkey, dTag)
        saver.withSigner { s ->
            val deleteEvent = s.signEvent(kind = 5, content = "", tags = deletionTags)
            relayPool.sendToWriteRelays(ClientMessage.event(deleteEvent))
            saver.onDeleted(myPubkey, Nip51.KIND_BOOKMARK_SET, dTag)
            bookmarkSetRepo.removeSet(myPubkey, dTag)
        }
    }

    fun fetchBookmarkSetEvents(dTag: String) {
        val myPubkey = getUserPubkey() ?: return
        val set = bookmarkSetRepo.getSet(myPubkey, dTag) ?: return
        val ids = set.eventIds.toList()
        if (ids.isEmpty()) return
        val missing = ids.filter { eventRepo.getEvent(it) == null }
        if (missing.isEmpty()) return
        val subId = "fetch-bkset-${dTag.take(8)}"
        val filter = Filter(ids = missing)
        relayPool.sendToTopRelays(ClientMessage.req(subId, filter))
        scope.launch {
            subManager.awaitEoseWithTimeout(subId)
            subManager.closeSubscription(subId)
            eventRepo.bumpEventCacheVersion()
            withContext(processingContext) {
                metadataFetcher.sweepMissingProfiles()
            }
        }
    }

    // -- Interest Set (kind 30015) CRUD --

    fun followHashtag(hashtag: String, dTag: String) = followHashtags(setOf(hashtag), dTag)

    fun followHashtags(hashtags: Set<String>, dTag: String, setTitle: String? = null) {
        if (hashtags.isEmpty()) return
        saver.save(Nip51.KIND_INTEREST_SET, dTag, create = true, onSaved = ::showInterestSet) { current ->
            val wanted = hashtags.map { listOf("t", it.lowercase()) }
            if (current.event != null) TagEdits.addPublic(current, wanted)
            else Replacement(listOfNotNull(listOf("d", dTag), setTitle?.let { listOf("title", it) }) + wanted)
        }
    }

    fun unfollowHashtag(hashtag: String, dTag: String) =
        saver.save(Nip51.KIND_INTEREST_SET, dTag, onSaved = ::showInterestSet) { current ->
            val spellings = current.tags
                .filter { it.size >= 2 && it[0] == "t" && it[1].equals(hashtag, ignoreCase = true) }
                .mapTo(mutableSetOf()) { it[1] }
            TagEdits.removePublic(current, "t", spellings)
        }

    fun createInterestSet(name: String) =
        createSet(Nip51.KIND_INTEREST_SET, name, isPrivate = false, onSaved = ::showInterestSet)

    fun renameInterestSet(dTag: String, newName: String) =
        saver.save(Nip51.KIND_INTEREST_SET, dTag, onSaved = ::showInterestSet) {
            TagEdits.setPublic(it, "title", newName.trim())
        }

    fun deleteInterestSet(dTag: String) {
        val myPubkey = getUserPubkey() ?: return
        val deletionTags = Nip09.buildAddressableDeletionTags(Nip51.KIND_INTEREST_SET, myPubkey, dTag)
        saver.withSigner { s ->
            val deleteEvent = s.signEvent(kind = 5, content = "", tags = deletionTags)
            relayPool.sendToWriteRelays(ClientMessage.event(deleteEvent))
            saver.onDeleted(myPubkey, Nip51.KIND_INTEREST_SET, dTag)
            // Persist the deletion locally so any future event for this coord returned by a relay is silently dropped.
            eventRepo.deletedEventsRepo?.markDeletedAddress(Nip51.KIND_INTEREST_SET, myPubkey, dTag)
            interestRepo.removeSet(dTag)
        }
    }

    // -- Custom Emoji (NIP-30) CRUD --

    fun createEmojiSet(name: String, emojis: List<CustomEmoji>) {
        val title = name.trim()
        val dTag = title.lowercase().replace(Regex("[^a-z0-9-_]"), "-")
        saver.save(
            Nip30.KIND_EMOJI_SET, dTag, create = true,
            onSaved = { customEmojiRepo.updateFromEvent(it.event) }
        ) { current ->
            if (current.event != null) throw AlreadyExistsException()
            Replacement(Nip30.buildEmojiSetTags(dTag, title, emojis))
        }
    }

    /** [shown] is the set as it was when the user opened it. */
    fun updateEmojiSet(shown: EmojiSet, title: String, emojis: List<CustomEmoji>) {
        fun tags(name: String, list: List<CustomEmoji>) =
            listOf(listOf("title", name)) + list.map(Nip30::buildEmojiTag)
        saver.save(
            Nip30.KIND_EMOJI_SET, shown.dTag,
            onSaved = { customEmojiRepo.updateFromEvent(it.event) }
        ) { TagEdits.applyChanges(it, tags(shown.title, shown.emojis), tags(title, emojis)) }
    }

    fun deleteEmojiSet(dTag: String) {
        val myPubkey = getUserPubkey() ?: return
        val deletionTags = Nip09.buildAddressableDeletionTags(Nip30.KIND_EMOJI_SET, myPubkey, dTag)
        saver.withSigner { s ->
            val deleteEvent = s.signEvent(kind = 5, content = "", tags = deletionTags)
            relayPool.sendToWriteRelays(ClientMessage.event(deleteEvent))
            saver.onDeleted(myPubkey, Nip30.KIND_EMOJI_SET, dTag)
        }
    }

    fun publishUserEmojiList(emojis: List<CustomEmoji>, setRefs: List<String>) {
        val shown = customEmojiRepo.userEmojiList.value
        val before = Nip30.buildUserEmojiListTags(shown?.emojis.orEmpty(), shown?.setReferences.orEmpty())
        val after = Nip30.buildUserEmojiListTags(emojis, setRefs)
        saver.save(
            Nip30.KIND_USER_EMOJI_LIST, create = true,
            onSaved = { customEmojiRepo.updateFromEvent(it.event) }
        ) { TagEdits.applyChanges(it, before, after) }
    }

    fun addSetToEmojiList(pubkey: String, dTag: String) =
        saver.save(
            Nip30.KIND_USER_EMOJI_LIST, create = true,
            onSaved = { customEmojiRepo.updateFromEvent(it.event) }
        ) { TagEdits.addPublic(it, listOf(listOf("a", Nip30.buildSetReference(pubkey, dTag)))) }

    fun removeSetFromEmojiList(pubkey: String, dTag: String) =
        saver.save(
            Nip30.KIND_USER_EMOJI_LIST,
            onSaved = { customEmojiRepo.updateFromEvent(it.event) }
        ) { TagEdits.removePublic(it, "a", setOf(Nip30.buildSetReference(pubkey, dTag))) }

    fun fetchEmojiSets() {
        val refs = customEmojiRepo.getSetReferences()
        if (refs.isEmpty()) return
        val parsed = refs.mapNotNull { ref ->
            Nip30.parseSetReference(ref)?.let { (_, pubkey, dTag) -> pubkey to dTag }
        }
        if (parsed.isEmpty()) return
        // Send per-author via outbox routing to hit each author's write relays,
        // with a fallback to read+top relays for authors without known relay lists.
        val subIds = mutableListOf<String>()
        for ((pubkey, dTag) in parsed) {
            val filter = Filter(kinds = listOf(Nip30.KIND_EMOJI_SET), authors = listOf(pubkey), dTags = listOf(dTag), limit = 1)
            val subId = "emoji-set-${pubkey.take(8)}"
            subIds.add(subId)
            val targeted = outboxRouter?.subscribeToUserWriteRelays(subId, pubkey, filter)
            if (targeted == null || targeted.isEmpty()) {
                val msg = ClientMessage.req(subId, filter)
                relayPool.sendToReadRelays(msg)
                relayPool.sendToTopRelays(msg, maxRelays = 5)
            }
        }
        // Wait for results then clean up — don't close on first EOSE since that
        // may be a relay with 0 results while slower relays have the data.
        scope.launch {
            delay(4_000)
            for (subId in subIds) subManager.closeSubscription(subId)
        }
    }
}
