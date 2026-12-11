package io.github.letdown2491.satori.ui.component

import androidx.compose.ui.res.pluralStringResource
import io.github.letdown2491.satori.ui.util.windowWidthDp
import io.github.letdown2491.satori.ui.util.rememberTextClipboard
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.unit.isSpecified
import io.github.letdown2491.satori.ui.util.LongNote
import androidx.compose.foundation.BorderStroke
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.CurrencyBitcoin
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.Nip10
import io.github.letdown2491.satori.nostr.Nip13
import io.github.letdown2491.satori.nostr.Nip19
import io.github.letdown2491.satori.nostr.Nip30
import io.github.letdown2491.satori.nostr.Nip69
import io.github.letdown2491.satori.nostr.Nip88
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.ProfileData
import io.github.letdown2491.satori.nostr.hexToByteArray
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.Nip05Repository
import io.github.letdown2491.satori.repo.Nip05Status
import io.github.letdown2491.satori.repo.ZapDetail
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors
import io.github.letdown2491.satori.ui.theme.authorName
import io.github.letdown2491.satori.ui.theme.quotedPost
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PostCard(
    event: NostrEvent,
    profile: ProfileData?,
    onReply: () -> Unit,
    modifier: Modifier = Modifier,
    onProfileClick: () -> Unit = {},
    onNavigateToProfile: ((String) -> Unit)? = null,
    onNoteClick: () -> Unit = {},
    onReact: (String) -> Unit = {},
    userReactionEmojis: Set<String> = emptySet(),
    onRepost: () -> Unit = {},
    onQuote: () -> Unit = {},
    hasUserReposted: Boolean = false,
    onZap: () -> Unit = {},
    onZapLongPress: (() -> Unit)? = null,
    onZapDisabledTap: () -> Unit = {},
    zapEnabled: Boolean = true,
    hasUserZapped: Boolean = false,
    isZapAnimating: Boolean = false,
    isZapInProgress: Boolean = false,
    eventRepo: EventRepository? = null,
    relayIcons: List<Pair<String, String?>> = emptyList(),
    onRelayClick: (String) -> Unit = {},
    repostPubkeys: List<String> = emptyList(),
    repostTime: Long? = null,
    reactionDetails: Map<String, List<String>> = emptyMap(),
    zapDetails: List<ZapDetail> = emptyList(),
    onNavigateToProfileFromDetails: ((String) -> Unit)? = null,
    onFollowAuthor: () -> Unit = {},
    onBlockAuthor: () -> Unit = {},
    isFollowingAuthor: Boolean = false,
    isOwnEvent: Boolean = false,
    isPrivate: Boolean = false,
    nip05Repo: Nip05Repository? = null,
    onAddToList: () -> Unit = {},
    isInList: Boolean = false,
    onPin: () -> Unit = {},
    isPinned: Boolean = false,
    onDelete: () -> Unit = {},
    onQuotedNoteClick: ((String) -> Unit)? = null,
    noteActions: NoteActions? = null,
    repostDetails: List<String> = emptyList(),
    reactionEmojiUrls: Map<String, String> = emptyMap(),
    resolvedEmojis: Map<String, String> = emptyMap(),
    unicodeEmojis: List<String> = emptyList(),
    onOpenEmojiLibrary: (() -> Unit)? = null,
    onMuteThread: (() -> Unit)? = null,
    pollVoteCounts: Map<String, Int> = emptyMap(),
    pollTotalVotes: Int = 0,
    userPollVotes: List<String> = emptyList(),
    onPollVote: (List<String>) -> Unit = {},
    zapPollSatsCounts: Map<Int, Long> = emptyMap(),
    zapPollTotalSats: Long = 0L,
    userZapPollVote: Int? = null,
    onZapPollVote: (Int) -> Unit = {},
    quoteDepth: Int = 0,
    showDivider: Boolean = false,
    avatarSize: Int = 32,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    /** Shows a line from the post being replied to. Threads already show that post. */
    /** Shows a long post whole, as the opened post in a thread does. */
    showFullText: Boolean = false
) {
    // Quotes show only the name, time and content. Tapping one opens the post.
    val isQuote = quoteDepth > 0
    val bodyStyle = if (isQuote) MaterialTheme.typography.quotedPost else textStyle
    val displayName = remember(event.pubkey, profile?.displayString) {
        profile?.displayString
            ?: event.pubkey.take(8) + "..." + event.pubkey.takeLast(4)
    }

    val timestamp = remember(event.created_at) {
        formatTimestamp(event.created_at)
    }

    // Avoid allocating a new list on every recomposition when we already have <= 5 icons
    val displayIcons = remember(relayIcons) {
        if (relayIcons.size <= 5) relayIcons else relayIcons.take(5)
    }

    val contentWarning = remember(event.id) {
        event.tags.firstOrNull { it.size >= 1 && it[0] == "content-warning" }
    }
    var contentRevealed by remember { mutableStateOf(false) }

    val clientName = remember(event.id) {
        event.tags.firstOrNull { it.size >= 2 && it[0] == "client" }?.get(1)
    }

    // Reply-to attribution: resolve the author of the event being replied to.
    // Keyed lookups so only this card recomposes when the reply target/profile arrives.
    val replyTargetId = remember(event) { Nip10.getReplyTarget(event) }
    val replyTarget = rememberObservedEvent(eventRepo, replyTargetId)

    val hasReactionDetails = reactionDetails.isNotEmpty() || zapDetails.isNotEmpty() || repostDetails.isNotEmpty()
    var expandedDetails by remember { mutableStateOf(false) }

    // Wrap content + divider so the divider can run full-width while the
    // content keeps its 16dp horizontal padding. Tap-to-open lives on the
    // content Column so the (tiny) divider area isn't tappable.
    Column(modifier = modifier.fillMaxWidth()) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onNoteClick)
            .then(if (isQuote) Modifier else Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    ) {
        if (repostPubkeys.isNotEmpty()) {
            val maxAvatars = 10
            val displayPubkeys = remember(repostPubkeys) { repostPubkeys.take(maxAvatars) }
            val overflow = repostPubkeys.size - maxAvatars
            val formattedRepostTime = remember(repostTime) { repostTime?.let { formatTimestamp(it) } }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Icon(
                    painterResource(R.drawable.ic_satori_boost),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))

                // Overlapping avatars
                Box(modifier = Modifier.height(20.dp).width((displayPubkeys.size * 14 + 6 + 4).dp)) {
                    displayPubkeys.forEachIndexed { index, pubkey ->
                        val avatarUrl = rememberProfile(eventRepo, pubkey)?.picture
                        Box(modifier = Modifier.offset(x = (index * 14).dp)) {
                            ProfilePicture(
                                url = avatarUrl,
                                size = 20,
                                showFollowBadge = false,
                                onClick = { onNavigateToProfileFromDetails?.invoke(pubkey) }
                            )
                        }
                    }
                }

                // Label text
                val singleReposter = if (repostPubkeys.size == 1) rememberProfile(eventRepo, repostPubkeys.first()) else null
                val labelText = remember(repostPubkeys, singleReposter) {
                    if (repostPubkeys.size == 1) {
                        val name = singleReposter?.displayString
                            ?: (repostPubkeys.first().take(8) + "...")
                        "$name reposted"
                    } else if (overflow > 0) {
                        "and $overflow others reposted"
                    } else {
                        "reposted"
                    }
                }
                Text(
                    text = labelText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                if (formattedRepostTime != null) {
                    Text(
                        text = " \u00B7 $formattedRepostTime",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            // The menu button is 48dp, so it also sets the space above and below the name.
            modifier = if (isQuote) Modifier else Modifier.heightIn(min = 48.dp)
        ) {
            if (!isQuote) {
                ProfilePicture(
                    url = profile?.picture,
                    size = avatarSize,
                    showFollowBadge = isFollowingAuthor && !isOwnEvent,
                    onClick = onProfileClick,
                    onLongPress = if (!isOwnEvent) onFollowAuthor else null
                )
                Spacer(Modifier.width(8.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = displayName,
                        style = if (isQuote) MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)
                            else MaterialTheme.typography.authorName,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable(onClick = onProfileClick)
                    )
                    profile?.nip05?.let { nip05 ->
                        Spacer(Modifier.width(4.dp))
                        Nip05Badge(
                            nip05 = nip05,
                            pubkey = event.pubkey,
                            nip05Repo = nip05Repo,
                            onClick = onProfileClick,
                            showHandle = false
                        )
                    }
                }
                // NIP-38: user status (hide on replies to reduce clutter)
                val statusVersion by eventRepo?.statusVersion?.collectAsState() ?: remember { mutableIntStateOf(0) }
                val userStatus = remember(statusVersion, event.pubkey) {
                    eventRepo?.getUserStatus(event.pubkey)
                }
                if (userStatus != null && !isQuote && !Nip10.isReply(event)) {
                    Text(
                        text = userStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            if (isPrivate) {
                Icon(
                    imageVector = Icons.Outlined.VisibilityOff,
                    contentDescription = stringResource(R.string.compose_private_reply),
                    modifier = Modifier.size(14.dp),
                    tint = SatoriThemeColors.paidColor
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = timestamp,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val powBits = remember(event.id) { Nip13.verifyDifficulty(event) }
            if (powBits >= 16) {
                Spacer(Modifier.width(4.dp))
                    Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = stringResource(R.string.post_pow_x, powBits),
                        style = MaterialTheme.typography.labelSmall,
                        color = SatoriThemeColors.linkColor,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
            if (!isQuote) Box(modifier = Modifier.bleed(end = 15.dp)) {
                var menuExpanded by remember { mutableStateOf(false) }
                var showDeleteConfirm by remember { mutableStateOf(false) }
                val context = LocalContext.current
                val clipboardManager = rememberTextClipboard()
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.cd_more_options),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    // The shared design's order: copying and sharing first, then the actions
                    // that publish something, which a read-only account can't sign.
                    val nevent = remember(event.id) {
                        runCatching {
                            Nip19.neventEncode(
                                eventId = event.id.hexToByteArray(),
                                relays = eventRepo?.getEventRelays(event.id)?.take(3)?.toList() ?: emptyList(),
                                author = event.pubkey.hexToByteArray()
                            )
                        }.getOrNull()
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.btn_copy_text)) },
                        onClick = {
                            menuExpanded = false
                            clipboardManager.setText(AnnotatedString(event.content))
                        }
                    )
                    if (nevent != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.btn_copy_note_id)) },
                            onClick = {
                                menuExpanded = false
                                clipboardManager.setText(AnnotatedString(nevent))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.btn_copy_link)) },
                            onClick = {
                                menuExpanded = false
                                clipboardManager.setText(AnnotatedString("https://njump.me/$nevent"))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.btn_share)) },
                            onClick = {
                                menuExpanded = false
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "https://njump.me/$nevent")
                                }
                                try {
                                    context.startActivity(Intent.createChooser(intent, null))
                                } catch (_: Exception) {}
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.btn_copy_note_json)) },
                        onClick = {
                            menuExpanded = false
                            clipboardManager.setText(AnnotatedString(event.toJson()))
                        }
                    )
                    if (LocalCanSign.current) {
                        HorizontalDivider()
                        if (onMuteThread != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.btn_mute_thread)) },
                                onClick = {
                                    menuExpanded = false
                                    onMuteThread()
                                }
                            )
                        }
                        if (!isOwnEvent) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.btn_mute_author)) },
                                onClick = {
                                    menuExpanded = false
                                    onBlockAuthor()
                                }
                            )
                            // Android keeps Follow here, since a post is often where you meet someone.
                            DropdownMenuItem(
                                text = { Text(if (isFollowingAuthor) stringResource(R.string.btn_unfollow) else stringResource(R.string.btn_follow)) },
                                onClick = {
                                    menuExpanded = false
                                    onFollowAuthor()
                                }
                            )
                        }
                        if (isOwnEvent) {
                            DropdownMenuItem(
                                text = { Text(if (isPinned) stringResource(R.string.btn_unpin_from_profile) else stringResource(R.string.btn_pin_to_profile)) },
                                onClick = {
                                    menuExpanded = false
                                    onPin()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.btn_delete)) },
                                onClick = {
                                    menuExpanded = false
                                    showDeleteConfirm = true
                                }
                            )
                        }
                    }
                }
                if (showDeleteConfirm) {
                    AlertDialog(
                        onDismissRequest = { showDeleteConfirm = false },
                        title = { Text(stringResource(R.string.title_delete_note)) },
                        text = { Text(stringResource(R.string.msg_delete_note_confirm)) },
                        confirmButton = {
                            TextButton(onClick = {
                                showDeleteConfirm = false
                                onDelete()
                            }) {
                                Text(
                                    stringResource(R.string.btn_delete),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showDeleteConfirm = false }) {
                                Text(stringResource(R.string.btn_cancel))
                            }
                        }
                    )
                }
            }
        }
        if (Nip10.isReply(event) && !isQuote) {
            val replyToPubkey = replyTarget?.pubkey
                ?: event.tags.firstOrNull { it.size >= 2 && it[0] == "p" }?.get(1)
            val replyProfile = rememberProfile(eventRepo, replyToPubkey)
            val replyToName = replyProfile?.displayString ?: replyToPubkey?.let { it.take(8) + "…" }
            // Everyone else the reply is addressed to, as "and 2 others".
            val others = remember(event.id, replyToPubkey) {
                event.tags.asSequence()
                    .filter { it.size >= 2 && it[0] == "p" }
                    .map { it[1] }
                    .filter { it != replyToPubkey && it != event.pubkey }
                    .distinct()
                    .count()
            }
            if (replyToName != null) {
                // The shared design leaves out the parent's text, so the post's own words are the focus.
                Text(
                    text = if (others == 0) stringResource(R.string.post_replying_to, replyToName)
                        else pluralStringResource(R.plurals.post_replying_to_others, others, replyToName, others),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = (avatarSize + 8).dp, bottom = 2.dp)
                )
            }
        }
        if (isQuote) Spacer(Modifier.height(2.dp))

        if (contentWarning != null && !contentRevealed) {
            ContentWarningCover(contentWarning, onReveal = { contentRevealed = true })
        } else {
            // Normal content display
            val emojiMap = remember(event.id) { Nip30.parseEmojiTags(event) }
            val imetaMap = remember(event.id) { parseImetaTags(event.tags) }
            // Long posts show about 12 lines, then Show more (satori-desktop
            // docs/design.md, Long posts). The opened post in a thread
            // always shows whole.
            val density = LocalDensity.current
            val screenWidthDp = windowWidthDp()
            val fontPx = with(density) { bodyStyle.fontSize.toPx() }
            val perLine = remember(screenWidthDp, avatarSize, fontPx) {
                val widthPx = with(density) { (screenWidthDp - 32 - (avatarSize + 8)).dp.toPx() }
                // Inter's letters average about half an em.
                (widthPx / (fontPx * 0.5f)).toInt()
            }
            val longCut = remember(event.content, perLine, showFullText) {
                if (showFullText) null else LongNote.cut(event.content, perLine)
            }
            var contentExpanded by rememberSaveable(event.id) { mutableStateOf(false) }

            if (longCut != null && !contentExpanded) {
                val (shownText, blockText) = remember(event.content, longCut) {
                    LongNote.split(event.content, longCut)
                }
                val lineHeight = LongNote.lineHeightSp(bodyStyle)
                val collapsedMaxHeight = with(density) { lineHeight.toDp() } * LongNote.SHOWN_LINES
                Box {
                    Box(
                        modifier = Modifier
                            .heightIn(max = collapsedMaxHeight)
                            .clipToBounds(),
                        contentAlignment = Alignment.TopStart
                    ) {
                        RichContent(
                            content = shownText,
                            style = bodyStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            emojiMap = emojiMap,
                            imetaMap = imetaMap,
                            eventRepo = eventRepo,
                            onProfileClick = onNavigateToProfile,
                            onNoteClick = onQuotedNoteClick,
                            noteActions = noteActions,
                            authorPubkey = event.pubkey,
                            quoteDepth = quoteDepth
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(lineHeight.let { with(density) { it.toDp() } } * 3)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, MaterialTheme.colorScheme.background)
                                )
                            )
                    )
                }
                LongNoteButton(expanded = false, onClick = { contentExpanded = true })
                // Media, link previews and quotes still show, even when
                // their links are in the hidden text.
                if (blockText.isNotEmpty()) {
                    RichContent(
                        content = blockText,
                        style = bodyStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        emojiMap = emojiMap,
                        imetaMap = imetaMap,
                        eventRepo = eventRepo,
                        onProfileClick = onNavigateToProfile,
                        onNoteClick = onQuotedNoteClick,
                        noteActions = noteActions,
                        authorPubkey = event.pubkey,
                        quoteDepth = quoteDepth
                    )
                }
            } else {
                RichContent(
                    content = event.content,
                    style = bodyStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    emojiMap = emojiMap,
                    imetaMap = imetaMap,
                    eventRepo = eventRepo,
                    onProfileClick = onNavigateToProfile,
                    onNoteClick = onQuotedNoteClick,
                    noteActions = noteActions,
                    authorPubkey = event.pubkey,
                    quoteDepth = quoteDepth
                )
                if (longCut != null) {
                    LongNoteButton(expanded = true, onClick = { contentExpanded = false })
                }
            }

            // Hide button to re-collapse CW content
            if (contentWarning != null) {
                TextButton(
                    onClick = { contentRevealed = false },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(
                        text = stringResource(R.string.btn_hide),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Poll section
            if (event.kind == Nip88.KIND_POLL) {
                PollSection(
                    event = event,
                    voteCounts = pollVoteCounts,
                    totalVotes = pollTotalVotes,
                    userVotes = userPollVotes,
                    isAuthor = isOwnEvent,
                    onVote = onPollVote
                )
            } else if (event.kind == Nip69.KIND_ZAP_POLL) {
                ZapPollSection(
                    event = event,
                    satsCounts = zapPollSatsCounts,
                    totalSats = zapPollTotalSats,
                    userVote = userZapPollVote,
                    isAuthor = isOwnEvent,
                    onVote = onZapPollVote
                )
            }

            // Top zapper banner
            if (zapDetails.isNotEmpty() && !isQuote) {
                val topZap = remember(zapDetails) {
                    zapDetails.maxByOrNull { it.sats }
                }
                if (topZap != null) {
                    val zapperProfile = rememberProfile(eventRepo, topZap.pubkey)
                    val zapperName = remember(zapperProfile, topZap) {
                        zapperProfile?.displayString
                            ?: (topZap.pubkey.take(8) + "...")
                    }
                    TopZapperBanner(
                        avatarUrl = zapperProfile?.picture,
                        name = zapperName,
                        sats = topZap.sats,
                        message = topZap.message,
                        onClick = {
                            val nav = onNavigateToProfileFromDetails ?: onNavigateToProfile
                            nav?.invoke(topZap.pubkey)
                        }
                    )
                }
            }
        }

        if (!isQuote) Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.bleed(start = ActionBarInset, end = ActionBarInset).fillMaxWidth()
        ) {
            ActionBar(
                onReply = onReply,
                replyCount = rememberReplyCount(eventRepo, event.id),
                onReact = onReact,
                userReactionEmojis = userReactionEmojis,
                onRepost = onRepost,
                onQuote = onQuote,
                hasUserReposted = hasUserReposted,
                onZap = onZap,
                // Self-zap short-circuit: long-press also disabled
                // when zapEnabled is false. iOS does the same.
                onZapLongPress = onZapLongPress,
                hasUserZapped = hasUserZapped,
                onAddToList = onAddToList,
                isInList = isInList,
                isZapAnimating = isZapAnimating,
                isZapInProgress = isZapInProgress,
                reactionEmojiUrls = reactionEmojiUrls,
                resolvedEmojis = resolvedEmojis,
                unicodeEmojis = unicodeEmojis,
                onOpenEmojiLibrary = onOpenEmojiLibrary,
                isPrivate = isPrivate,
                // Self-zap disabled: render at low opacity, both tap
                // and long-press become no-ops (the latter via
                // `zapEnabled` short-circuit in ActionBar).
                zapEnabled = zapEnabled && !isOwnEvent,
                onZapDisabledTap = onZapDisabledTap,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (expandedDetails) Icons.Filled.KeyboardArrowUp
                    else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expandedDetails) stringResource(R.string.cd_collapse) else stringResource(R.string.cd_expand),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clickable(role = Role.Button) { expandedDetails = !expandedDetails }
                    .size(48.dp)
                    .padding(14.dp)
            )
        }
        AnimatedVisibility(
            visible = expandedDetails,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            val profileResolver: (String) -> ProfileData? = { pubkey ->
                eventRepo?.getProfileData(pubkey)
            }
            val navToProfile = onNavigateToProfileFromDetails ?: onNavigateToProfile ?: {}
            Column {
                if (hasReactionDetails) {
                    ReactionDetailsSection(
                        reactionDetails = reactionDetails,
                        zapDetails = zapDetails,
                        repostDetails = repostDetails,
                        resolveProfile = profileResolver,
                        onProfileClick = navToProfile,
                        reactionEmojiUrls = reactionEmojiUrls,
                        eventRepo = eventRepo
                    )
                }
                if (event.kind == Nip88.KIND_POLL) {
                    // Keyed on the tally so a vote arriving while the drawer is
                    // open re-reads the voter lists.
                    val votersByOption = remember(event.id, pollTotalVotes, pollVoteCounts) {
                        eventRepo?.getPollVoters(event.id) ?: emptyMap()
                    }
                    PollVotesSection(
                        event = event,
                        voteCounts = pollVoteCounts,
                        totalVotes = pollTotalVotes,
                        votersByOption = votersByOption,
                        resolveProfile = profileResolver,
                        onProfileClick = navToProfile
                    )
                }
                if (displayIcons.isNotEmpty()) {
                    SeenOnSection(relayIcons = displayIcons, onRelayClick = onRelayClick)
                }
                if (clientName != null) {
                    ClientTagSection(clientName = clientName)
                }
            }
        }
    }
    if (showDivider) {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 1.dp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
    }
    }
}

