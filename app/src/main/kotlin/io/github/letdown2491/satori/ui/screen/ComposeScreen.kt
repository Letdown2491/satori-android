package io.github.letdown2491.satori.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.Nip19
import io.github.letdown2491.satori.nostr.Nip88
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.MentionCandidate
import io.github.letdown2491.satori.repo.PowPreferences
import io.github.letdown2491.satori.repo.ProfileRepository
import io.github.letdown2491.satori.ui.component.AltTextEditorDialog
import io.github.letdown2491.satori.ui.component.BackButton
import io.github.letdown2491.satori.ui.component.EmojiShortcodePopup
import io.github.letdown2491.satori.ui.component.EmojiVisualTransformation
import io.github.letdown2491.satori.ui.component.MentionOutputTransformation
import io.github.letdown2491.satori.ui.component.OutlinedButton
import io.github.letdown2491.satori.ui.component.OutlinedTextField
import io.github.letdown2491.satori.ui.component.ProfilePicture
import io.github.letdown2491.satori.ui.component.QuoteBlock
import io.github.letdown2491.satori.ui.component.RichContent
import io.github.letdown2491.satori.ui.component.TextButton
import io.github.letdown2491.satori.ui.component.TopAppBar
import io.github.letdown2491.satori.ui.component.detectEmojiAutocomplete
import io.github.letdown2491.satori.ui.component.insertEmojiShortcode
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors
import io.github.letdown2491.satori.ui.theme.quotedPost
import io.github.letdown2491.satori.ui.util.asString
import io.github.letdown2491.satori.viewmodel.ComposeViewModel
import io.github.letdown2491.satori.viewmodel.PowManager
import io.github.letdown2491.satori.viewmodel.PowStatus

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ComposeScreen(
    viewModel: ComposeViewModel,
    relayPool: RelayPool,
    replyTo: NostrEvent?,
    quoteTo: NostrEvent? = null,
    onBack: () -> Unit,
    onSaveDraft: () -> Unit = {},
    outboxRouter: io.github.letdown2491.satori.relay.OutboxRouter? = null,
    eventRepo: EventRepository? = null,
    profileRepo: ProfileRepository? = null,
    userPubkey: String? = null,
    signer: io.github.letdown2491.satori.nostr.NostrSigner? = null,
    onNotePublished: (() -> Unit)? = null,
    powManager: PowManager? = null,
    powPrefs: PowPreferences? = null,
    resolvedEmojis: Map<String, String> = emptyMap()
) {
    val content by viewModel.content.collectAsState()
    val publishing by viewModel.publishing.collectAsState()
    val error by viewModel.error.collectAsState()
    val uploadedUrls by viewModel.uploadedUrls.collectAsState()
    val uploadProgress by viewModel.uploadProgress.collectAsState()
    val countdownSeconds by viewModel.countdownSeconds.collectAsState()
    val mentionCandidates by viewModel.mentionCandidates.collectAsState()
    val mentionQuery by viewModel.mentionQuery.collectAsState()
    val explicit by viewModel.explicit.collectAsState()
    val hashtags by viewModel.hashtags.collectAsState()
    val powEnabled by viewModel.powEnabled.collectAsState()
    val galleryMode by viewModel.galleryMode.collectAsState()
    // Alt text (NIP-92 imeta) — per-image editor state
    val altTexts by viewModel.altTexts.collectAsState()
    var altEditorUrl by remember { mutableStateOf<String?>(null) }

    altEditorUrl?.let { url ->
        AltTextEditorDialog(
            url = url,
            initialAlt = altTexts[url] ?: "",
            onSave = { value ->
                viewModel.setAltText(url, value)
                altEditorUrl = null
            },
            onDismiss = { altEditorUrl = null }
        )
    }
    val pollEnabled by viewModel.pollEnabled.collectAsState()
    val pollOptions by viewModel.pollOptions.collectAsState()
    val pollType by viewModel.pollType.collectAsState()
    val isZapPoll by viewModel.isZapPoll.collectAsState()
    val zapPollMinSats by viewModel.zapPollMinSats.collectAsState()
    val zapPollMaxSats by viewModel.zapPollMaxSats.collectAsState()
    val zapPollConsensus by viewModel.zapPollConsensus.collectAsState()
    val privateReply by viewModel.privateReply.collectAsState()
    val privateReplyLocked by viewModel.privateReplyLocked.collectAsState()

    val published by viewModel.published.collectAsState()
    LaunchedEffect(published) {
        if (published) {
            viewModel.onPublishedShown()
            onBack()
        }
    }
    // Back works like Undo during the countdown, so a post is never sent after Undo is gone
    BackHandler(enabled = countdownSeconds != null) { viewModel.cancelPublish() }

    LaunchedEffect(replyTo) {
        viewModel.configureForReply(replyTo)
    }
    val powStatus = powManager?.status?.collectAsState()?.value ?: PowStatus.Idle
    val isMiningBusy = powStatus is PowStatus.Mining
    val context = LocalContext.current
    val resources = LocalResources.current


    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.uploadMedia(uris, context.contentResolver, signer)
    }

    val outputTransformation = remember(profileRepo, resolvedEmojis) {
        MentionOutputTransformation(
            resolveDisplayName = { bech32 ->
                if (profileRepo == null) return@MentionOutputTransformation null
                try {
                    val data = Nip19.decodeNostrUri("nostr:$bech32")
                    if (data is io.github.letdown2491.satori.nostr.NostrUriData.ProfileRef) {
                        profileRepo.get(data.pubkey)?.displayString
                    } else null
                } catch (_: Exception) { null }
            },
            resolvedEmojis = resolvedEmojis
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            galleryMode -> stringResource(R.string.compose_gallery_mode)
                            quoteTo != null -> stringResource(R.string.compose_quote)
                            replyTo != null -> stringResource(R.string.compose_reply)
                            else -> stringResource(R.string.compose_new_post)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    BackButton(onClick = if (countdownSeconds != null) viewModel::cancelPublish else onBack)
                },
                actions = {
                    if (replyTo != null || quoteTo != null) {
                        // No gallery toggle when replying or quoting
                    } else if (galleryMode) {
                        TextButton(
                            onClick = { viewModel.toggleGalleryMode() }
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.Article,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.compose_switch_to_text))
                        }
                    } else {
                        TextButton(
                            onClick = { viewModel.toggleGalleryMode() }
                        ) {
                            Icon(
                                Icons.Outlined.PhotoLibrary,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.btn_gallery))
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .navigationBarsPadding()
                .imePadding()
        ) {
            if (galleryMode) {
                // ---- Gallery mode: completely separate layout ----
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp)
                        .padding(top = 16.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    // Upload area
                    GalleryComposeSection(
                        uploadedUrls = uploadedUrls,
                        uploadProgress = uploadProgress?.asString(),
                        countdownSeconds = countdownSeconds,
                        savedAltUrls = altTexts.keys,
                        isImageUpload = { viewModel.isImageUpload(it) },
                        onEditAlt = { altEditorUrl = it },
                        onPickMedia = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        onRemoveUrl = { viewModel.removeMediaUrl(it) }
                    )

                    Spacer(Modifier.height(12.dp))

                    // Emoji shortcode autocomplete for gallery caption
                    val galleryEmojiState = remember(content) { detectEmojiAutocomplete(content) }
                    if (galleryEmojiState != null) {
                        EmojiShortcodePopup(
                            query = galleryEmojiState.query,
                            resolvedEmojis = resolvedEmojis,
                            onSelect = { shortcode ->
                                val newTfv = insertEmojiShortcode(content, galleryEmojiState.triggerIndex, shortcode)
                                viewModel.updateContent(newTfv)
                            }
                        )
                    }

                    // Caption text field (plain OutlinedTextField, no GIF keyboard / contentReceiver)
                    val galleryEmojiVisual = remember(resolvedEmojis) {
                        EmojiVisualTransformation(resolvedEmojis)
                    }
                    OutlinedTextField(
                        value = content,
                        onValueChange = { new ->
                            if (!io.github.letdown2491.satori.ui.component.NsecPasteGuard.blockIfNsec(content.text, new.text)) {
                                viewModel.updateContent(new)
                            }
                        },
                        label = { Text(stringResource(R.string.compose_gallery_placeholder)) },
                        enabled = !publishing && countdownSeconds == null,
                        visualTransformation = galleryEmojiVisual,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 100.dp),
                        maxLines = 8
                    )

                    // Toolbar row: NSFW and PoW only
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            val nextState = !explicit
                            viewModel.toggleExplicit()
                            android.widget.Toast.makeText(context, resources.getString(if (nextState) R.string.compose_explicit_on else R.string.compose_explicit_off), android.widget.Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(
                                Icons.Outlined.Warning,
                                contentDescription = stringResource(R.string.compose_mark_explicit),
                                tint = if (explicit) MaterialTheme.colorScheme.error
                                       else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(onClick = {
                            val prefs = powPrefs
                            if (prefs != null) {
                                val nextState = !powEnabled
                                viewModel.togglePow(prefs)
                                android.widget.Toast.makeText(context, resources.getString(if (nextState) R.string.compose_pow_on else R.string.compose_pow_off), android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(
                                Icons.Outlined.Shield,
                                contentDescription = stringResource(R.string.drawer_proof_of_work),
                                tint = if (powEnabled) SatoriThemeColors.zapColor
                                       else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(Modifier.weight(1f))
                    }

                    // NSFW feedback banner
                    AnimatedVisibility(
                        visible = explicit,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.content_marked_nsfw),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    // Hashtag chips
                    AnimatedVisibility(
                        visible = hashtags.isNotEmpty(),
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp, horizontal = 4.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Tag,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(16.dp)
                                    .padding(top = 2.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                hashtags.forEach { tag ->
                                    Text(
                                        text = "#$tag",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SatoriThemeColors.linkColor
                                    )
                                }
                            }
                        }
                    }

                    error?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = it.asString(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            } else {
                // ---- Regular note mode: existing compose flow ----
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp)
                        .padding(top = 16.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    // Reply context (expandable)
                    replyTo?.let {
                        val replyProfile = profileRepo?.get(it.pubkey)
                        val replyAuthorName = replyProfile?.displayString
                            ?: "${it.pubkey.take(8)}..."
                        var replyExpanded by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp)
                                .heightIn(min = 48.dp)
                                .clickable { replyExpanded = !replyExpanded }
                        ) {
                            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    ProfilePicture(url = replyProfile?.picture, size = 24)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.compose_replying_to),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = replyAuthorName,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = if (replyExpanded) Icons.Filled.KeyboardArrowUp
                                            else Icons.Filled.KeyboardArrowDown,
                                        contentDescription = stringResource(if (replyExpanded) R.string.cd_collapse else R.string.cd_expand),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                if (it.content.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = if (replyExpanded) it.content
                                            else it.content.take(140) + if (it.content.length > 140) "..." else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = if (replyExpanded) Int.MAX_VALUE else 2
                                    )
                                }
                            }
                        }
                    }

                    // Quote context with resolved display names
                    quoteTo?.let {
                        val quoteAuthorName = profileRepo?.get(it.pubkey)?.displayString
                            ?: "${it.pubkey.take(8)}..."
                        QuoteBlock(modifier = Modifier.padding(bottom = 12.dp)) {
                            Column {
                                Text(
                                    text = quoteAuthorName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = it.content.take(200) + if (it.content.length > 200) "..." else "",
                                    style = MaterialTheme.typography.quotedPost,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 4
                                )
                            }
                        }
                    }

                    // Mention autocomplete dropdown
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
                                        onClick = { viewModel.selectMention(candidate) }
                                    )
                                }
                            }
                        }
                    }

                    // Emoji shortcode autocomplete
                    val emojiState = remember(content) { detectEmojiAutocomplete(content) }
                    if (emojiState != null && mentionQuery == null) {
                        EmojiShortcodePopup(
                            query = emojiState.query,
                            resolvedEmojis = resolvedEmojis,
                            onSelect = { shortcode ->
                                val newTfv = insertEmojiShortcode(content, emojiState.triggerIndex, shortcode)
                                viewModel.updateContent(newTfv)
                            }
                        )
                    }

                    // Text field with GIF keyboard support via BasicTextField(TextFieldState)
                    val textFieldState = remember { TextFieldState(content.text) }
                        val enabled = !publishing && countdownSeconds == null

                    // Sync ViewModel -> TextFieldState (for programmatic updates: upload URL, mention select, etc.)
                    LaunchedEffect(content) {
                        if (textFieldState.text.toString() != content.text) {
                            textFieldState.edit {
                                replace(0, length, content.text)
                                selection = content.selection
                            }
                        }
                    }

                    // Sync TextFieldState -> ViewModel (for user typing)
                    LaunchedEffect(textFieldState) {
                        snapshotFlow {
                            textFieldState.text.toString() to textFieldState.selection
                        }.collect { (text, selection) ->
                            if (text != content.text) {
                                viewModel.updateContent(TextFieldValue(text, selection))
                            }
                        }
                    }

                    BasicTextField(
                        state = textFieldState,
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 160.dp)
                            .contentReceiver(object : ReceiveContentListener {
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
                                        viewModel.uploadMedia(uris, context.contentResolver, signer)
                                    }
                                    return transferableContent.consume { item -> item.uri != null }
                                }
                            }),
                        enabled = enabled,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        inputTransformation = io.github.letdown2491.satori.ui.component.NsecPasteGuard.inputTransformation,
                        lineLimits = TextFieldLineLimits.MultiLine(),
                        outputTransformation = outputTransformation,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = if (enabled) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        decorator = { innerTextField ->
                            Box(modifier = Modifier.padding(vertical = 8.dp)) {
                                if (textFieldState.text.isEmpty()) {
                                    Text(
                                        stringResource(R.string.compose_placeholder),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )

                    // Attach row with preview toggle
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            enabled = uploadProgress == null && countdownSeconds == null
                        ) {
                            Icon(
                                Icons.Outlined.Image,
                                contentDescription = stringResource(R.string.cd_attach_media),
                                tint = if (uploadProgress == null && countdownSeconds == null) MaterialTheme.colorScheme.onSurfaceVariant
                                       else LocalContentColor.current
                            )
                        }

                        IconButton(onClick = {
                            val nextState = !explicit
                            viewModel.toggleExplicit()
                            android.widget.Toast.makeText(context, resources.getString(if (nextState) R.string.compose_explicit_on else R.string.compose_explicit_off), android.widget.Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(
                                Icons.Outlined.Warning,
                                contentDescription = stringResource(R.string.compose_mark_explicit),
                                tint = if (explicit) MaterialTheme.colorScheme.error
                                       else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(onClick = {
                            val prefs = powPrefs
                            if (prefs != null) {
                                val nextState = !powEnabled
                                viewModel.togglePow(prefs)
                                android.widget.Toast.makeText(context, resources.getString(if (nextState) R.string.compose_pow_on else R.string.compose_pow_off), android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(
                                Icons.Outlined.Shield,
                                contentDescription = stringResource(R.string.drawer_proof_of_work),
                                tint = if (powEnabled) SatoriThemeColors.zapColor
                                       else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(onClick = { viewModel.togglePoll() }) {
                            Icon(
                                Icons.Outlined.BarChart,
                                contentDescription = stringResource(R.string.compose_add_poll),
                                tint = if (pollEnabled) MaterialTheme.colorScheme.primary
                                       else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Private reply toggle: only meaningful for replies in plain text mode
                        // (private replies don't carry gallery/poll/quote payloads in v1).
                        if (replyTo != null && quoteTo == null && !galleryMode && !pollEnabled) {
                            IconButton(onClick = {
                                // Locked toggles short-circuit in the VM, so the state stays ON.
                                val nextState = if (privateReplyLocked) true else !privateReply
                                viewModel.togglePrivateReply()
                                android.widget.Toast.makeText(context, resources.getString(if (nextState) R.string.compose_private_reply_on else R.string.compose_private_reply_off), android.widget.Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(
                                    imageVector = Icons.Outlined.VisibilityOff,
                                    contentDescription = stringResource(R.string.compose_private_reply),
                                    tint = if (privateReply) SatoriThemeColors.paidColor
                                           else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                    }

                    // Uploading indicator on its own line as a capsule pill, so
                    // the label never has to wrap inside the crowded icon row.
                    AnimatedVisibility(
                        visible = uploadProgress != null,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(50)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        stringResource(R.string.compose_uploading),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // Attached-images strip (inline note/reply mode) — per-image
                    // alt chip, the non-gallery counterpart of the gallery's
                    // "+ALT" overlay. Sits directly under the attach row so it
                    // can't get lost below the live preview.
                    val altImageUrls = uploadedUrls.filter { viewModel.isImageUpload(it) }
                    if (altImageUrls.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(vertical = 6.dp)
                        ) {
                            altImageUrls.forEach { url ->
                                Box(modifier = Modifier.size(88.dp)) {
                                    AsyncImage(
                                        model = url,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                    )
                                    AltChip(
                                        saved = url in altTexts,
                                        onClick = { altEditorUrl = url },
                                        modifier = Modifier.align(Alignment.TopStart)
                                    )
                                    // Remove the attachment — drops the URL from the
                                    // note text and forgets any description with it.
                                    // A plain Box, not an IconButton: IconButton applies
                                    // its own 40dp state-layer size after the caller's
                                    // modifier, which overrides any size set here.
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(3.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color.White)
                                            .clickable { viewModel.removeMediaUrl(url) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = stringResource(R.string.cd_remove_image),
                                            tint = Color.Black,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Hashtag chips
                    AnimatedVisibility(
                        visible = hashtags.isNotEmpty(),
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp, horizontal = 4.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Tag,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(16.dp)
                                    .padding(top = 2.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                hashtags.forEach { tag ->
                                    Text(
                                        text = "#$tag",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SatoriThemeColors.linkColor
                                    )
                                }
                            }
                        }
                    }

                    // Poll editor
                    AnimatedVisibility(
                        visible = pollEnabled,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            // Poll type selector (Standard / Zap)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                listOf(false to stringResource(R.string.compose_poll_standard), true to stringResource(R.string.cd_zap)).forEach { (isZap, label) ->
                                    val selected = isZapPoll == isZap
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = if (selected) MaterialTheme.colorScheme.outline
                                               else Color.Transparent,
                                        contentColor = if (selected) MaterialTheme.colorScheme.onSurface
                                                       else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { if (!selected) viewModel.toggleZapPoll() }
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                            pollOptions.forEachIndexed { index, option ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                                ) {
                                    OutlinedTextField(
                                        value = option,
                                        onValueChange = { viewModel.updatePollOption(index, it) },
                                        label = { Text(stringResource(R.string.poll_option, index + 1)) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (pollOptions.size > 2) {
                                        IconButton(
                                            onClick = { viewModel.removePollOption(index) },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = stringResource(R.string.compose_remove_option),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 4.dp)
                            ) {
                                if (pollOptions.size < 10) {
                                    TextButton(onClick = { viewModel.addPollOption() }) {
                                        Text(stringResource(R.string.poll_add_option))
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                if (!isZapPoll) {
                                    FilterChip(
                                        selected = pollType == Nip88.PollType.MULTIPLECHOICE,
                                        onClick = { viewModel.togglePollType() },
                                        label = {
                                            Text(
                                                if (pollType == Nip88.PollType.SINGLECHOICE) stringResource(R.string.poll_single_choice)
                                                else stringResource(R.string.poll_multiple_choice)
                                            )
                                        }
                                    )
                                }
                            }
                            // Zap poll settings
                            if (isZapPoll) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    OutlinedTextField(
                                        value = zapPollMinSats?.toString() ?: "",
                                        onValueChange = { viewModel.setZapPollMinSats(it.toLongOrNull()) },
                                        label = { Text(stringResource(R.string.compose_min_sats)) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                    )
                                    OutlinedTextField(
                                        value = zapPollMaxSats?.toString() ?: "",
                                        onValueChange = { viewModel.setZapPollMaxSats(it.toLongOrNull()) },
                                        label = { Text(stringResource(R.string.compose_max_sats)) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                    )
                                }
                            }
                        }
                    }

                    // NSFW feedback banner
                    AnimatedVisibility(
                        visible = explicit,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.content_marked_nsfw),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    // Live preview
                    AnimatedVisibility(
                        visible = !imeVisible && (content.text.isNotBlank() || (pollEnabled && pollOptions.any { it.isNotBlank() })) && eventRepo != null
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            Column(modifier = Modifier.padding(vertical = 12.dp)) {
                                val userProfile = userPubkey?.let { profileRepo?.get(it) }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                ) {
                                    ProfilePicture(url = userProfile?.picture, size = 32)
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = userProfile?.displayString ?: stringResource(R.string.dm_you),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = stringResource(R.string.emoji_preview),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                RichContent(
                                    content = content.text,
                                    emojiMap = resolvedEmojis,
                                    eventRepo = eventRepo
                                )
                                // Poll preview
                                if (pollEnabled) {
                                    val previewOptions = pollOptions.filter { it.isNotBlank() }
                                    if (previewOptions.isNotEmpty()) {
                                        Spacer(Modifier.height(6.dp))
                                        previewOptions.forEachIndexed { index, label ->
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = Color.Transparent,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 2.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                                ) {
                                                    Text(
                                                        text = if (pollType == Nip88.PollType.SINGLECHOICE) "○" else "☐",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                        Text(
                                            text = if (pollType == Nip88.PollType.SINGLECHOICE) stringResource(R.string.compose_poll_single)
                                                   else stringResource(R.string.compose_poll_multiple),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    error?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = it.asString(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // Bottom bar — always visible above keyboard (shared by both modes)
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    if (countdownSeconds != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.cancelPublish() },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Text(stringResource(R.string.btn_undo))
                        }
                        Spacer(Modifier.width(8.dp))
                        Spacer(Modifier.weight(1f))
                        Button(onClick = { viewModel.publishNow() }) {
                            Text(stringResource(R.string.compose_post_now, countdownSeconds!!))
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                    if (!galleryMode && content.text.isNotBlank()) {
                        TextButton(onClick = onSaveDraft) {
                            Text(stringResource(R.string.btn_save_draft))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            viewModel.publish(
                                relayPool = relayPool,
                                replyTo = replyTo,
                                quoteTo = quoteTo,
                                outboxRouter = outboxRouter,
                                signer = signer,
                                onNotePublished = onNotePublished,
                                powManager = powManager,
                                powPrefs = powPrefs,
                                resolvedEmojis = resolvedEmojis
                            )
                        },
                        enabled = !publishing && !isMiningBusy && (content.text.isNotBlank() || uploadedUrls.isNotEmpty())
                    ) {
                        Text(
                            when {
                                isMiningBusy -> stringResource(R.string.compose_mining)
                                publishing -> stringResource(R.string.compose_publishing)
                                else -> stringResource(R.string.compose_publish)
                            }
                        )
                    }
                    }
                }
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
                fontWeight = FontWeight.Medium,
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
        if (candidate.isContact) {
            Text(
                text = stringResource(R.string.profile_tab_following),
                style = MaterialTheme.typography.labelSmall,
                color = SatoriThemeColors.linkColor
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryComposeSection(
    uploadedUrls: List<String>,
    uploadProgress: String?,
    countdownSeconds: Int?,
    savedAltUrls: Set<String>,
    isImageUpload: (String) -> Boolean,
    onEditAlt: (String) -> Unit,
    onPickMedia: () -> Unit,
    onRemoveUrl: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (uploadedUrls.isEmpty()) {
            // Empty state — prominent upload area
            Surface(
                onClick = onPickMedia,
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (uploadProgress != null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(36.dp),
                                strokeWidth = 3.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                uploadProgress,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Outlined.Image,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.compose_gallery_tap_to_add),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            // Image pager with uploaded media
            val pagerState = rememberPagerState(pageCount = { uploadedUrls.size })
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(10.dp))
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    val pageUrl = uploadedUrls[page]
                    Box(modifier = Modifier.fillMaxSize()) {
                        AsyncImage(
                            model = pageUrl,
                            contentDescription = stringResource(R.string.compose_uploaded_media, page + 1),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        // Alt chip (top-start) — "+ ALT" undescribed, "✓ ALT" saved
                        if (isImageUpload(pageUrl)) {
                            AltChip(
                                saved = pageUrl in savedAltUrls,
                                onClick = { onEditAlt(pageUrl) },
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                            )
                        }
                        // Remove button
                        IconButton(
                            onClick = { onRemoveUrl(pageUrl) },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f))
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.btn_remove),
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                // Page indicator dots
                if (uploadedUrls.size > 1) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        repeat(uploadedUrls.size) { index ->
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 3.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (index == pagerState.currentPage)
                                            Color.White
                                        else
                                            Color.White.copy(alpha = 0.4f)
                                    )
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            // Add more / uploading indicator
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onPickMedia,
                    enabled = uploadProgress == null && countdownSeconds == null,
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.compose_add_more), style = MaterialTheme.typography.labelMedium)
                }
                if (uploadProgress != null) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        uploadProgress,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        pluralStringResource(R.plurals.compose_items, uploadedUrls.size, uploadedUrls.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * The composer's per-image alt chip: "+ ALT" on an undescribed image,
 * "✓ ALT" (accent) once a description is saved. Tapping opens the editor;
 * saving nothing (clear) removes the imeta on publish.
 */
@Composable
private fun AltChip(
    saved: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cdText = stringResource(R.string.cd_add_alt_text)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (saved) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.6f))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp)
            .semantics { contentDescription = cdText }
    ) {
        Text(
            text = if (saved) stringResource(R.string.alt_chip_saved) else stringResource(R.string.alt_chip_add),
            style = MaterialTheme.typography.labelSmall,
            color = if (saved) MaterialTheme.colorScheme.onPrimary else Color.White
        )
    }
}
