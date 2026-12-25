package io.github.letdown2491.satori.ui.screen

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import io.github.letdown2491.satori.ui.util.AmountFormatter
import androidx.compose.runtime.mutableIntStateOf
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.outlined.AddReaction
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CurrencyBitcoin
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.FlatNotificationItem
import io.github.letdown2491.satori.nostr.Nip10
import io.github.letdown2491.satori.nostr.Nip19
import io.github.letdown2491.satori.nostr.Nip30
import io.github.letdown2491.satori.nostr.Nip69
import io.github.letdown2491.satori.nostr.Nip88
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NotificationSummary
import io.github.letdown2491.satori.nostr.NotificationType
import io.github.letdown2491.satori.nostr.ProfileData
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.InterfacePreferences
import io.github.letdown2491.satori.repo.MentionCandidate
import io.github.letdown2491.satori.repo.Nip05Repository
import io.github.letdown2491.satori.ui.component.BackButton
import io.github.letdown2491.satori.ui.component.EmojiReactionPopup
import io.github.letdown2491.satori.ui.component.EmojiShortcodePopup
import io.github.letdown2491.satori.ui.component.GalleryCard
import io.github.letdown2491.satori.ui.component.LightningAnimation
import io.github.letdown2491.satori.ui.component.OutsideNotificationsRow
import io.github.letdown2491.satori.ui.component.PostCard
import io.github.letdown2491.satori.ui.component.ProfilePicture
import io.github.letdown2491.satori.ui.component.QuoteBlock
import io.github.letdown2491.satori.ui.component.TextButton
import io.github.letdown2491.satori.ui.component.TopAppBar
import io.github.letdown2491.satori.ui.component.detectEmojiAutocomplete
import io.github.letdown2491.satori.ui.component.insertEmojiShortcode
import io.github.letdown2491.satori.ui.component.isGalleryEvent
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors
import io.github.letdown2491.satori.ui.theme.authorName
import io.github.letdown2491.satori.ui.theme.quotedPost
import io.github.letdown2491.satori.ui.theme.satoriSwitchColors
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.appLocale
import io.github.letdown2491.satori.ui.util.asString
import io.github.letdown2491.satori.ui.util.zapErrorTitle
import io.github.letdown2491.satori.ui.util.compactAge
import io.github.letdown2491.satori.viewmodel.NotificationFilter
import io.github.letdown2491.satori.viewmodel.NotificationsViewModel
import kotlinx.coroutines.flow.SharedFlow
import androidx.lifecycle.viewModelScope
import io.github.letdown2491.satori.viewmodel.ReplyDraft
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    viewModel: NotificationsViewModel,
    scrollToTopTrigger: Int = 0,
    userPubkey: String? = null,
    notifSoundEnabled: Boolean = true,
    onToggleNotifSound: () -> Unit = {},
    onBack: () -> Unit = {},
    onNoteClick: (String) -> Unit,
    onProfileClick: (String) -> Unit,
    onRefresh: () -> Unit = {},
    onSendReply: (NostrEvent, String, onDone: (sent: Boolean) -> Unit) -> Unit = { _, _, _ -> },
    onReply: (NostrEvent) -> Unit = {},
    onReact: (NostrEvent, String) -> Unit = { _, _ -> },
    onRepost: (NostrEvent) -> Unit = {},
    onQuote: (NostrEvent) -> Unit = {},
    onZap: (NostrEvent) -> Unit = {},
    onZapInstant: (NostrEvent) -> Unit = onZap,
    onFollowToggle: (String) -> Unit = {},
    onBlockUser: (String) -> Unit = {},
    onMuteThread: (String) -> Unit = {},
    onAddToList: (String) -> Unit = {},
    nip05Repo: Nip05Repository? = null,
    isZapAnimating: (String) -> Boolean = { false },
    isZapInProgress: (String) -> Boolean = { false },
    isInList: (String) -> Boolean = { false },
    resolvedEmojis: Map<String, String> = emptyMap(),
    unicodeEmojis: List<String> = emptyList(),
    onOpenEmojiLibrary: (() -> Unit)? = null,
    zapError: SharedFlow<UiText>? = null,
    onPollVote: (String, List<String>) -> Unit = { _, _ -> },
    onZapPollVote: (String, Int) -> Unit = { _, _ -> },
    onUploadMedia: (List<Uri>, onUrl: (String) -> Unit) -> Unit = { _, _ -> },
    onSendDm: (peerPubkey: String, content: String, onDone: (sent: Boolean) -> Unit) -> Unit = { _, _, _ -> },
    onDmReact: (peerPubkey: String, rumorId: String, senderPubkey: String, emoji: String) -> Unit = { _, _, _, _ -> },
    onDmZap: (peerPubkey: String, rumorId: String, senderPubkey: String) -> Unit = { _, _, _ -> },
    dmZapSats: (senderPubkey: String) -> Long = { 0L },
    onDmConversationClick: (conversationKey: String) -> Unit = {},
    onPayInvoice: (suspend (String) -> Boolean)? = null,
    onGroupRoom: ((String, String) -> Unit)? = null,
    /** Navigate to a group room and scroll to a specific message (from group notification click). */
    onGroupNotificationClick: ((groupChatId: String, messageId: String) -> Unit)? = null,
    /** Look up group message content, group name, and emoji tags. */
    resolveGroupMessage: ((groupChatId: String, messageId: String) -> Triple<String?, String?, Map<String, String>>)? = null,
    fetchGroupPreview: (suspend (String, String) -> io.github.letdown2491.satori.repo.GroupPreview?)? = null,
    onAddEmojiSet: ((String, String) -> Unit)? = null,
    onRemoveEmojiSet: ((String, String) -> Unit)? = null,
    isEmojiSetAdded: ((String, String) -> Boolean)? = null,
) {
    val notifications by viewModel.filteredFlatNotifications.collectAsState()
    val outside by viewModel.filteredOutsideNotifications.collectAsState()
    var outsideOpen by rememberSaveable { mutableStateOf(false) }
    // Opened, the folded ones sit right under their row, above the others.
    val rows = remember(notifications, outside, outsideOpen) {
        if (outsideOpen) outside + notifications else notifications
    }
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val enabledTypes by viewModel.enabledTypes.collectAsState()
    val chatRoomsEnabled by viewModel.chatRoomsEnabled.collectAsState()
    val summary by viewModel.summary24h.collectAsState()
    val eventRepo = viewModel.eventRepository
    val listState = rememberLazyListState()
    var showFilterSheet by remember { mutableStateOf(false) }
    val profileVersion = eventRepo?.profileVersion?.collectAsState()?.value ?: 0

    // Row expansion lives on the view model, which resolves each row against
    // the current feed style — expanded-by-default, or the one-at-a-time
    // accordion. See NotificationsViewModel.isRowExpanded.
    val feedStyle by viewModel.feedStyle.collectAsState()
    val collapsedIds by viewModel.collapsedItemIds.collectAsState()
    val expandedId by viewModel.expandedItemId.collectAsState()

    // Track inline replies sent by user: replyEventId -> list of sent content strings
    // Outlives the screen: the draft waits for the result wherever the user goes.
    val sendScope = viewModel.viewModelScope
    var inlineReplies by remember { mutableStateOf(mapOf<String, List<String>>()) }

    // Track inline DM replies sent by user: peerPubkey -> list of sent content strings
    var inlineDmReplies by remember { mutableStateOf(mapOf<String, List<String>>()) }

    // Mention autocomplete state
    val mentionQuery by viewModel.mentionQuery.collectAsState()
    val mentionCandidates by viewModel.mentionCandidates.collectAsState()
    val resolveDisplayName: (String) -> String? = remember(eventRepo) {
        { bech32 ->
            try {
                val data = Nip19.decodeNostrUri("nostr:$bech32")
                if (data is io.github.letdown2491.satori.nostr.NostrUriData.ProfileRef) {
                    eventRepo?.getProfileData(data.pubkey)?.displayString
                } else null
            } catch (_: Exception) { null }
        }
    }

    // Version flows for PostCard cache invalidation
    val reactionVersion = eventRepo?.reactionVersion?.collectAsState()?.value ?: 0
    val zapVersion = eventRepo?.zapVersion?.collectAsState()?.value ?: 0
    val repostVersion = eventRepo?.repostVersion?.collectAsState()?.value ?: 0
    val pollVoteVersion = eventRepo?.pollVoteVersion?.collectAsState()?.value ?: 0
    val followListSize = viewModel.contactRepository?.followList?.collectAsState()?.value?.size ?: 0

    val postCardParams = remember(
        eventRepo, userPubkey, profileVersion, reactionVersion, zapVersion,
        repostVersion, followListSize, resolvedEmojis, unicodeEmojis, pollVoteVersion
    ) {
        NotifPostCardParams(
            eventRepo = eventRepo,
            userPubkey = userPubkey,
            profileVersion = profileVersion,
            reactionVersion = reactionVersion,
            zapVersion = zapVersion,
            repostVersion = repostVersion,
            followListSize = followListSize,
            resolvedEmojis = resolvedEmojis,
            unicodeEmojis = unicodeEmojis,
            onOpenEmojiLibrary = onOpenEmojiLibrary,
            isFollowing = { viewModel.isFollowing(it) },
            onNoteClick = onNoteClick,
            onProfileClick = onProfileClick,
            onReply = onReply,
            onReact = onReact,
            onRepost = onRepost,
            onQuote = onQuote,
            onZap = onZap,
            onZapInstant = onZapInstant,
            onFollowToggle = onFollowToggle,
            onBlockUser = onBlockUser,
            onMuteThread = onMuteThread,
            onAddToList = onAddToList,
            nip05Repo = nip05Repo,
            isZapAnimating = isZapAnimating,
            isZapInProgress = isZapInProgress,
            isInList = isInList,
            pollVoteVersion = pollVoteVersion,
            onPollVote = onPollVote,
            onZapPollVote = onZapPollVote,
            onPayInvoice = onPayInvoice,
            onGroupRoom = onGroupRoom,
            fetchGroupPreview = fetchGroupPreview,
            onAddEmojiSet = onAddEmojiSet,
            onRemoveEmojiSet = onRemoveEmojiSet,
            isEmojiSetAdded = isEmojiSetAdded
        )
    }

    var zapErrorMessage by remember { mutableStateOf<UiText?>(null) }
    LaunchedEffect(Unit) {
        zapError?.collect { error -> zapErrorMessage = error }
    }
    if (zapErrorMessage != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { zapErrorMessage = null },
            title = { Text(stringResource(zapErrorTitle(zapErrorMessage))) },
            text = { Text(zapErrorMessage?.asString().orEmpty()) },
            confirmButton = {
                TextButton(onClick = { zapErrorMessage = null }) { Text(stringResource(R.string.btn_ok)) }
            }
        )
    }

    var handledScrollTrigger by rememberSaveable { mutableIntStateOf(scrollToTopTrigger) }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger != handledScrollTrigger) {
            handledScrollTrigger = scrollToTopTrigger
            listState.scrollToItem(0)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.nav_notifications),
                            maxLines = 1
                        )
                        Text(
                            text = stringResource(R.string.notif_last_24h),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                },
                navigationIcon = {
                    BackButton(onClick = onBack)
                },
                actions = {
                    val isExpandedFeed = feedStyle == InterfacePreferences.NotificationFeedStyle.EXPANDED
                    IconButton(onClick = {
                        viewModel.setFeedStyle(
                            if (isExpandedFeed) InterfacePreferences.NotificationFeedStyle.COMPACT
                            else InterfacePreferences.NotificationFeedStyle.EXPANDED
                        )
                    }) {
                        Icon(
                            if (isExpandedFeed) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore,
                            contentDescription = if (isExpandedFeed) stringResource(R.string.cd_notif_style_compact)
                                                 else stringResource(R.string.cd_notif_style_expanded)
                        )
                    }
                    val allEnabled = enabledTypes.size == NotificationFilter.entries.size && chatRoomsEnabled
                    IconButton(onClick = { showFilterSheet = true }) {
                        Icon(
                            Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.cd_filter_notifications),
                            tint = if (allEnabled) MaterialTheme.colorScheme.onSurface
                                   else MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = onToggleNotifSound) {
                        Icon(
                            if (notifSoundEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = if (notifSoundEnabled) stringResource(R.string.cd_mute_notifications)
                                                 else stringResource(R.string.cd_unmute_notifications)
                        )
                    }
                }
            )
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel.refresh(onRefresh) },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
        if (notifications.isEmpty() && outside.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(64.dp))
                Text(
                    stringResource(R.string.error_no_notifications),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize()
            ) {
                item(key = "summary_24h", contentType = "summary") {
                    DailySummaryBar(
                        summary = summary,
                        enabledTypes = enabledTypes,
                        onFilterSelect = { filter ->
                            if (enabledTypes == setOf(filter)) {
                                viewModel.enableAll()
                            } else {
                                viewModel.isolateType(filter)
                            }
                        }
                    )
                }
                if (outside.isNotEmpty()) {
                    item(key = "outside_network", contentType = "outside") {
                        OutsideNotificationsRow(
                            count = outside.size,
                            open = outsideOpen,
                            onToggle = { outsideOpen = !outsideOpen },
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
                val headerRows = if (outside.isEmpty()) 1 else 2
                itemsIndexed(items = rows, key = { _, it -> it.id }, contentType = { _, _ -> "notification" }) { index, item ->
                    val isExpanded = viewModel.isRowExpanded(item, feedStyle, collapsedIds, expandedId)
                    val itemIndex = index + headerRows
                    val coroutineScope = rememberCoroutineScope()
                    ZenNotificationRow(
                        item = item,
                        resolveProfile = { viewModel.getProfileData(it) },
                        eventRepo = eventRepo,
                        profileVersion = profileVersion,
                        isExpanded = isExpanded,
                        inlineReplies = inlineReplies[item.replyEventId ?: ""] ?: emptyList(),
                        inlineDmReplies = inlineDmReplies[item.dmPeerPubkey ?: ""] ?: emptyList(),
                        userPubkey = userPubkey,
                        postCardParams = postCardParams,
                        resolvedEmojis = resolvedEmojis,
                        onClick = {
                            if (item.type == NotificationType.DM_REACTION && item.dmPeerPubkey != null) {
                                onDmConversationClick(item.dmPeerPubkey)
                            } else {
                                viewModel.toggleRowExpansion(item)
                            }
                        },
                        onProfileClick = onProfileClick,
                        draftFor = viewModel::draft,
                        // Only shown as sent once it was.
                        onSendReply = { replyToEvent, content, onDone ->
                            val key = item.replyEventId ?: ""
                            onSendReply(replyToEvent, content) { sent ->
                                sendScope.launch {
                                    if (sent) inlineReplies = inlineReplies + (key to (inlineReplies[key].orEmpty() + content))
                                    onDone(sent)
                                }
                            }
                        },
                        onSendDm = { peerPubkey, content, onDone ->
                            onSendDm(peerPubkey, content) { sent ->
                                sendScope.launch {
                                    if (sent) inlineDmReplies = inlineDmReplies + (peerPubkey to (inlineDmReplies[peerPubkey].orEmpty() + content))
                                    onDone(sent)
                                }
                            }
                        },
                        onDmReact = onDmReact,
                        onDmZap = onDmZap,
                        dmZapSats = dmZapSats,
                        onUploadMedia = onUploadMedia,
                        onReplyFocused = {
                            coroutineScope.launch {
                                // Wait for keyboard to appear and layout to settle
                                kotlinx.coroutines.delay(300)
                                // Find how tall this item is in the current layout
                                val itemInfo = listState.layoutInfo.visibleItemsInfo
                                    .firstOrNull { it.key == item.id }
                                val itemHeight = itemInfo?.size ?: 0
                                // Visible height after keyboard takes ~half the screen
                                val visibleHeight = listState.layoutInfo.viewportSize.height
                                // Offset so the bottom of the item (where composer is)
                                // aligns with the bottom of the visible area
                                val offset = (itemHeight - visibleHeight * 3 / 5).coerceAtLeast(0)
                                listState.animateScrollToItem(index = itemIndex, scrollOffset = offset)
                            }
                        },
                        mentionQuery = mentionQuery,
                        mentionCandidates = mentionCandidates,
                        onMentionDetect = { tfv -> viewModel.detectMentionQuery(tfv) },
                        onMentionSelect = { candidate, text, cursor -> viewModel.selectMention(candidate, text, cursor) },
                        onMentionClear = { viewModel.clearMentionState() },
                        resolveDisplayName = resolveDisplayName,
                        onGroupNotificationClick = onGroupNotificationClick,
                        resolveGroupMessage = resolveGroupMessage
                    )
                }
            }
        }
        } // PullToRefreshBox
    }

    if (showFilterSheet) {
        NotificationFilterSheet(
            enabledTypes = enabledTypes,
            chatRoomsEnabled = chatRoomsEnabled,
            onToggleType = { viewModel.toggleType(it) },
            onToggleChatRooms = { viewModel.toggleChatRooms() },
            onEnableAll = { viewModel.enableAll() },
            onDisableAll = { viewModel.disableAll() },
            onDismiss = { showFilterSheet = false }
        )
    }
}

