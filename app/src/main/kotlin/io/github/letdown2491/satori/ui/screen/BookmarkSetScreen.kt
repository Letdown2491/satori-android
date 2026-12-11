package io.github.letdown2491.satori.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.BookmarkSet
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.ui.component.BackButton
import io.github.letdown2491.satori.ui.component.PostCard
import io.github.letdown2491.satori.ui.component.TopAppBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarkSetScreen(
    bookmarkSet: BookmarkSet?,
    eventRepo: EventRepository,
    userPubkey: String?,
    isOwnList: Boolean,
    onBack: () -> Unit,
    onDeleteList: (() -> Unit)? = null,
    onNoteClick: (NostrEvent) -> Unit = {},
    onQuotedNoteClick: ((String) -> Unit)? = null,
    onReply: (NostrEvent) -> Unit = {},
    onRepost: (NostrEvent) -> Unit = {},
    onQuote: (NostrEvent) -> Unit = {},
    onReact: (NostrEvent, String) -> Unit = { _, _ -> },
    onProfileClick: (String) -> Unit = {},
    onRemoveFromSet: ((String) -> Unit)? = null,
    onToggleFollow: (String) -> Unit = {},
    onBlockUser: (String) -> Unit = {},
) {
    val profileVersion by eventRepo.profileVersion.collectAsState()
    val reactionVersion by eventRepo.reactionVersion.collectAsState()
    val eventCacheVersion by eventRepo.eventCacheVersion.collectAsState()
    val repostVersion by eventRepo.repostVersion.collectAsState()

    val events = remember(bookmarkSet?.eventIds, profileVersion, eventCacheVersion) {
        bookmarkSet?.eventIds?.mapNotNull { id -> eventRepo.getEvent(id) }
            ?.sortedByDescending { it.created_at }
            ?: emptyList()
    }

    var menuExpanded by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(bookmarkSet?.name ?: stringResource(R.string.tab_list)) },
                navigationIcon = {
                    BackButton(onClick = onBack)
                },
                actions = {
                    if (isOwnList && onDeleteList != null) {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Default.MoreVert, stringResource(R.string.cd_more_options))
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.btn_delete_list)) },
                                onClick = {
                                    menuExpanded = false
                                    onDeleteList()
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (bookmarkSet == null || events.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (bookmarkSet == null) stringResource(R.string.list_not_found)
                    else if (bookmarkSet.eventIds.isEmpty()) stringResource(R.string.list_no_notes)
                    else stringResource(R.string.notes_not_loaded),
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
                    )
                }
            }
        }
    }
}