@Composable
private fun PollSection(
    event: NostrEvent,
    voteCounts: Map<String, Int>,
    totalVotes: Int,
    userVotes: List<String>,
    isAuthor: Boolean,
    onVote: (List<String>) -> Unit
) {
    val options = remember(event.id) { Nip88.parsePollOptions(event) }
    val pollType = remember(event.id) { Nip88.parsePollType(event) }
    val isEnded = remember(event.id) { Nip88.isPollEnded(event) }
    val hasVoted = userVotes.isNotEmpty()
    // The author sees the tally on their own poll without having to vote on it.
    // Everyone else votes first, so the running count can't sway their choice.
    val showResults = hasVoted || isEnded || isAuthor

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        if (showResults) {
            // Results mode
            options.forEach { option ->
                val count = voteCounts[option.id] ?: 0
                val percentage = if (totalVotes > 0) count.toFloat() / totalVotes else 0f
                val isUserChoice = option.id in userVotes
                PollResultRow(
                    label = option.label,
                    percentage = percentage,
                    count = count,
                    isUserChoice = isUserChoice
                )
            }
            Text(
                text = pluralStringResource(R.plurals.poll_votes, totalVotes, totalVotes) + if (isEnded) " · " + stringResource(R.string.poll_ended) else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        } else {
            // Voting mode
            if (pollType == Nip88.PollType.SINGLECHOICE) {
                options.forEach { option ->
                    PollOptionRow(
                        label = option.label,
                        selected = false,
                        isRadio = true,
                        onClick = { onVote(listOf(option.id)) }
                    )
                }
            } else {
                // Multiplechoice — track local selection and submit
                var selected by remember { mutableStateOf(setOf<String>()) }
                options.forEach { option ->
                    PollOptionRow(
                        label = option.label,
                        selected = option.id in selected,
                        isRadio = false,
                        onClick = {
                            selected = if (option.id in selected) selected - option.id
                            else selected + option.id
                        }
                    )
                }
                if (selected.isNotEmpty()) {
                    TextButton(
                        onClick = { onVote(selected.toList()) }
                    ) {
                        Text(stringResource(R.string.btn_vote))
                    }
                }
            }
        }
    }
}