// ── Filter Bottom Sheet ─────────────────────────────────────────────────

@Composable
private fun NotificationFilter.icon(): Painter = when (this) {
    NotificationFilter.REPLIES -> painterResource(R.drawable.ic_satori_reply)
    NotificationFilter.REACTIONS -> painterResource(R.drawable.ic_satori_like)
    NotificationFilter.ZAPS -> zapIcon()
    NotificationFilter.REPOSTS -> painterResource(R.drawable.ic_satori_boost)
    NotificationFilter.MENTIONS -> rememberVectorPainter(Icons.Outlined.AlternateEmail)
    NotificationFilter.VOTES -> rememberVectorPainter(Icons.Outlined.BarChart)
    NotificationFilter.DMS -> painterResource(R.drawable.ic_satori_messages)
}

/** Follows the zap icon setting. */
@Composable
private fun zapIcon(): Painter =
    if (io.github.letdown2491.satori.ui.util.useBoltIcon()) painterResource(R.drawable.ic_satori_zap)
    else rememberVectorPainter(Icons.Outlined.CurrencyBitcoin)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotificationFilterSheet(
    enabledTypes: Set<NotificationFilter>,
    chatRoomsEnabled: Boolean,
    onToggleType: (NotificationFilter) -> Unit,
    onToggleChatRooms: () -> Unit,
    onEnableAll: () -> Unit,
    onDisableAll: () -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(bottom = 32.dp)) {
            Text(
                stringResource(R.string.notif_filter_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            NotificationFilter.entries.forEach { filter ->
                val enabled = filter in enabledTypes
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleType(filter) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        filter.icon(),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Text(
                        stringResource(filter.labelResId),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) MaterialTheme.colorScheme.onSurface
                               else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    androidx.compose.material3.Switch(
                        checked = enabled,
                        onCheckedChange = { onToggleType(filter) },
                        colors = satoriSwitchColors()
                    )
                }
            }

            // Chat rooms toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleChatRooms() }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Outlined.Forum,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(14.dp))
                Text(
                    stringResource(R.string.notif_chat_rooms),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (chatRoomsEnabled) MaterialTheme.colorScheme.onSurface
                           else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                androidx.compose.material3.Switch(
                    checked = chatRoomsEnabled,
                    onCheckedChange = { onToggleChatRooms() },
                    colors = satoriSwitchColors()
                )
            }

            // Enable All / Disable All
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TextButton(onClick = onEnableAll) {
                    Text(stringResource(R.string.notif_enable_all))
                }
                TextButton(onClick = onDisableAll) {
                    Text(stringResource(R.string.notif_disable_all))
                }
            }
        }
    }
}

