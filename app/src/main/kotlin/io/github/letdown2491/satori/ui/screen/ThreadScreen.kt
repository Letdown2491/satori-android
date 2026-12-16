package io.github.letdown2491.satori.ui.screen

import io.github.letdown2491.satori.ui.component.LocalWholeMedia
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.graphics.Color
import io.github.letdown2491.satori.ui.component.BackButton
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import io.github.letdown2491.satori.ui.component.BackToTopPill
import io.github.letdown2491.satori.ui.component.TextButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.ui.component.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.widget.Toast
import io.github.letdown2491.satori.nostr.Nip10
import io.github.letdown2491.satori.nostr.Nip69
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.repo.ContactRepository
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.Nip05Repository
import io.github.letdown2491.satori.repo.RelayInfoRepository
import io.github.letdown2491.satori.ui.component.NoteActions
import io.github.letdown2491.satori.ui.component.CollapsedRepliesRow
import io.github.letdown2491.satori.ui.component.OutsideRepliesRow
import io.github.letdown2491.satori.ui.component.GalleryCard
import io.github.letdown2491.satori.ui.component.isGalleryEvent
import io.github.letdown2491.satori.ui.component.PostCard
import io.github.letdown2491.satori.ui.component.threadConnector
import io.github.letdown2491.satori.ui.component.threadIndentDp
import io.github.letdown2491.satori.ui.theme.mainPost
import io.github.letdown2491.satori.viewmodel.ThreadViewModel
import io.github.letdown2491.satori.viewmodel.thread.ThreadItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadScreen(
    viewModel: ThreadViewModel,
    eventRepo: EventRepository,
    contactRepo: ContactRepository,
    relayInfoRepo: RelayInfoRepository? = null,
    nip05Repo: Nip05Repository? = null,
    userPubkey: String?,
    onBack: () -> Unit,
    onReply: (NostrEvent) -> Unit = {},
    onProfileClick: (String) -> Unit = {},
    onNoteClick: (NostrEvent) -> Unit = {},
    onQuotedNoteClick: ((String) -> Unit)? = null,
    onReact: (NostrEvent, String) -> Unit = { _, _ -> },
    onRepost: (NostrEvent) -> Unit = {},
    onQuote: (NostrEvent) -> Unit = {},
    onToggleFollow: (String) -> Unit = {},
    onBlockUser: (String) -> Unit = {},
    onZap: (NostrEvent) -> Unit = {},
    onZapInstant: (NostrEvent) -> Unit = onZap,
    zapAnimatingIds: Set<String> = emptySet(),
    zapInProgressIds: Set<String> = emptySet(),
    listedIds: Set<String> = emptySet(),
    pinnedIds: Set<String> = emptySet(),
    onTogglePin: (String) -> Unit = {},
    onDeleteEvent: (String, Int) -> Unit = { _, _ -> },
    onAddToList: (String) -> Unit = {},
    onHashtagClick: ((String) -> Unit)? = null,
    onRelayClick: ((String) -> Unit)? = null,
    onArticleClick: ((Int, String, String) -> Unit)? = null,
    onPayInvoice: (suspend (String) -> Boolean)? = null,
    resolvedEmojis: Map<String, String> = emptyMap(),
    unicodeEmojis: List<String> = emptyList(),
    onOpenEmojiLibrary: (() -> Unit)? = null,
    onPollVote: (String, List<String>) -> Unit = { _, _ -> },
    onZapPollVote: (String, Int) -> Unit = { _, _ -> },
    onGroupRoom: ((String, String) -> Unit)? = null,
    onLiveStreamClick: ((String, String, String?) -> Unit)? = null,
    fetchGroupPreview: (suspend (String, String) -> io.github.letdown2491.satori.repo.GroupPreview?)? = null,
    onAddEmojiSet: ((String, String) -> Unit)? = null,
    onRemoveEmojiSet: ((String, String) -> Unit)? = null,
    isEmojiSetAdded: ((String, String) -> Boolean)? = null,
    /** Whether the user can private-zap [event]'s author (local keypair + DM relays on both sides). */
    canPrivateZapFor: (NostrEvent) -> Boolean = { false }
) {
    val flatThread by viewModel.flatThread.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val scrollToIndex by viewModel.scrollToIndex.collectAsState()
    val listState = rememberLazyListState()

    // When expanding a folded branch, hold the viewport steady on the note above the button:
    // capture the top visible item + its scroll offset, then snap back to it once the subtree is
    // inserted so the screen keeps its exact position.
    var restoreAnchor by remember { mutableStateOf<Pair<Any, Int>?>(null) }

    LaunchedEffect(scrollToIndex) {
        if (scrollToIndex >= 0) {
            // Wait for list to have enough items, then scroll
            val target = scrollToIndex
            for (attempt in 0 until 10) {
                if (listState.layoutInfo.totalItemsCount > target) {
                    listState.animateScrollToItem(target)
                    break
                }
                kotlinx.coroutines.delay(150)
            }
            viewModel.clearScrollTarget()
        }
    }

    // After an inline expand inserts a subtree, restore the captured viewport position so the
    // note above the button stays exactly where it was.
    LaunchedEffect(restoreAnchor, flatThread) {
        val (anchorKey, anchorOffset) = restoreAnchor ?: return@LaunchedEffect
        val index = flatThread.indexOfFirst { it.key == anchorKey }
        if (index >= 0) listState.scrollToItem(index, anchorOffset)
        restoreAnchor = null
    }

    val reactionVersion by eventRepo.reactionVersion.collectAsState()
    val zapVersion by eventRepo.zapVersion.collectAsState()
    val repostVersion by eventRepo.repostVersion.collectAsState()
    val relaySourceVersion by eventRepo.relaySourceVersion.collectAsState()
    val nip05Version by nip05Repo?.version?.collectAsState() ?: remember { mutableIntStateOf(0) }
    val pollVoteVersion by eventRepo.pollVoteVersion.collectAsState()
    val followList by contactRepo.followList.collectAsState()

    val resolvedEmojisState = rememberUpdatedState(resolvedEmojis)
    val unicodeEmojisState = rememberUpdatedState(unicodeEmojis)
    val noteActions = remember(userPubkey) {
        NoteActions(
            onReply = onReply,
            onReact = onReact,
            onRepost = onRepost,
            onQuote = onQuote,
            onZap = onZap,
            onZapInstant = onZapInstant,
            onProfileClick = onProfileClick,
            onNoteClick = { eventId -> onQuotedNoteClick?.invoke(eventId) },
            onAddToList = onAddToList,
            onFollowAuthor = onToggleFollow,
            onBlockAuthor = onBlockUser,
            onPin = onTogglePin,
            onDelete = onDeleteEvent,
            isFollowing = { pubkey -> contactRepo.isFollowing(pubkey) },
            userPubkey = userPubkey,
            nip05Repo = nip05Repo,
            onHashtagClick = onHashtagClick,
            onRelayClick = onRelayClick,
            onArticleClick = onArticleClick,
            onPayInvoice = onPayInvoice,
            onGroupRoom = onGroupRoom,
            onLiveStreamClick = onLiveStreamClick,
            fetchGroupPreview = fetchGroupPreview,
            onAddEmojiSet = onAddEmojiSet,
            onRemoveEmojiSet = onRemoveEmojiSet,
            isEmojiSetAdded = isEmojiSetAdded,
            onPollVote = onPollVote,
            resolvedEmojisProvider = { resolvedEmojisState.value },
            unicodeEmojisProvider = { unicodeEmojisState.value },
            onOpenEmojiLibrary = onOpenEmojiLibrary
        )
    }

    val zapDisabledContext = LocalContext.current
    val zapDisabledMessage = stringResource(R.string.zap_private_requires_dm_relays)
    val onZapDisabledTap: () -> Unit = {
        Toast.makeText(zapDisabledContext, zapDisabledMessage, Toast.LENGTH_SHORT).show()
    }

    val expandBranch: (String) -> Unit = { anchorId ->
        listState.layoutInfo.visibleItemsInfo.firstOrNull()?.let { first ->
            restoreAnchor = first.key to listState.firstVisibleItemScrollOffset
        }
        viewModel.expandBranch(anchorId)
    }
    val openFold: (String) -> Unit = { anchorId ->
        listState.layoutInfo.visibleItemsInfo.firstOrNull()?.let { first ->
            restoreAnchor = first.key to listState.firstVisibleItemScrollOffset
        }
        viewModel.openFold(anchorId)
    }

    val focalEvent = (flatThread.firstOrNull() as? ThreadItem.Post)?.event
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.thread_title), style = MaterialTheme.typography.titleSmall) },
                navigationIcon = {
                    BackButton(onClick = onBack)
                }
            )
        },
        bottomBar = {
            // Always targets the note this thread was opened on — never
            // whatever is scrolled into view. To reply to a specific reply,
            // tap that note's reply icon.
            val replyTarget = viewModel.composerDefaultParent ?: focalEvent
            ThreadReplyBar(
                enabled = replyTarget != null,
                onClick = { replyTarget?.let { onReply(it) } }
            )
        }
    ) { padding ->
        if (isLoading && flatThread.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else {
            val spamThread by viewModel.spamThread.collectAsState()
            val spamExpanded by viewModel.spamExpanded.collectAsState()
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(items = flatThread, key = { it.key }, contentType = { it.contentType }) { item ->
                        if (item !is ThreadItem.Post) {
                            // Folded subtree — expand inline, anchoring the note above the button.
                            if (item is ThreadItem.CollapsedReplies) {
                                CollapsedRepliesRow(
                                    item = item,
                                    onExpand = { expandBranch(item.anchor.id) },
                                    modifier = Modifier.animateItem()
                                )
                            } else if (item is ThreadItem.OutsideReplies) {
                                OutsideRepliesRow(
                                    item = item,
                                    onExpand = { openFold(item.anchor.id) },
                                    modifier = Modifier.animateItem()
                                )
                            }
                        } else {
                            val event = item.event
                            val depth = item.depth
                            val profileData = eventRepo.getProfileData(event.pubkey)
                            val userEmojis = reactionVersion.let { userPubkey?.let { eventRepo.getUserReactionEmojis(event.id, it) } ?: emptySet() }
                            val reactionDetails = reactionVersion.let { eventRepo.getReactionDetails(event.id) }
                            val zapDetailsList = zapVersion.let { eventRepo.getZapDetails(event.id) }
                            val repostPubkeys = repostVersion.let { eventRepo.getReposterPubkeys(event.id) }
                            val hasUserReposted = repostVersion.let { eventRepo.hasUserReposted(event.id) }
                            val hasUserZapped = zapVersion.let { eventRepo.hasUserZapped(event.id) }
                            val eventReactionEmojiUrls = reactionVersion.let { eventRepo.getReactionEmojiUrls(event.id) }
                            val relayIcons = remember(relaySourceVersion, event.id) {
                                eventRepo.getEventRelays(event.id).map { url ->
                                    url to relayInfoRepo?.getIconUrl(url)
                                }
                            }
                            val pollVoteCounts = remember(pollVoteVersion, event.id) {
                                if (event.kind == 1068) eventRepo.getPollVoteCounts(event.id) else emptyMap()
                            }
                            val pollTotalVotes = remember(pollVoteVersion, event.id) {
                                if (event.kind == 1068) eventRepo.getPollTotalVotes(event.id) else 0
                            }
                            val userPollVotes = remember(pollVoteVersion, event.id) {
                                if (event.kind == 1068) eventRepo.getUserPollVotes(event.id) else emptyList()
                            }
                            val zapPollSatsCounts = remember(pollVoteVersion, event.id) {
                                if (event.kind == 6969) eventRepo.getZapPollSatsCounts(event.id) else emptyMap()
                            }
                            val zapPollTotalSats = remember(pollVoteVersion, event.id) {
                                if (event.kind == 6969) eventRepo.getZapPollTotalSats(event.id) else 0L
                            }
                            val userZapPollVote = remember(pollVoteVersion, event.id) {
                                if (event.kind == 6969) eventRepo.getUserZapPollVote(event.id) else null
                            }
                            val indentPadding = threadIndentDp(depth)
                            val lineColor = MaterialTheme.colorScheme.outlineVariant
                            val showConnector = depth > 0
                            // Until the first post loads, its replies are also at depth 0.
                            val isMainPost = event.id == focalEvent?.id && !Nip10.isReply(event)
                            Box(
                                modifier = Modifier
                                    .animateItem()
                                    .fillMaxWidth()
                                    .threadConnector(
                                        show = showConnector,
                                        indent = indentPadding,
                                        lineColor = lineColor,
                                        dashedTop = item.connectorStartsMidAir
                                    )
                            ) {
                                // The opened post shows its pictures whole (#71).
                                CompositionLocalProvider(LocalWholeMedia provides (event.id == focalEvent?.id)) {
                                if (isGalleryEvent(event)) {
                                    GalleryCard(
                                        event = event,
                                        profile = profileData,
                                        onReply = { onReply(event) },
                                        onProfileClick = { onProfileClick(event.pubkey) },
                                        onNavigateToProfile = onProfileClick,
                                        onNoteClick = { onNoteClick(event) },
                                        onReact = { emoji -> onReact(event, emoji) },
                                        userReactionEmojis = userEmojis,
                                        onRepost = { onRepost(event) },
                                        onQuote = { onQuote(event) },
                                        hasUserReposted = hasUserReposted,
                                        onZap = { onZap(event) },
                                        hasUserZapped = hasUserZapped,
                                        isZapAnimating = event.id in zapAnimatingIds,
                                        isZapInProgress = event.id in zapInProgressIds,
                                        eventRepo = eventRepo,
                                        reactionDetails = reactionDetails,
                                        zapDetails = zapDetailsList,
                                        repostDetails = repostPubkeys,
                                        reactionEmojiUrls = eventReactionEmojiUrls,
                                        resolvedEmojis = resolvedEmojis,
                                        unicodeEmojis = unicodeEmojis,
                                        onOpenEmojiLibrary = onOpenEmojiLibrary,
                                        relayIcons = relayIcons,
                                        onNavigateToProfileFromDetails = onProfileClick,
                                        onFollowAuthor = { onToggleFollow(event.pubkey) },
                                        onBlockAuthor = { onBlockUser(event.pubkey) },
                                        isFollowingAuthor = followList.let { contactRepo.isFollowing(event.pubkey) },
                                        isOwnEvent = event.pubkey == userPubkey,
                                        onAddToList = { onAddToList(event.id) },
                                        isInList = event.id in listedIds,
                                        onPin = { onTogglePin(event.id) },
                                        isPinned = event.id in pinnedIds,
                                        onDelete = { onDeleteEvent(event.id, event.kind) },
                                        nip05Repo = nip05Repo,
                                        onQuotedNoteClick = onQuotedNoteClick,
                                        noteActions = noteActions,
                                        showDivider = isMainPost,
                                        avatarSize = if (isMainPost) 40 else 28,
                                        modifier = Modifier.padding(start = indentPadding)
                                    )
                                } else {
                                    PostCard(
                                        event = event,
                                        profile = profileData,
                                        onReply = { onReply(event) },
                                        onProfileClick = { onProfileClick(event.pubkey) },
                                        onNavigateToProfile = onProfileClick,
                                        onNoteClick = { onNoteClick(event) },
                                        onReact = { emoji -> onReact(event, emoji) },
                                        userReactionEmojis = userEmojis,
                                        onRepost = { onRepost(event) },
                                        onQuote = { onQuote(event) },
                                        hasUserReposted = hasUserReposted,
                                        onZap = { onZap(event) },
                                        onZapLongPress = { onZapInstant(event) },
                                        hasUserZapped = hasUserZapped,
                                        isZapAnimating = event.id in zapAnimatingIds,
                                        isZapInProgress = event.id in zapInProgressIds,
                                        eventRepo = eventRepo,
                                        reactionDetails = reactionDetails,
                                        zapDetails = zapDetailsList,
                                        repostDetails = repostPubkeys,
                                        reactionEmojiUrls = eventReactionEmojiUrls,
                                        resolvedEmojis = resolvedEmojis,
                                        unicodeEmojis = unicodeEmojis,
                                        onOpenEmojiLibrary = onOpenEmojiLibrary,
                                        relayIcons = relayIcons,
                                        onNavigateToProfileFromDetails = onProfileClick,
                                        onFollowAuthor = { onToggleFollow(event.pubkey) },
                                        onBlockAuthor = { onBlockUser(event.pubkey) },
                                        isFollowingAuthor = followList.let { contactRepo.isFollowing(event.pubkey) },
                                        isOwnEvent = event.pubkey == userPubkey,
                                        isPrivate = eventRepo.isPrivate(event.id),
                                        zapEnabled = !eventRepo.isPrivate(event.id) || canPrivateZapFor(event),
                                        onZapDisabledTap = onZapDisabledTap,
                                        onAddToList = { onAddToList(event.id) },
                                        isInList = event.id in listedIds,
                                        onPin = { onTogglePin(event.id) },
                                        isPinned = event.id in pinnedIds,
                                        onDelete = { onDeleteEvent(event.id, event.kind) },
                                        nip05Repo = nip05Repo,
                                        onQuotedNoteClick = onQuotedNoteClick,
                                        noteActions = noteActions,
                                        pollVoteCounts = pollVoteCounts,
                                        pollTotalVotes = pollTotalVotes,
                                        userPollVotes = userPollVotes,
                                        onPollVote = { optionIds -> onPollVote(event.id, optionIds) },
                                        zapPollSatsCounts = zapPollSatsCounts,
                                        zapPollTotalSats = zapPollTotalSats,
                                        userZapPollVote = userZapPollVote,
                                        onZapPollVote = { idx -> onZapPollVote(event.id, idx) },
                                        showDivider = isMainPost,
                                        avatarSize = if (isMainPost) 40 else 28,
                                        textStyle = if (isMainPost) MaterialTheme.typography.mainPost
                                            else MaterialTheme.typography.bodyLarge,
                                        showFullText = isMainPost,
                                        modifier = Modifier.padding(start = indentPadding)
                                    )
                                }
                            }
}
                        }
                    }

                    if (spamThread.isNotEmpty()) {
                        item(key = "spam_toggle") {
                            SpamToggle(
                                count = spamThread.size,
                                expanded = spamExpanded,
                                onToggle = { viewModel.toggleSpamExpanded() }
                            )
                        }
                        if (spamExpanded) {
                            items(items = spamThread, key = { "spam_${it.first.id}" }, contentType = { "post" }) { (event, _) ->
                                val profileData = eventRepo.getProfileData(event.pubkey)
                                val userEmojis = reactionVersion.let { userPubkey?.let { eventRepo.getUserReactionEmojis(event.id, it) } ?: emptySet() }
                                val reactionDetails = reactionVersion.let { eventRepo.getReactionDetails(event.id) }
                                val zapDetailsList = zapVersion.let { eventRepo.getZapDetails(event.id) }
                                val repostPubkeys = repostVersion.let { eventRepo.getReposterPubkeys(event.id) }
                                val hasUserReposted = repostVersion.let { eventRepo.hasUserReposted(event.id) }
                                val hasUserZapped = zapVersion.let { eventRepo.hasUserZapped(event.id) }
                                val eventReactionEmojiUrls = reactionVersion.let { eventRepo.getReactionEmojiUrls(event.id) }
                                val relayIcons = remember(relaySourceVersion, event.id) {
                                    eventRepo.getEventRelays(event.id).map { url -> url to relayInfoRepo?.getIconUrl(url) }
                                }
                                Column {
                                    PostCard(
                                        event = event,
                                        profile = profileData,
                                        onReply = { onReply(event) },
                                        onProfileClick = { onProfileClick(event.pubkey) },
                                        onNavigateToProfile = onProfileClick,
                                        onNoteClick = { onNoteClick(event) },
                                        onReact = { emoji -> onReact(event, emoji) },
                                        userReactionEmojis = userEmojis,
                                        onRepost = { onRepost(event) },
                                        onQuote = { onQuote(event) },
                                        hasUserReposted = hasUserReposted,
                                        onZap = { onZap(event) },
                                        onZapLongPress = { onZapInstant(event) },
                                        hasUserZapped = hasUserZapped,
                                        isZapAnimating = event.id in zapAnimatingIds,
                                        isZapInProgress = event.id in zapInProgressIds,
                                        eventRepo = eventRepo,
                                        reactionDetails = reactionDetails,
                                        zapDetails = zapDetailsList,
                                        repostDetails = repostPubkeys,
                                        reactionEmojiUrls = eventReactionEmojiUrls,
                                        resolvedEmojis = resolvedEmojis,
                                        unicodeEmojis = unicodeEmojis,
                                        onOpenEmojiLibrary = onOpenEmojiLibrary,
                                        relayIcons = relayIcons,
                                        onNavigateToProfileFromDetails = onProfileClick,
                                        onFollowAuthor = { onToggleFollow(event.pubkey) },
                                        onBlockAuthor = { onBlockUser(event.pubkey) },
                                        isFollowingAuthor = followList.let { contactRepo.isFollowing(event.pubkey) },
                                        isOwnEvent = event.pubkey == userPubkey,
                                        isPrivate = eventRepo.isPrivate(event.id),
                                        zapEnabled = !eventRepo.isPrivate(event.id) || canPrivateZapFor(event),
                                        onZapDisabledTap = onZapDisabledTap,
                                        onAddToList = { onAddToList(event.id) },
                                        isInList = event.id in listedIds,
                                        onPin = { onTogglePin(event.id) },
                                        isPinned = event.id in pinnedIds,
                                        onDelete = { onDeleteEvent(event.id, event.kind) },
                                        nip05Repo = nip05Repo,
                                        onQuotedNoteClick = onQuotedNoteClick,
                                        noteActions = noteActions,
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(end = 16.dp, bottom = 4.dp),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(onClick = { viewModel.markNotSpam(event.pubkey) }) {
                                            Text(
                                                stringResource(R.string.thread_not_spam),
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                BackToTopPill(listState)
            }
        }
    }
}

@Composable
private fun SpamToggle(count: Int, expanded: Boolean, onToggle: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        shape = MaterialTheme.shapes.small,
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        onClick = onToggle
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = pluralStringResource(R.plurals.thread_hidden_spam, count, count),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (expanded) stringResource(R.string.thread_tap_to_hide)
                else stringResource(R.string.thread_tap_to_show),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ThreadReplyBar(
    enabled: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
    ) {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 1.dp
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled, onClick = onClick)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp)
                ) {
                    Text(
                        text = stringResource(R.string.reply_placeholder),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Icon(
                        painter = painterResource(R.drawable.ic_satori_pen),
                        // The text beside it already says Reply.
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