@Composable
private fun PollOptionRow(
    label: String,
    selected: Boolean,
    isRadio: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = if (isRadio) {
                    if (selected) "◉" else "○"
                } else {
                    if (selected) "☑" else "☐"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) MaterialTheme.colorScheme.primary
                       else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun PollResultRow(
    label: String,
    percentage: Float,
    count: Int,
    isUserChoice: Boolean
) {
    val animatedFraction by androidx.compose.animation.core.animateFloatAsState(
        targetValue = percentage.coerceIn(0f, 1f),
        animationSpec = androidx.compose.animation.core.tween(durationMillis = 600),
        label = "pollBar"
    )
    val barColor = MaterialTheme.colorScheme.surfaceVariant

    val fillHeight = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val density = LocalDensity.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .onGloballyPositioned { fillHeight.intValue = it.size.height }
    ) {
        // Filled bar — primary color for all options
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction = if (animatedFraction > 0f) animatedFraction else 0.001f)
                .height(with(density) { fillHeight.intValue.toDp() })
                .background(color = barColor)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (isUserChoice) {
                Text(
                    text = "✓ ",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SatoriThemeColors.linkColor
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${(percentage * 100).toInt()}% ($count)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ZapPollSection(
    event: NostrEvent,
    satsCounts: Map<Int, Long>,
    totalSats: Long,
    userVote: Int?,
    isAuthor: Boolean,
    onVote: (Int) -> Unit
) {
    val options = remember(event.id) { Nip69.parseZapPollOptions(event) }
    val isClosed = remember(event.id) { Nip69.isZapPollClosed(event) }
    val hasVoted = userVote != null
    val showResults = hasVoted || isClosed || isAuthor

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        if (showResults) {
            options.forEach { option ->
                val sats = satsCounts[option.index] ?: 0L
                val percentage = if (totalSats > 0) sats.toFloat() / totalSats else 0f
                val isUserChoice = option.index == userVote
                ZapPollResultRow(
                    label = option.label,
                    percentage = percentage,
                    sats = sats,
                    isUserChoice = isUserChoice
                )
            }
            val formattedSats = java.text.NumberFormat.getNumberInstance().format(totalSats)
            Text(
                text = stringResource(R.string.zap_poll_total, formattedSats) + if (isClosed) " \u00b7 " + stringResource(R.string.poll_ended) else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            val minSats = remember(event.id) { Nip69.parseValueMinimum(event) }
            val maxSats = remember(event.id) { Nip69.parseValueMaximum(event) }
            if (minSats != null || maxSats != null) {
                val constraint = buildString {
                    if (minSats != null) append("Min: $minSats sats")
                    if (minSats != null && maxSats != null) append(" \u00b7 ")
                    if (maxSats != null) append("Max: $maxSats sats")
                }
                Text(
                    text = constraint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        } else {
            // Voting mode — click an option to zap-vote
            options.forEach { option ->
                PollOptionRow(
                    label = option.label,
                    selected = false,
                    isRadio = true,
                    onClick = { onVote(option.index) }
                )
            }
        }
    }
}

@Composable
private fun ZapPollResultRow(
    label: String,
    percentage: Float,
    sats: Long,
    isUserChoice: Boolean
) {
    val animatedFraction by androidx.compose.animation.core.animateFloatAsState(
        targetValue = percentage.coerceIn(0f, 1f),
        animationSpec = androidx.compose.animation.core.tween(durationMillis = 600),
        label = "zapPollBar"
    )
    val barColor = MaterialTheme.colorScheme.surfaceVariant

    val fillHeight = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val density = LocalDensity.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .onGloballyPositioned { fillHeight.intValue = it.size.height }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction = if (animatedFraction > 0f) animatedFraction else 0.001f)
                .height(with(density) { fillHeight.intValue.toDp() })
                .background(color = barColor)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (isUserChoice) {
                Text(
                    text = "\u26A1 ",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SatoriThemeColors.zapTextColor
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            val formattedSats = java.text.NumberFormat.getNumberInstance().format(sats)
            Text(
                text = stringResource(R.string.poll_percent_sats, (percentage * 100).toInt(), formattedSats),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun TopZapperBanner(
    avatarUrl: String?,
    name: String,
    sats: Long,
    message: String,
    onClick: () -> Unit
) {
    val orange = SatoriThemeColors.zapColor

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(50)
                )
                .clickable(onClick = onClick)
                .padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)
        ) {
            // Zapper avatar
            ProfilePicture(
                url = avatarUrl,
                size = 18,
                onClick = onClick
            )
            Spacer(Modifier.width(5.dp))

            // Zap icon
            val useZapBolt = io.github.letdown2491.satori.ui.util.useBoltIcon()
            if (useZapBolt) {
                Icon(
                    painter = painterResource(R.drawable.ic_bolt),
                    contentDescription = null,
                    tint = orange,
                    modifier = Modifier.size(13.dp)
                )
            } else {
                Icon(
                    Icons.Outlined.CurrencyBitcoin,
                    contentDescription = null,
                    tint = orange,
                    modifier = Modifier.size(16.dp)
                )
            }

            // Amount
            Text(
                text = io.github.letdown2491.satori.ui.util.AmountFormatter.formatShort(sats),
                style = MaterialTheme.typography.labelSmall,
                color = SatoriThemeColors.zapTextColor
            )

            // Message (if present) — image URLs collapse to "[image]"
            // since the banner only has room for a single line and a
            // dumped URL crowds out the sats amount. Full image renders
            // inline in the engagement drawer below.
            if (message.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = io.github.letdown2491.satori.ui.util.ZapMessageImage.previewText(message),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private val dateTimeFormat = SimpleDateFormat("MMM d, HH:mm", Locale.US)
private val dateTimeYearFormat = SimpleDateFormat("MMM d, yyyy", Locale.US)

/**
 * Format an epoch timestamp into a relative or absolute time string.
 * Avoids Calendar allocations for the s/m/h/d tiers — simple arithmetic.
 */
private fun formatTimestamp(epoch: Long): String {
    val now = System.currentTimeMillis()
    val millis = epoch * 1000
    val diff = now - millis

    if (diff < 0) return dateTimeFormat.format(Date(millis))

    val seconds = diff / 1000
    val minutes = seconds / 60
    val hours = minutes / 60

    if (seconds < 60) return "${seconds}s"
    if (minutes < 60) return "${minutes}m"
    if (hours < 24) return "${hours}h"

    val days = diff / (24 * 60 * 60 * 1000L)
    if (days < 7) return "${days}d"

    val date = Date(millis)
    val cal = java.util.Calendar.getInstance()
    val currentYear = cal.get(java.util.Calendar.YEAR)
    cal.time = date
    val dateYear = cal.get(java.util.Calendar.YEAR)

    return if (dateYear != currentYear) {
        dateTimeYearFormat.format(date)
    } else {
        dateTimeFormat.format(date)
    }
}

/**
 * Self-contained NIP-05 badge that observes verification state.
 * Handles its own subscription to nip05Repo.version so it works correctly
 * in any context (feed, profile, quoted notes, etc.).
 */
@Composable
internal fun Nip05Badge(
    nip05: String,
    pubkey: String,
    nip05Repo: Nip05Repository?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    maxLines: Int = 1,
    /** When false, render only the verification icon — no handle text. The handle itself
     *  is reserved for the profile screen; everywhere else (feed, threads, comments) just
     *  the badge icon appears next to the username. */
    showHandle: Boolean = true,
) {
    if (nip05.isBlank()) return
    LaunchedEffect(nip05Repo, pubkey, nip05) {
        nip05Repo?.checkOrFetch(pubkey, nip05)
    }
    val version = nip05Repo?.version?.collectAsState()
    // Read .value to ensure Compose tracks this state
    val v = version?.value ?: 0
    val status = if (v >= 0) nip05Repo?.getStatus(pubkey) else null
    val isImpersonator = status == Nip05Status.IMPERSONATOR
    val isError = status == Nip05Status.ERROR
    val textColor = when {
        isImpersonator || isError -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> SatoriThemeColors.linkColor
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.then(
            when {
                isError -> Modifier.clickable { nip05Repo?.retry(pubkey) }
                onClick != null -> Modifier.clickable(onClick = onClick)
                else -> Modifier
            }
        )
    ) {
        if (!showHandle) {
            // Icon-only badge: appears once verification resolves. No retry icon here —
            // a transient relay error shouldn't flag every row across the timeline.
            when {
                status == Nip05Status.VERIFIED -> Icon(
                    Icons.Default.Verified,
                    contentDescription = stringResource(R.string.cd_verified),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                isImpersonator -> Icon(
                    Icons.Default.Cancel,
                    contentDescription = stringResource(R.string.cd_impersonator),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(14.dp)
                )
            }
            return@Row
        }
        Text(
            text = nip05,
            style = MaterialTheme.typography.bodySmall,
            color = textColor,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (status == Nip05Status.VERIFIED) {
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.Default.Verified,
                contentDescription = stringResource(R.string.cd_verified),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
        }
        if (isImpersonator) {
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.Default.Cancel,
                contentDescription = stringResource(R.string.cd_impersonator),
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(14.dp)
            )
        }
        if (isError) {
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.Default.Refresh,
                contentDescription = stringResource(R.string.cd_retry_verification),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

/** Show more under a shortened long post, or Show less once it's open. */
@Composable
private fun ColumnScope.LongNoteButton(expanded: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.align(Alignment.CenterHorizontally)
    ) {
        Text(
            text = stringResource(if (expanded) R.string.translate_show_less else R.string.translate_show_more),
            style = MaterialTheme.typography.labelMedium,
            color = SatoriThemeColors.linkColor
        )
    }
}
