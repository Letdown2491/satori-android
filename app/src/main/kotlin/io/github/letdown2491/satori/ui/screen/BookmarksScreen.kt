package io.github.letdown2491.satori.ui.screen

import androidx.compose.ui.res.stringResource
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.ui.component.BackButton
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import io.github.letdown2491.satori.ui.component.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.letdown2491.satori.nostr.Nip69
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.ui.component.PostCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksScreen(
    bookmarkedIds: Set<String>,
    eventRepo: EventRepository,
    userPubkey: String?,
    onBack: () -> Unit,
    onNoteClick: (NostrEvent) -> Unit = {},
    onQuotedNoteClick: ((String) -> Unit)? = null,
    onReply: (NostrEvent) -> Unit = {},
    onRepost: (NostrEvent) -> Unit = {},
    onQuote: (NostrEvent) -> Unit = {},
    onReact: (NostrEvent, String) -> Unit = { _, _ -> },
    onProfileClick: (String) -> Unit = {},
    onRemoveBookmark: ((String) -> Unit)? = null,
    onToggleFollow: (String) -> Unit = {},
    onBlockUser: (String) -> Unit = {},
    onPollVote: (String, List<String>) -> Unit = { _, _ -> },
    onZapPollVote: (String, Int) -> Unit = { _, _ -> }
) {
    val profileVersion by eventRepo.profileVersion.collectAsState()
    val reactionVersion by eventRepo.reactionVersion.collectAsState()
    val eventCacheVersion by eventRepo.eventCacheVersion.collectAsState()
    val pollVoteVersion by eventRepo.pollVoteVersion.collectAsState()
    val repostVersion by eventRepo.repostVersion.collectAsState()

    val events = remember(bookmarkedIds, profileVersion, eventCacheVersion) {
        bookmarkedIds.mapNotNull { id -> eventRepo.getEvent(id) }
            .sortedByDescending { it.created_at }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.drawer_bookmarks)) },
                navigationIcon = {
                    BackButton(onClick = onBack)
                }
            )
        }
    ) { padding ->
        if (bookmarkedIds.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.bookmarks_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (events.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.notes_not_loaded),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding)
            ) {
                items(items = events, key = { it.id }) { event ->
                    val profile = eventRepo.getProfileData(event.pubkey)
                    val userEmojis = reactionVersion.let {
                        userPubkey?.let { eventRepo.getUserReactionEmojis(event.id, it) } ?: emptySet()
                    }
                    val bmPollVoteCounts = remember(pollVoteVersion, event.id) {
                        if (event.kind == 1068) eventRepo.getPollVoteCounts(event.id) else emptyMap()
                    }
                    val bmPollTotalVotes = remember(pollVoteVersion, event.id) {
                        if (event.kind == 1068) eventRepo.getPollTotalVotes(event.id) else 0
                    }
                    val bmUserPollVotes = remember(pollVoteVersion, event.id) {
                        if (event.kind == 1068) eventRepo.getUserPollVotes(event.id) else emptyList()
                    }
                    val bmZapPollSatsCounts = remember(pollVoteVersion, event.id) {
                        if (event.kind == 6969) eventRepo.getZapPollSatsCounts(event.id) else emptyMap()
                    }
                    val bmZapPollTotalSats = remember(pollVoteVersion, event.id) {
                        if (event.kind == 6969) eventRepo.getZapPollTotalSats(event.id) else 0L
                    }
                    val bmUserZapPollVote = remember(pollVoteVersion, event.id) {
                        if (event.kind == 6969) eventRepo.getUserZapPollVote(event.id) else null
                    }
                    PostCard(
                        event = event,
                        profile = profile,
                        onReply = { onReply(event) },
                        onRepost = { onRepost(event) },
                        onQuote = { onQuote(event) },
                        hasUserReposted = remember(repostVersion, event.id) { eventRepo.hasUserReposted(event.id) },
                        onProfileClick = { onProfileClick(event.pubkey) },
                        onNavigateToProfile = onProfileClick,
                        onNoteClick = { onNoteClick(event) },
                        onQuotedNoteClick = onQuotedNoteClick,
                        onReact = { emoji -> onReact(event, emoji) },
                        userReactionEmojis = userEmojis,
                        eventRepo = eventRepo,
                        onFollowAuthor = { onToggleFollow(event.pubkey) },
                        onBlockAuthor = { onBlockUser(event.pubkey) },
                        isOwnEvent = event.pubkey == userPubkey,
                        pollVoteCounts = bmPollVoteCounts,
                        pollTotalVotes = bmPollTotalVotes,
                        userPollVotes = bmUserPollVotes,
                        onPollVote = { optionIds -> onPollVote(event.id, optionIds) },
                        zapPollSatsCounts = bmZapPollSatsCounts,
                        zapPollTotalSats = bmZapPollTotalSats,
                        userZapPollVote = bmUserZapPollVote,
                        onZapPollVote = { /* zap polls in bookmarks can be view-only for now */ }
                    )
                }
            }
        }
    }
}
