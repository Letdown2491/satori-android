package io.github.letdown2491.satori.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.ProfileData
import io.github.letdown2491.satori.repo.EventRepository

@Composable
internal fun rememberProfile(
    eventRepo: EventRepository?,
    pubkey: String?,
    relayHints: List<String> = emptyList()
): ProfileData? {
    if (eventRepo == null || pubkey == null) return null
    val version by remember(eventRepo, pubkey) {
        eventRepo.profileVersionFor(pubkey)
    }.collectAsState(initial = 0)
    LaunchedEffect(eventRepo, pubkey, relayHints) {
        eventRepo.requestProfileIfMissing(pubkey, relayHints)
    }
    return remember(eventRepo, pubkey, version) { eventRepo.getProfileData(pubkey) }
}

@Composable
internal fun rememberObservedEvent(eventRepo: EventRepository?, eventId: String?): NostrEvent? {
    if (eventRepo == null || eventId == null) return null
    return key(eventRepo, eventId) {
        val event by remember(eventRepo, eventId) {
            eventRepo.observeEvent(eventId)
        }.collectAsState(initial = null)
        event
    }
}

@Composable
internal fun rememberAddressableEvent(
    eventRepo: EventRepository,
    kind: Int,
    author: String,
    dTag: String
): NostrEvent? {
    return key(eventRepo, kind, author, dTag) {
        val event by remember(eventRepo, kind, author, dTag) {
            eventRepo.observeAddressableEvent(kind, author, dTag)
        }.collectAsState(initial = null)
        event
    }
}

/** Direct replies to [eventId] that count: not muted, likely spam or deleted. */
@Composable
internal fun rememberReplyCount(eventRepo: EventRepository?, eventId: String): Int {
    if (eventRepo == null) return 0
    val version by eventRepo.replyCountVersion.collectAsState()
    return remember(eventRepo, eventId, version) { eventRepo.getReplyCount(eventId) }
}