// ── Zen Notification Row ────────────────────────────────────────────────

@Composable
private fun ZenNotificationRow(
    item: FlatNotificationItem,
    resolveProfile: (String) -> ProfileData?,
    eventRepo: EventRepository?,
    profileVersion: Int,
    isExpanded: Boolean = false,
    inlineReplies: List<String> = emptyList(),
    inlineDmReplies: List<String> = emptyList(),
    userPubkey: String? = null,
    postCardParams: NotifPostCardParams? = null,
    resolvedEmojis: Map<String, String> = emptyMap(),
    onClick: () -> Unit,
    onProfileClick: (String) -> Unit,
    draftFor: (String) -> ReplyDraft,
    onSendReply: (NostrEvent, String, onDone: (sent: Boolean) -> Unit) -> Unit = { _, _, _ -> },
    onSendDm: (String, String, onDone: (sent: Boolean) -> Unit) -> Unit = { _, _, _ -> },
    onDmReact: (String, String, String, String) -> Unit = { _, _, _, _ -> },
    onDmZap: (String, String, String) -> Unit = { _, _, _ -> },
    dmZapSats: (String) -> Long = { 0L },
    onUploadMedia: (List<Uri>, onUrl: (String) -> Unit) -> Unit = { _, _ -> },
    onReplyFocused: () -> Unit = {},
    mentionQuery: String? = null,
    mentionCandidates: List<MentionCandidate> = emptyList(),
    onMentionDetect: ((TextFieldValue) -> Unit)? = null,
    onMentionSelect: ((MentionCandidate, String, Int) -> TextFieldValue)? = null,
    onMentionClear: (() -> Unit)? = null,
    resolveDisplayName: ((String) -> String?)? = null,
    onGroupNotificationClick: ((groupChatId: String, messageId: String) -> Unit)? = null,
    resolveGroupMessage: ((groupChatId: String, messageId: String) -> Triple<String?, String?, Map<String, String>>)? = null
) {
    val profile = remember(profileVersion, item.actorPubkey) { resolveProfile(item.actorPubkey) }
    val displayName = profile?.displayString
        ?: item.actorPubkey.take(8) + "..." + item.actorPubkey.takeLast(4)

    Column(modifier = Modifier.fillMaxWidth()) {
        // Compact row — always visible
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Type icon / emoji on the left (with sats below for zaps)
            NotificationTypeIcon(item)
            Spacer(Modifier.width(8.dp))
            ProfilePicture(
                url = profile?.picture,
                size = 32,
                modifier = Modifier.clickable { onProfileClick(item.actorPubkey) }
            )
            Spacer(Modifier.width(8.dp))
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.authorName,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = actionText(item),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    // "+N more" when same-actor zap spam has been folded
                    // into this row. Visual signal only — the breakdown of
                    // individual zaps shows up in the expanded section.
                    if (item.type == NotificationType.ZAP && item.mergedZaps.isNotEmpty()) {
                        Spacer(Modifier.width(4.dp))
                        val extra = item.mergedZaps.size
                        Text(
                            text = pluralStringResource(R.plurals.rich_more, extra, extra),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    if (item.isPrivateReply || item.isPrivateReaction || item.isPrivateZap) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Outlined.VisibilityOff,
                            contentDescription = stringResource(R.string.btn_private),
                            modifier = Modifier.size(14.dp),
                            tint = SatoriThemeColors.paidColor
                        )
                    }
                }
                // The compact feed keeps the familiar icon + avatar row, with one post preview beneath it.
                if (!isExpanded) {
                    CompactNotificationPreview(
                        item = item,
                        eventRepo = eventRepo,
                        resolveGroupMessage = resolveGroupMessage
                    )
                }
                // Show voted option labels for NIP-88 polls
                if (isExpanded && item.type == NotificationType.VOTE && item.voteOptionIds.isNotEmpty()) {
                    val optionLabels = remember(item.referencedEventId, item.voteOptionIds) {
                        val pollEvent = eventRepo?.getEvent(item.referencedEventId)
                        if (pollEvent != null) {
                            val options = Nip88.parsePollOptions(pollEvent)
                            item.voteOptionIds.mapNotNull { id -> options.firstOrNull { it.id == id }?.label }
                        } else emptyList()
                    }
                    if (optionLabels.isNotEmpty()) {
                        Text(
                            text = optionLabels.joinToString(", "),
                            style = MaterialTheme.typography.bodySmall,
                            color = SatoriThemeColors.linkColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
                // Show voted option label for zap poll votes (kind 6969)
                if (isExpanded && item.type == NotificationType.ZAP && item.zapPollOptionIndex != null) {
                    val optionLabel = remember(item.referencedEventId, item.zapPollOptionIndex) {
                        val pollEvent = eventRepo?.getEvent(item.referencedEventId)
                        if (pollEvent != null) {
                            Nip69.parseZapPollOptions(pollEvent)
                                .firstOrNull { it.index == item.zapPollOptionIndex }?.label
                        } else null
                    }
                    if (optionLabel != null) {
                        Text(
                            text = stringResource(R.string.notif_voted, optionLabel),
                            style = MaterialTheme.typography.bodySmall,
                            color = SatoriThemeColors.linkColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (item.timestamp == 0L) "" else compactAge(item.timestamp, appLocale()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Expanded section
        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            if (item.type == NotificationType.DM) {
                DmExpansion(
                    item = item,
                    resolveProfile = resolveProfile,
                    profileVersion = profileVersion,
                    eventRepo = eventRepo,
                    inlineDmReplies = inlineDmReplies,
                    userPubkey = userPubkey,
                    draftFor = draftFor,
                    onSendDm = onSendDm,
                    onUploadMedia = onUploadMedia,
                    onProfileClick = onProfileClick,
                    onFocused = onReplyFocused,
                    resolvedEmojis = resolvedEmojis,
                    onDmReact = onDmReact,
                    onDmZap = onDmZap,
                    isDmZapInProgress = postCardParams?.isZapInProgress?.invoke(item.actorPubkey) ?: false,
                    isDmZapAnimating = postCardParams?.isZapAnimating?.invoke(item.actorPubkey) ?: false,
                    dmZapSats = dmZapSats(item.actorPubkey),
                    mentionQuery = mentionQuery,
                    mentionCandidates = mentionCandidates,
                    onMentionDetect = onMentionDetect,
                    onMentionSelect = onMentionSelect,
                    onMentionClear = onMentionClear,
                    resolveDisplayName = resolveDisplayName
                )
            } else if (item.groupChatId != null && onGroupNotificationClick != null) {
                // Group chat notifications (reactions, zaps, replies) — shown with group badge
                val resolveId = if (item.type == NotificationType.REPLY) item.replyEventId ?: item.referencedEventId
                    else item.referencedEventId
                val (msgContent, grpName, emojiTags) = remember(item.groupChatId, resolveId) {
                    resolveGroupMessage?.invoke(item.groupChatId, resolveId)
                        ?: Triple(null, null, emptyMap())
                }
                // For replies, also resolve the quoted original message (our message being replied to)
                val quotedContent = if (item.type == NotificationType.REPLY && item.replyEventId != null) {
                    remember(item.groupChatId, item.referencedEventId) {
                        resolveGroupMessage?.invoke(item.groupChatId, item.referencedEventId)?.first
                    }
                } else null
                val quotedAuthorName = if (quotedContent != null) {
                    remember(userPubkey) {
                        userPubkey?.let { eventRepo?.getProfileData(it)?.displayString }
                    }
                } else null
                GroupChatExpansion(
                    item = item,
                    eventRepo = eventRepo,
                    groupName = grpName,
                    messageContent = msgContent,
                    quotedContent = quotedContent,
                    quotedAuthorName = quotedAuthorName,
                    emojiMap = resolvedEmojis + emojiTags,
                    onProfileClick = onProfileClick,
                    onClick = {
                        val scrollTarget = item.replyEventId ?: item.referencedEventId
                        onGroupNotificationClick(item.groupChatId, scrollTarget)
                    }
                )
            } else if (item.type == NotificationType.REPLY) {
                ReplyExpansion(
                    item = item,
                    eventRepo = eventRepo,
                    resolveProfile = resolveProfile,
                    profileVersion = profileVersion,
                    inlineReplies = inlineReplies,
                    userPubkey = userPubkey,
                    postCardParams = postCardParams,
                    onProfileClick = onProfileClick,
                    draftFor = draftFor,
                    onSendReply = onSendReply,
                    onUploadMedia = onUploadMedia,
                    onReplyFocused = onReplyFocused,
                    resolvedEmojis = resolvedEmojis,
                    mentionQuery = mentionQuery,
                    mentionCandidates = mentionCandidates,
                    onMentionDetect = onMentionDetect,
                    onMentionSelect = onMentionSelect,
                    onMentionClear = onMentionClear,
                    resolveDisplayName = resolveDisplayName
                )
            } else if (item.type == NotificationType.DM_ZAP || item.type == NotificationType.PROFILE_ZAP) {
                ZapMessageExpansion(item = item)
            } else if (postCardParams != null && item.type != NotificationType.DM_REACTION) {
                // Wrap in a Column — `AnimatedVisibility` lays its content
                // out in a Box, so sibling composables would draw on top
                // of each other.
                //
                // Embedded note first, then the merged-zaps breakdown
                // below — mirrors iOS NotificationRowView, where the
                // referenced-note card precedes the per-zap breakdown
                // in the caption flow.
                Column(modifier = Modifier.fillMaxWidth()) {
                    NoteExpansion(
                        item = item,
                        params = postCardParams
                    )
                    if (item.type == NotificationType.ZAP && item.mergedZaps.isNotEmpty()) {
                        MergedZapsBreakdown(item = item)
                    }
                }
            }
        }
    }
}

// ── Merged-zaps breakdown (NotificationType.ZAP folded by view model) ───

/**
 * Inline list of every individual zap that was folded into this row by
 * `NotificationsViewModel.collapseSameActorZapSpam`. Primary first, then
 * merged duplicates in timestamp-desc order (the source list is already
 * sorted that way by the view model). Each line shows the per-zap sat
 * amount + optional comment so a genuine multi-zap conversation isn't
 * lost inside the rollup.
 */
@Composable
private fun MergedZapsBreakdown(item: FlatNotificationItem) {
    val all = listOf(item) + item.mergedZaps
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 56.dp, end = 16.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = if (item.zapGrains > 0) pluralStringResource(R.plurals.notif_zaps_total_grains, all.size, all.size, AmountFormatter.formatShort(item.totalZapGrains))
                else pluralStringResource(R.plurals.notif_zaps_total, all.size, all.size, AmountFormatter.formatShort(item.totalZapSats)),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        all.forEach { entry ->
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    text = if (entry.zapGrains > 0) stringResource(R.string.grains_amount, AmountFormatter.formatShort(entry.zapGrains))
                        else stringResource(R.string.sats_amount, AmountFormatter.formatShort(entry.zapSats)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.widthIn(min = 56.dp)
                )
                Spacer(Modifier.width(8.dp))
                val msg = entry.zapMessage.trim()
                if (msg.isNotEmpty()) {
                    Text(
                        text = "“$msg”",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Text(
                        text = "",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

// ── Zap Message Expansion (DM_ZAP, PROFILE_ZAP) ─────────────────────────

@Composable
private fun ZapMessageExpansion(item: FlatNotificationItem) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 56.dp, end = 16.dp, bottom = 12.dp)
    ) {
        val msg = item.zapMessage.trim()
        Text(
            text = if (msg.isNotEmpty()) "\u201C$msg\u201D" else stringResource(R.string.zap_no_message),
            style = MaterialTheme.typography.bodyMedium,
            color = if (msg.isNotEmpty()) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            fontStyle = if (msg.isEmpty()) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal
        )
    }
}

// ── Group Chat Expansion ────────────────────────────────────────────────

@Composable
private fun GroupChatExpansion(
    item: FlatNotificationItem,
    eventRepo: EventRepository?,
    groupName: String?,
    messageContent: String?,
    quotedContent: String? = null,
    quotedAuthorName: String? = null,
    emojiMap: Map<String, String> = emptyMap(),
    onProfileClick: (String) -> Unit,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 56.dp, end = 16.dp, bottom = 12.dp)
            .clickable(onClick = onClick)
    ) {
        // Group badge
        if (groupName != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 4.dp)
            ) {
                Icon(
                    Icons.Outlined.Forum,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = groupName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        // Message content
        QuoteBlock {
            Column {
                // For replies: show the quoted original message (our message) first
                if (quotedContent != null) {
                    Box(modifier = Modifier.padding(bottom = 8.dp)) {
                        Column {
                            Text(
                                text = quotedAuthorName ?: stringResource(R.string.dm_you),
                                style = MaterialTheme.typography.labelSmall,
                                color = SatoriThemeColors.linkColor,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = quotedContent,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (messageContent != null) {
                    io.github.letdown2491.satori.ui.component.RichContent(
                        content = messageContent,
                        style = MaterialTheme.typography.quotedPost,
                        color = MaterialTheme.colorScheme.onSurface,
                        emojiMap = emojiMap,
                        eventRepo = eventRepo,
                        onProfileClick = onProfileClick,
                        onNoteClick = {}
                    )
                } else {
                    Text(
                        text = stringResource(R.string.notif_message_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                    )
                }
            }
        }
    }
}

// ── Compact notification preview ────────────────────────────────────────

@Composable
private fun CompactNotificationPreview(
    item: FlatNotificationItem,
    eventRepo: EventRepository?,
    resolveGroupMessage: ((groupChatId: String, messageId: String) -> Triple<String?, String?, Map<String, String>>)? = null
) {
    // A reply previews the new reply itself; a quote previews the quoting post.
    // Reactions, reposts, zaps and votes preview the post they refer to.
    val groupMessageId = if (item.type == NotificationType.REPLY) {
        item.replyEventId ?: item.referencedEventId
    } else {
        item.referencedEventId
    }
    val groupContent = if (item.groupChatId != null && groupMessageId.isNotBlank()) {
        resolveGroupMessage?.invoke(item.groupChatId, groupMessageId)?.first
    } else null

    val directContent = when {
        !groupContent.isNullOrBlank() -> groupContent
        item.type == NotificationType.DM || item.type == NotificationType.DM_REACTION -> item.dmContent
        item.type == NotificationType.DM_ZAP || item.type == NotificationType.PROFILE_ZAP -> item.zapMessage
        else -> null
    }

    if (!directContent.isNullOrBlank()) {
        CompactPreviewText(directContent)
        return
    }

    val repo = eventRepo ?: return
    val eventId = when (item.type) {
        // A private reply may not be fetchable as a public event. In that case,
        // show its referenced parent post rather than attempting an invalid fetch.
        NotificationType.REPLY -> if (item.isPrivateReply) {
            item.referencedEventId
        } else {
            item.replyEventId ?: item.referencedEventId
        }
        NotificationType.QUOTE -> item.quoteEventId ?: item.referencedEventId
        else -> item.referencedEventId
    }.takeIf { it.isNotBlank() } ?: return

    val quotedVersion by repo.quotedEventVersion.collectAsState()
    val event = remember(eventId, quotedVersion) { repo.getEvent(eventId) }

    LaunchedEffect(repo, eventId) {
        if (repo.getEvent(eventId) == null) {
            repo.requestQuotedEvent(eventId)
        }
    }

    CompactPreviewText(event?.content)
}

@Composable
private fun CompactPreviewText(content: String?) {
    val previewLine = content
        ?.lineSequence()
        ?.firstOrNull { it.isNotBlank() }
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: return

    Text(
        text = previewLine,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 2.dp)
    )
}

// ── Note Expansion (non-reply types) ────────────────────────────────────

@Composable
private fun NoteExpansion(
    item: FlatNotificationItem,
    params: NotifPostCardParams
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
    ) {
        // For QUOTE: show the quote event (which embeds the quoted note via RichContent)
        // For all others: show the referenced note
        val eventId = when (item.type) {
            NotificationType.QUOTE -> item.quoteEventId ?: item.referencedEventId
            else -> item.referencedEventId
        }
        ReferencedNotePostCard(
            eventId = eventId,
            params = params
        )
    }
}

// ── DM Expansion ──────────────────────────────────────────────────────

@Composable
private fun DmExpansion(
    item: FlatNotificationItem,
    resolveProfile: (String) -> ProfileData?,
    profileVersion: Int,
    eventRepo: EventRepository? = null,
    inlineDmReplies: List<String> = emptyList(),
    userPubkey: String? = null,
    draftFor: (String) -> ReplyDraft,
    onSendDm: (String, String, onDone: (sent: Boolean) -> Unit) -> Unit = { _, _, _ -> },
    onUploadMedia: (List<Uri>, onUrl: (String) -> Unit) -> Unit = { _, _ -> },
    onProfileClick: (String) -> Unit = {},
    onFocused: () -> Unit = {},
    resolvedEmojis: Map<String, String> = emptyMap(),
    onDmReact: (peerPubkey: String, rumorId: String, senderPubkey: String, emoji: String) -> Unit = { _, _, _, _ -> },
    onDmZap: (peerPubkey: String, rumorId: String, senderPubkey: String) -> Unit = { _, _, _ -> },
    isDmZapInProgress: Boolean = false,
    isDmZapAnimating: Boolean = false,
    dmZapSats: Long = 0L,
    mentionQuery: String? = null,
    mentionCandidates: List<MentionCandidate> = emptyList(),
    onMentionDetect: ((TextFieldValue) -> Unit)? = null,
    onMentionSelect: ((MentionCandidate, String, Int) -> TextFieldValue)? = null,
    onMentionClear: (() -> Unit)? = null,
    resolveDisplayName: ((String) -> String?)? = null
) {
    val peerPubkey = item.dmPeerPubkey ?: return
    val rumorId = item.dmRumorId ?: ""
    var showEmojiPicker by remember { mutableStateOf(false) }
    var sentReactionEmoji by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
    ) {
        // Their message bubble — uses RichContent to render image/video URLs
        QuoteBlock(modifier = Modifier.padding(start = 56.dp, end = 16.dp)) {
            io.github.letdown2491.satori.ui.component.RichContent(
                content = item.dmContent ?: "",
                style = MaterialTheme.typography.quotedPost,
                color = MaterialTheme.colorScheme.onSurface,
                eventRepo = eventRepo,
                onProfileClick = onProfileClick,
                onNoteClick = {}
            )
        }

        // DM action bar — react and zap
        Row(
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 16.dp, top = 2.dp)
        ) {
            IconButton(
                onClick = { showEmojiPicker = true },
                modifier = Modifier.size(48.dp)
            ) {
                if (sentReactionEmoji != null) {
                    Text(text = sentReactionEmoji!!, fontSize = 16.sp)
                } else {
                    Icon(
                        Icons.Outlined.AddReaction,
                        contentDescription = stringResource(R.string.cd_react),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Box {
                IconButton(
                    onClick = { if (!isDmZapInProgress) onDmZap(peerPubkey, rumorId, item.actorPubkey) },
                    modifier = Modifier.size(48.dp)
                ) {
                    if (isDmZapInProgress) {
                        LightningAnimation(modifier = Modifier.size(18.dp))
                    } else {
                        Icon(
                            painter = zapIcon(),
                            contentDescription = stringResource(R.string.cd_zap),
                            tint = if (dmZapSats > 0) SatoriThemeColors.zapColor
                                   else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .wrapContentSize(unbounded = true, align = Alignment.Center)
                ) {
                    io.github.letdown2491.satori.ui.component.ZapBurstEffect(
                        isActive = isDmZapAnimating,
                        modifier = Modifier.size(100.dp)
                    )
                }
            }
            if (dmZapSats > 0 && !isDmZapInProgress) {
                Text(
                    text = io.github.letdown2491.satori.ui.util.AmountFormatter.formatShort(dmZapSats),
                    style = MaterialTheme.typography.labelSmall,
                    color = SatoriThemeColors.zapTextColor
                )
            }
        }

        // User's inline DM replies
        val userProfile = remember(profileVersion, userPubkey) {
            userPubkey?.let { resolveProfile(it) }
        }
        inlineDmReplies.forEach { content ->
            InlineSentReply(
                content = content,
                profile = userProfile,
                onProfileClick = onProfileClick,
                onNoteClick = {},
                resolvedEmojis = resolvedEmojis,
                modifier = Modifier.padding(start = 48.dp, top = 4.dp, end = 16.dp)
            )
        }

        // Inline DM composer — with media upload and GIF keyboard support
        InlineReplyComposer(
            draft = draftFor(peerPubkey),
            onSend = { content, onDone -> onSendDm(peerPubkey, content, onDone) },
            onUploadMedia = onUploadMedia,
            onFocused = onFocused,
            placeholder = stringResource(R.string.placeholder_message),
            resolvedEmojis = resolvedEmojis,
            mentionQuery = mentionQuery,
            mentionCandidates = mentionCandidates,
            onMentionDetect = onMentionDetect,
            onMentionSelect = onMentionSelect,
            onMentionClear = onMentionClear,
            resolveDisplayName = resolveDisplayName,
            modifier = Modifier.padding(start = 48.dp, top = 8.dp, end = 16.dp, bottom = 4.dp)
        )

        // Emoji reaction popup
        if (showEmojiPicker) {
            EmojiReactionPopup(
                onSelect = { emoji ->
                    onDmReact(peerPubkey, rumorId, item.actorPubkey, emoji)
                    sentReactionEmoji = emoji
                    showEmojiPicker = false
                },
                onDismiss = { showEmojiPicker = false }
            )
        }
    }
}

// ── Reply Expansion ────────────────────────────────────────────────────

@Composable
private fun ReplyExpansion(
    item: FlatNotificationItem,
    eventRepo: EventRepository?,
    resolveProfile: (String) -> ProfileData?,
    profileVersion: Int,
    inlineReplies: List<String>,
    userPubkey: String?,
    postCardParams: NotifPostCardParams?,
    onProfileClick: (String) -> Unit,
    draftFor: (String) -> ReplyDraft,
    onSendReply: (NostrEvent, String, onDone: (sent: Boolean) -> Unit) -> Unit,
    onUploadMedia: (List<Uri>, onUrl: (String) -> Unit) -> Unit = { _, _ -> },
    onReplyFocused: () -> Unit = {},
    resolvedEmojis: Map<String, String> = emptyMap(),
    mentionQuery: String? = null,
    mentionCandidates: List<MentionCandidate> = emptyList(),
    onMentionDetect: ((TextFieldValue) -> Unit)? = null,
    onMentionSelect: ((MentionCandidate, String, Int) -> TextFieldValue)? = null,
    onMentionClear: (() -> Unit)? = null,
    resolveDisplayName: ((String) -> String?)? = null
) {
    val replyEvent = remember(item.replyEventId) { item.replyEventId?.let { eventRepo?.getEvent(it) } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
    ) {
        // Original note (the note being replied to) — compact bordered card
        if (item.referencedEventId.isNotBlank() && postCardParams != null) {
            // "On your post" or "On Alice's post", from the shared design.
            val parentRepo = postCardParams.eventRepo
            val parentVersion = parentRepo?.quotedEventVersion?.collectAsState()?.value ?: 0
            val parentAuthor = remember(item.referencedEventId, parentVersion) {
                parentRepo?.getEvent(item.referencedEventId)?.pubkey
            }
            val parentName = remember(parentAuthor, postCardParams.profileVersion) {
                parentAuthor?.let { parentRepo?.getProfileData(it)?.displayString ?: (it.take(8) + "…") }
            }
            Text(
                text = when {
                    parentAuthor == null || parentAuthor == postCardParams.userPubkey ->
                        stringResource(R.string.notif_on_your_post)
                    else -> stringResource(R.string.notif_on_their_post, parentName ?: "")
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                ReferencedNotePostCard(
                    eventId = item.referencedEventId,
                    params = postCardParams
                )
            }
        }

        // The reply event — full PostCard with action bar
        if (replyEvent != null && postCardParams != null) {
            ReferencedNotePostCard(
                eventId = replyEvent.id,
                params = postCardParams
            )
        }

        // User's inline replies — rendered instantly from content, no event lookup needed
        val userProfile = remember(profileVersion, userPubkey) {
            userPubkey?.let { resolveProfile(it) }
        }
        inlineReplies.forEach { content ->
            SentNoteCard(
                content = content,
                profile = userProfile,
                eventRepo = postCardParams?.eventRepo,
                onProfileClick = onProfileClick,
                onNoteClick = postCardParams?.onNoteClick ?: {},
                resolvedEmojis = resolvedEmojis
            )
        }

        // Inline reply composer
        if (replyEvent != null) {
            InlineReplyComposer(
                draft = draftFor(replyEvent.id),
                onSend = { content, onDone -> onSendReply(replyEvent, content, onDone) },
                onUploadMedia = onUploadMedia,
                onFocused = onReplyFocused,
                placeholder = stringResource(R.string.reply_placeholder),
                resolvedEmojis = resolvedEmojis,
                mentionQuery = mentionQuery,
                mentionCandidates = mentionCandidates,
                onMentionDetect = onMentionDetect,
                onMentionSelect = onMentionSelect,
                onMentionClear = onMentionClear,
                resolveDisplayName = resolveDisplayName,
                modifier = Modifier.padding(start = 48.dp, top = 8.dp, end = 16.dp, bottom = 4.dp)
            )
        }
    }
}

// ── Referenced Note PostCard ────────────────────────────────────────────

@Composable
private fun ReferencedNotePostCard(
    eventId: String,
    params: NotifPostCardParams,
    relayHints: List<String> = emptyList()
) {
    val eventRepo = params.eventRepo ?: return

    val version by eventRepo.quotedEventVersion.collectAsState()
    val event = remember(eventId, version) { eventRepo.getEvent(eventId) }

    LaunchedEffect(eventId) {
        if (eventRepo.getEvent(eventId) == null) {
            eventRepo.requestQuotedEvent(eventId, relayHints)
        }
    }

    if (event == null) {
        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        return
    }

    val profile = remember(params.profileVersion, event.pubkey) {
        eventRepo.getProfileData(event.pubkey)
    }
    val userEmojis = remember(params.reactionVersion, event.id, params.userPubkey) {
        params.userPubkey?.let { eventRepo.getUserReactionEmojis(event.id, it) } ?: emptySet()
    }
    val reactionDetails = remember(params.reactionVersion, event.id) {
        eventRepo.getReactionDetails(event.id)
    }
    val zapDetails = remember(params.zapVersion, event.id) {
        eventRepo.getZapDetails(event.id)
    }
    val repostPubkeys = remember(params.repostVersion, event.id) {
        eventRepo.getReposterPubkeys(event.id)
    }
    val hasUserReposted = remember(params.repostVersion, event.id) {
        eventRepo.hasUserReposted(event.id)
    }
    val hasUserZapped = remember(params.zapVersion, event.id) {
        eventRepo.hasUserZapped(event.id)
    }
    val followingAuthor = remember(params.followListSize, event.pubkey) {
        params.isFollowing(event.pubkey)
    }
    val eventReactionEmojiUrls = remember(params.reactionVersion, event.id) {
        eventRepo.getReactionEmojiUrls(event.id)
    }
    val pollVoteCounts = remember(params.pollVoteVersion, event.id) {
        if (event.kind == 1068) eventRepo.getPollVoteCounts(event.id) else emptyMap()
    }
    val pollTotalVotes = remember(params.pollVoteVersion, event.id) {
        if (event.kind == 1068) eventRepo.getPollTotalVotes(event.id) else 0
    }
    val userPollVotes = remember(params.pollVoteVersion, event.id) {
        if (event.kind == 1068) eventRepo.getUserPollVotes(event.id) else emptyList()
    }
    val zapPollSatsCounts = remember(params.pollVoteVersion, event.id) {
        if (event.kind == 6969) eventRepo.getZapPollSatsCounts(event.id) else emptyMap()
    }
    val zapPollTotalSats = remember(params.pollVoteVersion, event.id) {
        if (event.kind == 6969) eventRepo.getZapPollTotalSats(event.id) else 0L
    }
    val userZapPollVote = remember(params.pollVoteVersion, event.id) {
        if (event.kind == 6969) eventRepo.getUserZapPollVote(event.id) else null
    }

    if (isGalleryEvent(event)) {
        GalleryCard(
            event = event,
            profile = profile,
            onReply = { params.onReply(event) },
            onProfileClick = { params.onProfileClick(event.pubkey) },
            onNavigateToProfile = params.onProfileClick,
            onNoteClick = { params.onNoteClick(event.id) },
            onReact = { emoji -> params.onReact(event, emoji) },
            userReactionEmojis = userEmojis,
            onRepost = { params.onRepost(event) },
            onQuote = { params.onQuote(event) },
            hasUserReposted = hasUserReposted,
            onZap = { params.onZap(event) },
            hasUserZapped = hasUserZapped,
            isZapAnimating = params.isZapAnimating(event.id),
            isZapInProgress = params.isZapInProgress(event.id),
            eventRepo = eventRepo,
            reactionDetails = reactionDetails,
            zapDetails = zapDetails,
            repostDetails = repostPubkeys,
            reactionEmojiUrls = eventReactionEmojiUrls,
            resolvedEmojis = params.resolvedEmojis,
            unicodeEmojis = params.unicodeEmojis,
            onOpenEmojiLibrary = params.onOpenEmojiLibrary,
            onNavigateToProfileFromDetails = params.onProfileClick,
            onFollowAuthor = { params.onFollowToggle(event.pubkey) },
            onBlockAuthor = { params.onBlockUser(event.pubkey) },
            isFollowingAuthor = followingAuthor,
            isOwnEvent = event.pubkey == params.userPubkey,
            nip05Repo = params.nip05Repo,
            onAddToList = { params.onAddToList(event.id) },
            isInList = params.isInList(event.id),
            onQuotedNoteClick = params.onNoteClick,
            noteActions = run {
                val p = params
                if (p.onPayInvoice != null || p.onGroupRoom != null || p.fetchGroupPreview != null || p.onAddEmojiSet != null || p.onOpenEmojiLibrary != null) {
                    io.github.letdown2491.satori.ui.component.NoteActions(
                        onPayInvoice = p.onPayInvoice,
                        onGroupRoom = p.onGroupRoom,
                        fetchGroupPreview = p.fetchGroupPreview,
                        onAddEmojiSet = p.onAddEmojiSet,
                        onRemoveEmojiSet = p.onRemoveEmojiSet,
                        isEmojiSetAdded = p.isEmojiSetAdded,
                        onPollVote = p.onPollVote,
                        nip05Repo = p.nip05Repo,
                        resolvedEmojisProvider = { p.resolvedEmojis },
                        unicodeEmojisProvider = { p.unicodeEmojis },
                        onOpenEmojiLibrary = p.onOpenEmojiLibrary
                    )
                } else null
            },
            showDivider = false
        )
    } else {
        PostCard(
            event = event,
            profile = profile,
            onReply = { params.onReply(event) },
            onProfileClick = { params.onProfileClick(event.pubkey) },
            onNavigateToProfile = params.onProfileClick,
            onNoteClick = { params.onNoteClick(event.id) },
            onReact = { emoji -> params.onReact(event, emoji) },
            userReactionEmojis = userEmojis,
            onRepost = { params.onRepost(event) },
            onQuote = { params.onQuote(event) },
            hasUserReposted = hasUserReposted,
            onZap = { params.onZap(event) },
            onZapLongPress = { params.onZapInstant(event) },
            hasUserZapped = hasUserZapped,
            isZapAnimating = params.isZapAnimating(event.id),
            isZapInProgress = params.isZapInProgress(event.id),
            eventRepo = eventRepo,
            reactionDetails = reactionDetails,
            zapDetails = zapDetails,
            repostDetails = repostPubkeys,
            reactionEmojiUrls = eventReactionEmojiUrls,
            resolvedEmojis = params.resolvedEmojis,
            unicodeEmojis = params.unicodeEmojis,
            onOpenEmojiLibrary = params.onOpenEmojiLibrary,
            onNavigateToProfileFromDetails = params.onProfileClick,
            onFollowAuthor = { params.onFollowToggle(event.pubkey) },
            onBlockAuthor = { params.onBlockUser(event.pubkey) },
            onMuteThread = {
                val rootId = when (event.kind) {
                    1 -> Nip10.getRootId(event) ?: Nip10.getReplyTarget(event) ?: event.id
                    7, 6 -> {
                        val refId = event.tags.lastOrNull { it.size >= 2 && it[0] == "e" }?.get(1)
                        if (refId != null) {
                            val ref = params.eventRepo.getEvent(refId)
                            if (ref != null) Nip10.getRootId(ref) ?: refId else refId
                        } else event.id
                    }
                    9735 -> {
                        val refId = event.tags.firstOrNull { it.size >= 2 && it[0] == "e" }?.get(1)
                        if (refId != null) {
                            val ref = params.eventRepo.getEvent(refId)
                            if (ref != null) Nip10.getRootId(ref) ?: refId else refId
                        } else event.id
                    }
                    else -> Nip10.getRootId(event) ?: event.id
                }
                params.onMuteThread(rootId)
            },
            isFollowingAuthor = followingAuthor,
            isOwnEvent = event.pubkey == params.userPubkey,
            nip05Repo = params.nip05Repo,
            onAddToList = { params.onAddToList(event.id) },
            isInList = params.isInList(event.id),
            onQuotedNoteClick = params.onNoteClick,
            pollVoteCounts = pollVoteCounts,
            pollTotalVotes = pollTotalVotes,
            userPollVotes = userPollVotes,
            onPollVote = { optionIds -> params.onPollVote(event.id, optionIds) },
            zapPollSatsCounts = zapPollSatsCounts,
            zapPollTotalSats = zapPollTotalSats,
            userZapPollVote = userZapPollVote,
            onZapPollVote = { idx -> params.onZapPollVote(event.id, idx) },
            noteActions = run {
                val p = params
                if (p.onPayInvoice != null || p.onGroupRoom != null || p.fetchGroupPreview != null || p.onAddEmojiSet != null || p.onOpenEmojiLibrary != null) {
                    io.github.letdown2491.satori.ui.component.NoteActions(
                        onPayInvoice = p.onPayInvoice,
                        onGroupRoom = p.onGroupRoom,
                        fetchGroupPreview = p.fetchGroupPreview,
                        onAddEmojiSet = p.onAddEmojiSet,
                        onRemoveEmojiSet = p.onRemoveEmojiSet,
                        isEmojiSetAdded = p.isEmojiSetAdded,
                        onPollVote = p.onPollVote,
                        nip05Repo = p.nip05Repo,
                        resolvedEmojisProvider = { p.resolvedEmojis },
                        unicodeEmojisProvider = { p.unicodeEmojis },
                        onOpenEmojiLibrary = p.onOpenEmojiLibrary
                    )
                } else null
            },
            showDivider = false
        )
    }
}

// ── PostCard params holder ─────────────────────────────────────────────

private data class NotifPostCardParams(
    val eventRepo: EventRepository?,
    val userPubkey: String?,
    val profileVersion: Int,
    val reactionVersion: Int,
    val zapVersion: Int,
    val repostVersion: Int,
    val followListSize: Int = 0,
    val resolvedEmojis: Map<String, String> = emptyMap(),
    val unicodeEmojis: List<String> = emptyList(),
    val onOpenEmojiLibrary: (() -> Unit)? = null,
    val isFollowing: (String) -> Boolean,
    val onNoteClick: (String) -> Unit,
    val onProfileClick: (String) -> Unit,
    val onReply: (NostrEvent) -> Unit,
    val onReact: (NostrEvent, String) -> Unit,
    val onRepost: (NostrEvent) -> Unit,
    val onQuote: (NostrEvent) -> Unit,
    val onZap: (NostrEvent) -> Unit,
    val onZapInstant: (NostrEvent) -> Unit = onZap,
    val onFollowToggle: (String) -> Unit,
    val onBlockUser: (String) -> Unit,
    val onMuteThread: (String) -> Unit = {},
    val onAddToList: (String) -> Unit,
    val nip05Repo: Nip05Repository?,
    val isZapAnimating: (String) -> Boolean,
    val isZapInProgress: (String) -> Boolean,
    val isInList: (String) -> Boolean,
    val pollVoteVersion: Int = 0,
    val onPollVote: (String, List<String>) -> Unit = { _, _ -> },
    val onZapPollVote: (String, Int) -> Unit = { _, _ -> },
    val onPayInvoice: (suspend (String) -> Boolean)? = null,
    val onGroupRoom: ((String, String) -> Unit)? = null,
    val fetchGroupPreview: (suspend (String, String) -> io.github.letdown2491.satori.repo.GroupPreview?)? = null,
    val onAddEmojiSet: ((String, String) -> Unit)? = null,
    val onRemoveEmojiSet: ((String, String) -> Unit)? = null,
    val isEmojiSetAdded: ((String, String) -> Boolean)? = null
)

// ── Inline Sent Reply ──────────────────────────────────────────────────

@Composable
private fun InlineSentReply(
    content: String,
    profile: ProfileData?,
    modifier: Modifier = Modifier,
    eventRepo: EventRepository? = null,
    onProfileClick: (String) -> Unit,
    onNoteClick: (String) -> Unit,
    resolvedEmojis: Map<String, String> = emptyMap(),
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        ProfilePicture(
            url = profile?.picture,
            size = 28
        )
        Spacer(Modifier.width(6.dp))
        io.github.letdown2491.satori.ui.component.RichContent(
            content = content,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            emojiMap = resolvedEmojis,
            eventRepo = eventRepo,
            onProfileClick = onProfileClick,
            onNoteClick = onNoteClick,
            modifier = Modifier.weight(1f)
        )
    }
}

// ── Sent Note Card ─────────────────────────────────────────────────────

@Composable
private fun SentNoteCard(
    content: String,
    profile: ProfileData?,
    eventRepo: EventRepository? = null,
    onProfileClick: (String) -> Unit = {},
    onNoteClick: (String) -> Unit = {},
    resolvedEmojis: Map<String, String> = emptyMap()
) {
    val displayName = profile?.displayString ?: stringResource(R.string.dm_you)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProfilePicture(url = profile?.picture, size = 32)
            Spacer(Modifier.width(8.dp))
            Text(
                text = displayName,
                style = MaterialTheme.typography.authorName,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.time_now),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(4.dp))
        io.github.letdown2491.satori.ui.component.RichContent(
            content = content,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            emojiMap = resolvedEmojis,
            eventRepo = eventRepo,
            onProfileClick = onProfileClick,
            onNoteClick = onNoteClick
        )
    }
}

// ── Inline Reply Composer ──────────────────────────────────────────────

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun InlineReplyComposer(
    draft: ReplyDraft,
    onSend: (String, onDone: (sent: Boolean) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    onUploadMedia: ((List<Uri>, onUrl: (String) -> Unit) -> Unit)? = null,
    onFocused: () -> Unit = {},
    placeholder: String = "Reply…",
    resolvedEmojis: Map<String, String> = emptyMap(),
    mentionQuery: String? = null,
    mentionCandidates: List<MentionCandidate> = emptyList(),
    onMentionDetect: ((TextFieldValue) -> Unit)? = null,
    onMentionSelect: ((MentionCandidate, String, Int) -> TextFieldValue)? = null,
    onMentionClear: (() -> Unit)? = null,
    resolveDisplayName: ((String) -> String?)? = null,
) {
    val textFieldState = draft.text
    val sending = draft.sending

    // TextFieldValue mirror for cursor-aware emoji/mention autocomplete
    var replyTfv by remember { mutableStateOf(TextFieldValue()) }
    LaunchedEffect(textFieldState) {
        snapshotFlow {
            textFieldState.text.toString() to textFieldState.selection
        }.collect { (text, selection) ->
            val tfv = TextFieldValue(text, selection)
            replyTfv = tfv
            onMentionDetect?.invoke(tfv)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty() && onUploadMedia != null) {
            onUploadMedia(uris) { url ->
                textFieldState.edit {
                    val current = toString()
                    val newText = if (current.isBlank()) url else "$current\n$url"
                    replace(0, length, newText)
                }
            }
        }
    }

    Column(modifier = modifier) {
        // Mention autocomplete dropdown
        if (onMentionSelect != null) {
            AnimatedVisibility(
                visible = mentionQuery != null && mentionCandidates.isNotEmpty(),
                enter = fadeIn() + slideInVertically(),
                exit = fadeOut() + slideOutVertically()
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .padding(bottom = 4.dp)
                ) {
                    LazyColumn {
                        items(mentionCandidates, key = { it.profile.pubkey }) { candidate ->
                            MentionCandidateRow(
                                candidate = candidate,
                                onClick = {
                                    val result = onMentionSelect(
                                        candidate,
                                        textFieldState.text.toString(),
                                        textFieldState.selection.start
                                    )
                                    textFieldState.edit {
                                        replace(0, length, result.text)
                                        selection = result.selection
                                    }
                                    replyTfv = result
                                }
                            )
                        }
                    }
                }
            }
        }

        // Emoji shortcode autocomplete
        val replyEmojiState = remember(replyTfv) { detectEmojiAutocomplete(replyTfv) }
        if (replyEmojiState != null && mentionQuery == null) {
            EmojiShortcodePopup(
                query = replyEmojiState.query,
                resolvedEmojis = resolvedEmojis,
                onSelect = { shortcode ->
                    val newTfv = insertEmojiShortcode(replyTfv, replyEmojiState.triggerIndex, shortcode)
                    textFieldState.edit {
                        replace(0, length, newTfv.text)
                        selection = newTfv.selection
                    }
                    replyTfv = newTfv
                }
            )
        }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onUploadMedia != null) {
            IconButton(
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                }
            ) {
                Icon(
                    Icons.Outlined.Image,
                    contentDescription = stringResource(R.string.cd_add_media),
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(4.dp))
        }
        var fieldModifier = Modifier
            .weight(1f)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .background(
                MaterialTheme.colorScheme.surfaceVariant,
                RoundedCornerShape(8.dp)
            )
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 12.dp)
        if (onUploadMedia != null) {
            fieldModifier = fieldModifier.contentReceiver(object : ReceiveContentListener {
                override fun onReceive(
                    transferableContent: TransferableContent
                ): TransferableContent? {
                    if (!transferableContent.hasMediaType(MediaType.Image)) {
                        return transferableContent
                    }
                    val clipData = transferableContent.clipEntry.clipData
                    val uris = (0 until clipData.itemCount)
                        .mapNotNull { i -> clipData.getItemAt(i).uri }
                    if (uris.isNotEmpty()) {
                        onUploadMedia(uris) { url ->
                            textFieldState.edit {
                                val current = toString()
                                val newText = if (current.isBlank()) url else "$current\n$url"
                                replace(0, length, newText)
                            }
                        }
                    }
                    return transferableContent.consume { item -> item.uri != null }
                }
            })
        }
        val replyOutputTransformation = remember(resolvedEmojis, resolveDisplayName) {
            io.github.letdown2491.satori.ui.component.MentionOutputTransformation(
                resolveDisplayName = resolveDisplayName ?: { null },
                resolvedEmojis = resolvedEmojis
            )
        }
        BasicTextField(
            state = textFieldState,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = fieldModifier,
            outputTransformation = replyOutputTransformation,
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences
            ),
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface
            ),
            decorator = { innerTextField ->
                Box {
                    if (textFieldState.text.isEmpty()) {
                        Text(
                            placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    innerTextField()
                }
            }
        )
        IconButton(
            enabled = !sending,
            onClick = {
                val trimmed = textFieldState.text.toString().trim()
                if (trimmed.isNotEmpty()) {
                    draft.onSending()
                    onSend(trimmed) { sent ->
                        draft.onDone(trimmed, sent)
                        if (sent) onMentionClear?.invoke()
                    }
                }
            }
        ) {
            Icon(
                Icons.AutoMirrored.Filled.Send,
                contentDescription = stringResource(R.string.cd_send_reply),
                modifier = Modifier.size(20.dp),
                tint = if (sending) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
            )
        }
    }
    }
}

@Composable
private fun MentionCandidateRow(
    candidate: MentionCandidate,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ProfilePicture(
            url = candidate.profile.picture,
            size = 32,
            showFollowBadge = candidate.isContact
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = candidate.profile.displayString,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                maxLines = 1
            )
            val subtitle = candidate.profile.name?.let { "@$it" }
                ?: candidate.profile.nip05
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

/** Gray, because the row already says what happened. Zaps are the exception. */
@Composable
private fun NotificationTypeIcon(item: FlatNotificationItem) {
    Column(
        modifier = Modifier.widthIn(min = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when (item.type) {
            NotificationType.ZAP, NotificationType.DM_ZAP, NotificationType.PROFILE_ZAP -> {
                TypeIcon(
                    if (item.zapGrains > 0) painterResource(R.drawable.ic_pt_scruple) else zapIcon(),
                    stringResource(R.string.filter_zaps), SatoriThemeColors.zapColor
                )
                // Includes every zap from this person that was folded into the row.
                val total = if (item.zapGrains > 0) item.totalZapGrains else item.totalZapSats
                if (total > 0) {
                    Text(
                        text = AmountFormatter.formatShort(total),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
            }
            NotificationType.REACTION -> {
                val emoji = item.emoji
                val shortcode = emoji?.let { Nip30.shortcodeRegex.matchEntire(it)?.groupValues?.get(1) }
                if (emoji != null && item.emojiUrl != null) {
                    AsyncImage(
                        model = item.emojiUrl,
                        contentDescription = shortcode ?: emoji,
                        modifier = Modifier.size(24.dp)
                    )
                } else if (emoji == null || emoji == "+" || shortcode != null) {
                    TypeIcon(painterResource(R.drawable.ic_satori_like), stringResource(R.string.cd_reaction))
                } else {
                    Text(text = emoji, fontSize = 20.sp, maxLines = 1)
                }
            }
            NotificationType.DM_REACTION -> {
                // Longer values, such as custom emoji names, don't fit here.
                val emoji = item.emoji
                if (!emoji.isNullOrBlank() && emoji.length <= 4) {
                    Text(text = emoji, fontSize = 20.sp, maxLines = 1)
                } else {
                    TypeIcon(painterResource(R.drawable.ic_satori_like), stringResource(R.string.cd_reaction))
                }
            }
            NotificationType.REPOST ->
                TypeIcon(painterResource(R.drawable.ic_satori_boost), stringResource(R.string.cd_repost))
            NotificationType.REPLY ->
                TypeIcon(painterResource(R.drawable.ic_satori_reply), stringResource(R.string.cd_reply))
            NotificationType.QUOTE ->
                TypeIcon(painterResource(R.drawable.ic_satori_quote), stringResource(R.string.notif_quoted))
            NotificationType.MENTION ->
                TypeIcon(rememberVectorPainter(Icons.Outlined.AlternateEmail), stringResource(R.string.cd_mention))
            NotificationType.DM ->
                TypeIcon(painterResource(R.drawable.ic_satori_messages), stringResource(R.string.filter_dms))
            NotificationType.VOTE ->
                TypeIcon(rememberVectorPainter(Icons.Outlined.BarChart), stringResource(R.string.cd_vote))
        }
    }
}

@Composable
private fun TypeIcon(
    icon: Painter,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp), tint = tint)
}

@Composable
private fun actionText(item: FlatNotificationItem): String = stringResource(
    when (item.type) {
        NotificationType.REACTION -> R.string.notif_action_reaction
        NotificationType.ZAP -> R.string.notif_action_zap
        NotificationType.REPOST -> R.string.notif_action_repost
        NotificationType.REPLY -> R.string.notif_action_reply
        NotificationType.QUOTE -> R.string.notif_action_quote
        NotificationType.MENTION -> R.string.notif_action_mention
        NotificationType.VOTE -> R.string.notif_action_vote
        NotificationType.DM -> R.string.notif_action_dm
        NotificationType.DM_REACTION -> R.string.notif_action_dm_reaction
        NotificationType.DM_ZAP -> R.string.notif_action_dm_zap
        NotificationType.PROFILE_ZAP -> R.string.notif_action_profile_zap
    }
)

// ── Daily Summary Bar ──────────────────────────────────────────────────

@Composable
internal fun DailySummaryBar(
    summary: NotificationSummary,
    enabledTypes: Set<NotificationFilter> = emptySet(),
    onFilterSelect: (NotificationFilter) -> Unit = {}
) {
    val stats = listOf(
        NotificationFilter.REPLIES to summary.replyCount.toString(),
        NotificationFilter.REACTIONS to summary.reactionCount.toString(),
        NotificationFilter.ZAPS to
            io.github.letdown2491.satori.ui.util.AmountFormatter.formatShort(summary.zapSats),
        NotificationFilter.REPOSTS to summary.repostCount.toString(),
        NotificationFilter.MENTIONS to (summary.mentionCount + summary.quoteCount).toString(),
        NotificationFilter.DMS to summary.dmCount.toString()
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        // Zaps can have a second line, and the icons should still line up.
        verticalAlignment = Alignment.Top
    ) {
        stats.forEach { (filter, value) ->
            val grains = if (filter == NotificationFilter.ZAPS) summary.zapGrains else 0L
            SummaryStat(
                filter = filter,
                value = value.takeIf { grains == 0L || summary.zapSats > 0 },
                grains = grains,
                active = enabledTypes.size == 1 && filter in enabledTypes,
                onClick = { onFilterSelect(filter) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SummaryStat(
    filter: NotificationFilter,
    value: String?,
    grains: Long,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint = if (active) MaterialTheme.colorScheme.onBackground
        else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .selectable(selected = active, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                filter.icon(),
                contentDescription = stringResource(filter.labelResId),
                modifier = Modifier.size(20.dp),
                tint = tint
            )
            if (value != null) Text(text = value, style = MaterialTheme.typography.bodySmall, color = tint, maxLines = 1)
            if (grains > 0) {
                val amount = AmountFormatter.formatShort(grains)
                val spoken = stringResource(R.string.grains_amount, amount)
                Row(
                    // A cut-off "M" would show the wrong amount, so a long one may run past its column.
                    modifier = Modifier.wrapContentWidth(unbounded = true).clearAndSetSemantics { contentDescription = spoken },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(painterResource(R.drawable.ic_pt_scruple), contentDescription = null, modifier = Modifier.size(12.dp), tint = tint)
                    Spacer(Modifier.width(2.dp))
                    Text(text = amount, style = MaterialTheme.typography.bodySmall, color = tint, maxLines = 1)
                }
            }
        }
        if (active) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .size(width = 20.dp, height = 2.dp)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}

// ── Formatters ─────────────────────────────────────────────────────────

private fun formatSatsCompact(sats: Long): String = when {
    sats >= 1_000_000 -> "${sats / 1_000_000}M"
    sats >= 1_000 -> "${sats / 1_000}K"
    else -> sats.toString()
}


