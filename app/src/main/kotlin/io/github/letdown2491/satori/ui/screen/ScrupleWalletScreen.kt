package io.github.letdown2491.satori.ui.screen

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.repo.ScrupleMintState
import io.github.letdown2491.satori.repo.ScrupleRecord
import io.github.letdown2491.satori.repo.ScrupleRecord.Kind
import io.github.letdown2491.satori.repo.ScrupleRecord.Status
import io.github.letdown2491.satori.repo.ScrupleRepository
import io.github.letdown2491.satori.repo.ScrupleState
import io.github.letdown2491.satori.repo.TorPreferences
import io.github.letdown2491.satori.ui.component.AmountField
import io.github.letdown2491.satori.ui.component.AmountInput
import io.github.letdown2491.satori.ui.component.BackButton
import io.github.letdown2491.satori.ui.component.LocalCanSign
import io.github.letdown2491.satori.ui.component.NsecPasteGuard
import io.github.letdown2491.satori.ui.component.QrScanner
import io.github.letdown2491.satori.ui.component.SecureWindowWhile
import io.github.letdown2491.satori.ui.component.SegmentedTab
import io.github.letdown2491.satori.ui.component.SegmentedTabs
import io.github.letdown2491.satori.ui.component.authenticateForPrivateKey
import io.github.letdown2491.satori.ui.component.generateQrBitmap
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors
import io.github.letdown2491.satori.ui.theme.satoriSwitchColors
import io.github.letdown2491.satori.ui.util.appLocale
import io.github.letdown2491.satori.ui.util.asString
import io.github.letdown2491.satori.ui.util.rememberTextClipboard
import io.github.letdown2491.satori.ui.util.shortDate
import io.github.letdown2491.satori.ui.util.text
import io.github.letdown2491.satori.ui.util.xsl
import io.github.letdown2491.satori.util.Foreground
import io.github.letdown2491.satori.viewmodel.ScruplePage
import io.github.letdown2491.satori.viewmodel.ScrupleViewModel
import io.github.letdown2491.satori.viewmodel.ScrupleZaps
import io.github.letdown2491.satori.viewmodel.ScrupleZaps.Receiving

private const val WORD_COUNT = 24
private const val CHECK_EVERY_MS = 10_000L
/** A QR code with more than this is too dense for a phone's camera. */
private const val MAX_QR_LENGTH = 1_200

private fun grains(amount: Long): String = "%,d".format(amount)

/** Every page of the Scruple wallet that takes the whole screen. [ScrupleHome] is part of the Wallet screen. */
@Composable
fun ScruplePages(viewModel: ScrupleViewModel, modifier: Modifier = Modifier) {
    BackHandler(onBack = viewModel::back)
    val state by viewModel.state.collectAsState()
    Surface(modifier.fillMaxSize().statusBarsPadding().imePadding(), color = MaterialTheme.colorScheme.background) {
        when (val page = viewModel.page) {
            ScruplePage.Home -> Unit
            ScruplePage.Setup -> SetupPage(viewModel)
            is ScruplePage.Words -> WordsPage(viewModel, page.isNew)
            is ScruplePage.Ready -> ReadyPage(viewModel, state, page.restored)
            ScruplePage.Send -> SendPage(viewModel, state)
            ScruplePage.Receive -> ReceivePage(viewModel, state)
            ScruplePage.History -> HistoryPage(viewModel, state)
            ScruplePage.Settings -> SettingsPage(viewModel, state)
        }
    }
    RecordDetails(viewModel, state)
    ReplaceDialog(viewModel)
    DeleteAnywayDialog(viewModel)
}

// ── Home ─────────────────────────────────────────────────────────────────────

@Composable
fun ScrupleHome(viewModel: ScrupleViewModel, onBack: () -> Unit, tabs: @Composable () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsState()
    val waiting by viewModel.waiting.collectAsState()
    if (state.isOpen) LaunchedEffect(state.key) {
        viewModel.check()
        Foreground.app.everyWhileInFront(CHECK_EVERY_MS) {
            if (viewModel.state.value.records.any { it.isWaitingForMint }) viewModel.check()
        }
    }
    Surface(modifier.fillMaxSize().statusBarsPadding(), color = MaterialTheme.colorScheme.background) {
        HomeContent(viewModel, state, waiting, onBack, tabs)
    }
    RecordDetails(viewModel, state)
}

@Composable
private fun HomeContent(
    viewModel: ScrupleViewModel, state: ScrupleState, waiting: ScrupleZaps.Waiting, onBack: () -> Unit, tabs: @Composable () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        PageHeader(stringResource(R.string.title_wallet), onBack) {
            if (state.exists) IconButton(onClick = { viewModel.show(ScruplePage.Settings) }) {
                Icon(
                    Icons.Outlined.Tune, contentDescription = stringResource(R.string.drawer_settings),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        tabs()
        if (!state.exists) {
            Invitation(onSetUp = { viewModel.show(ScruplePage.Setup) })
            return@Column
        }
        val context = LocalContext.current
        if (!state.wordsSaved) {
            Spacer(Modifier.height(12.dp))
            Notice(stringResource(R.string.scruple_words_not_saved), stringResource(R.string.scruple_save_them)) {
                authenticateForPrivateKey(context, R.string.scruple_show_24, null) { viewModel.showWords() }
            }
        }
        if (TorPreferences.isEnabled()) {
            Spacer(Modifier.height(12.dp))
            Notice(stringResource(R.string.scruple_err_tor))
        } else waiting.problem?.let { problem ->
            Spacer(Modifier.height(12.dp))
            Notice(
                pluralStringResource(R.plurals.scruple_zaps_waiting, waiting.count, waiting.count, problem.text().asString())
            )
        }

        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
        ) {
            if (!state.isOpen) {
                val problem = state.problem
                if (problem == null || viewModel.isBusy) CircularProgressIndicator() else {
                    Problem(problem.text().asString())
                    Spacer(Modifier.height(16.dp))
                    MainButton(stringResource(R.string.tor_setup_retry), onClick = viewModel::open)
                }
            } else {
                Balance(state.balance)
                val moving = state.leaving + state.unfinished
                if (moving > 0) Text(
                    stringResource(R.string.scruple_on_its_way, grains(moving)), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                    WalletActionButton(
                        Icons.Default.ArrowUpward, stringResource(R.string.wallet_send), SatoriThemeColors.zapColor
                    ) { viewModel.show(ScruplePage.Send) }
                    WalletActionButton(
                        Icons.Default.ArrowDownward, stringResource(R.string.wallet_receive), SatoriThemeColors.zapColor
                    ) { viewModel.show(ScruplePage.Receive) }
                }
            }
        }

        val records = state.records.shown()
        if (records.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { viewModel.show(ScruplePage.History) }.padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stringResource(R.string.wallet_recent), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.wallet_view_all), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            records.take(3).forEach { RecordRow(it, viewModel) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Failed zaps to us never became money, so there's nothing to show. */
private fun List<ScrupleRecord>.shown() = filter { it.amount > 0 }

@Composable
private fun Invitation(onSetUp: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Mark()
        Spacer(Modifier.height(16.dp))
        Title(stringResource(R.string.scruple_ecash))
        Spacer(Modifier.height(8.dp))
        Muted(stringResource(R.string.scruple_picker_subtitle), Modifier.padding(horizontal = 24.dp), TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        MainButton(stringResource(R.string.zap_set_up_scruple), onClick = onSetUp)
    }
}

@Composable
private fun Balance(amount: Long) {
    val text = grains(amount)
    Text(
        text, fontSize = if (text.length > 11) 36.sp else 48.sp, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface, maxLines = 1
    )
    Muted(stringResource(R.string.scruple_grains_and_xsl, xsl(amount)))
}

// ── Setup ────────────────────────────────────────────────────────────────────

@Composable
private fun SetupPage(viewModel: ScrupleViewModel) {
    var phrase by remember { mutableStateOf("") }
    var isShown by remember { mutableStateOf(false) }
    var hasMint by remember { mutableStateOf(false) }
    var mint by remember { mutableStateOf("") }
    val clipboard = rememberTextClipboard()
    val words = remember(phrase) { ScrupleRepository.words(phrase) }
    SecureWindowWhile(phrase.isNotEmpty())

    Page(horizontal = Alignment.CenterHorizontally) {
        CloseRow(viewModel::back)
        Mark()
        Spacer(Modifier.height(16.dp))
        Title(stringResource(R.string.scruple_ecash))
        Spacer(Modifier.height(8.dp))
        Muted(stringResource(R.string.scruple_setup_subtitle), Modifier.padding(horizontal = 32.dp), TextAlign.Center)
        Spacer(Modifier.height(24.dp))

        if (words.isEmpty()) {
            Panel {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Key, contentDescription = null, tint = SatoriThemeColors.zapColor, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.scruple_new_title), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Muted(stringResource(R.string.scruple_new_body))
                    Spacer(Modifier.height(12.dp))
                    MainButton(
                        stringResource(R.string.scruple_create), Modifier.align(Alignment.CenterHorizontally),
                        isBusy = viewModel.isBusy, onClick = viewModel::create
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        Panel {
            Column {
                if (words.isNotEmpty()) Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                ) {
                    Muted(stringResource(R.string.scruple_recovery_words))
                    val isComplete = words.size == WORD_COUNT
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val color = if (isComplete) SatoriThemeColors.repostColor else MaterialTheme.colorScheme.onSurfaceVariant
                        if (isComplete) Icon(Icons.Default.Check, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
                        Text(
                            " " + stringResource(R.string.scruple_word_count, words.size, WORD_COUNT),
                            style = MaterialTheme.typography.bodySmall, color = color
                        )
                    }
                }
                BasicTextField(
                    value = phrase,
                    onValueChange = { if (!NsecPasteGuard.blockIfNsec(phrase, it)) phrase = it },
                    enabled = !viewModel.isBusy,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(SatoriThemeColors.zapColor),
                    // Keeps the keyboard from suggesting or learning the words.
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
                    visualTransformation = if (isShown) VisualTransformation.None else HiddenWords,
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        Box(Modifier.heightIn(min = 112.dp).padding(16.dp)) {
                            if (phrase.isEmpty()) Muted(stringResource(R.string.scruple_words_placeholder))
                            inner()
                        }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    PanelButton(Icons.Default.ContentPaste, stringResource(R.string.wallet_paste)) {
                        clipboard.readText { if (!NsecPasteGuard.blockIfNsec(phrase, it)) phrase = it.trim() }
                    }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
                    PanelButton(
                        if (isShown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        stringResource(if (isShown) R.string.scruple_hide_words else R.string.scruple_show_words)
                    ) { isShown = !isShown }
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        if (words.isEmpty()) {
            Note(Icons.Outlined.AccountBalance, stringResource(R.string.scruple_mint_note))
            Note(Icons.Outlined.WarningAmber, stringResource(R.string.scruple_experimental), SatoriThemeColors.paidColor)
        } else {
            Note(Icons.Outlined.Info, stringResource(R.string.scruple_import_note))
            Note(Icons.Outlined.WarningAmber, stringResource(R.string.scruple_one_app_note), SatoriThemeColors.paidColor)
            Note(Icons.Outlined.Key, stringResource(R.string.scruple_words_stay))
            if (hasMint) {
                OutlinedTextField(
                    value = mint, onValueChange = { mint = it }, singleLine = true, enabled = !viewModel.isBusy,
                    label = { Text(stringResource(R.string.scruple_mint_address)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                TextButton(onClick = { hasMint = true }, modifier = Modifier.align(Alignment.Start).offset(x = (-12).dp)) {
                    Text(stringResource(R.string.scruple_add_mint_question))
                }
            }
        }
        viewModel.error?.let { Problem(it.asString()) }
        Spacer(Modifier.height(16.dp))
        MainButton(
            stringResource(R.string.scruple_import), enabled = words.size == WORD_COUNT, isBusy = viewModel.isBusy && words.isNotEmpty()
        ) { viewModel.restore(phrase, if (hasMint) mint else "") }
    }
}

/** Shows letters as dots and keeps the spaces, so it's still clear how many words there are. */
private val HiddenWords = VisualTransformation { text ->
    TransformedText(AnnotatedString(text.text.map { if (it.isWhitespace()) it else '•' }.joinToString("")), OffsetMapping.Identity)
}

@Composable
private fun WordsPage(viewModel: ScrupleViewModel, isNew: Boolean) {
    SecureWindowWhile(true)
    Page {
        CloseRow { viewModel.wordsDone(isNew, saved = false) }
        Text(
            stringResource(R.string.scruple_write_down), style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(8.dp))
        Muted(stringResource(R.string.scruple_write_down_body))
        Spacer(Modifier.height(16.dp))
        viewModel.words.withIndex().chunked(3).forEach { row ->
            Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (index, word) ->
                    Surface(Modifier.weight(1f), shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${index + 1}", style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(word, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Note(Icons.Outlined.Info, stringResource(R.string.scruple_paper_note))
        viewModel.error?.let { Problem(it.asString()) }
        Spacer(Modifier.height(16.dp))
        MainButton(stringResource(R.string.scruple_written_down), Modifier.fillMaxWidth()) { viewModel.wordsDone(isNew, saved = true) }
        if (isNew) TextButton(
            onClick = { viewModel.wordsDone(isNew, saved = false) }, modifier = Modifier.align(Alignment.CenterHorizontally)
        ) { Text(stringResource(R.string.scruple_remind_later)) }
    }
}

@Composable
private fun ReadyPage(viewModel: ScrupleViewModel, state: ScrupleState, restored: Long?) {
    val receiving by viewModel.receiving.collectAsState()
    val canPublish = LocalCanSign.current
    var wants by remember { mutableStateOf(canPublish) }
    val finish = { viewModel.show(ScruplePage.Home) }
    Page(horizontal = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(72.dp))
        Mark()
        Spacer(Modifier.height(16.dp))
        Title(stringResource(if (restored == null) R.string.scruple_ready else R.string.scruple_back))
        Spacer(Modifier.height(16.dp))
        if (restored == null) {
            Muted(stringResource(R.string.scruple_ready_body), Modifier.padding(horizontal = 24.dp), TextAlign.Center)
        } else {
            Balance(restored)
            Spacer(Modifier.height(8.dp))
            if (state.mints.isNotEmpty()) Muted(stringResource(R.string.scruple_found_on, state.mints.joinToString(", ") { it.host }), align = TextAlign.Center)
        }
        Spacer(Modifier.height(24.dp))
        if (canPublish) {
            ReceivingSwitch(wants, enabled = !viewModel.isBusy) { wants = it }
            Spacer(Modifier.height(16.dp))
            Note(Icons.Outlined.Info, stringResource(R.string.scruple_asks_first))
        }
        viewModel.error?.let { Problem(it.asString()) }
        Spacer(Modifier.height(24.dp))
        MainButton(stringResource(R.string.btn_done), Modifier.fillMaxWidth(), isBusy = viewModel.isBusy) {
            if (wants && receiving != Receiving.ON) viewModel.setReceiving(true, then = finish) else finish()
        }
    }
}

@Composable
private fun ReceivingSwitch(isOn: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Panel {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.scruple_get_zapped), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Muted(stringResource(R.string.scruple_get_zapped_body))
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = isOn, onCheckedChange = onChange, enabled = enabled, colors = satoriSwitchColors())
        }
    }
}

@Composable
private fun ReplaceDialog(viewModel: ScrupleViewModel) {
    if (!viewModel.askToReplace) return
    val isReady = viewModel.page is ScruplePage.Ready
    AlertDialog(
        onDismissRequest = viewModel::keepOther,
        title = { Text(stringResource(R.string.scruple_replace_title)) },
        text = { Text(stringResource(R.string.scruple_replace_body)) },
        confirmButton = {
            TextButton(onClick = {
                viewModel.setReceiving(true, replace = true) { if (isReady) viewModel.show(ScruplePage.Home) }
            }) { Text(stringResource(R.string.scruple_replace)) }
        },
        dismissButton = {
            TextButton(onClick = {
                viewModel.keepOther()
                if (isReady) viewModel.show(ScruplePage.Home)
            }) { Text(stringResource(R.string.scruple_keep_other)) }
        }
    )
}

// ── Send and receive ─────────────────────────────────────────────────────────

@Composable
private fun SendPage(viewModel: ScrupleViewModel, state: ScrupleState) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var address by rememberSaveable { mutableStateOf("") }
    var isScanning by remember { mutableStateOf(false) }
    val amount = rememberSaveable(saver = AmountInput.Saver) { AmountInput(0) }
    var mint by remember { mutableStateOf(state.mints.maxByOrNull { it.balance }) }
    val clipboard = rememberTextClipboard()
    val current = state.mints.firstOrNull { it.id == mint?.id } ?: state.mints.firstOrNull()

    Page {
        PageHeader(stringResource(R.string.wallet_send), viewModel::back)
        SegmentedTabs(
            listOf(
                SegmentedTab(stringResource(R.string.scruple_on_chain_tab), painterResource(R.drawable.ic_pt_scruple)),
                SegmentedTab(stringResource(R.string.scruple_as_ecash_tab), rememberVectorPainter(Icons.Default.ArrowUpward))
            ), tab, { tab = it; viewModel.clearError() }
        )
        Spacer(Modifier.height(24.dp))
        AmountField(amount, stringResource(R.string.scruple_grains_and_xsl, xsl(amount.amount)))
        Spacer(Modifier.height(24.dp))
        MintPicker(state.mints, current) { mint = it }
        if (tab == 0) {
            OutlinedTextField(
                value = address, onValueChange = { address = it.trim() }, singleLine = true,
                label = { Text(stringResource(R.string.scruple_address_label)) },
                isError = address.isNotEmpty() && !viewModel.isAddress(address),
                trailingIcon = {
                    Row {
                        IconButton(onClick = { clipboard.readText { address = it.trim() } }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = stringResource(R.string.wallet_paste))
                        }
                        IconButton(onClick = { isScanning = true }) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = stringResource(R.string.wallet_scan_qr))
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            if (current != null) Note(
                Icons.Outlined.Info,
                stringResource(R.string.scruple_withdraw_note, grains(current.minWithdrawal), grains(current.withdrawalFee))
            )
        } else {
            Note(Icons.Outlined.Info, stringResource(R.string.scruple_token_note))
        }
        viewModel.error?.let { Problem(it.asString()) }
        Spacer(Modifier.height(16.dp))
        val isReady = current != null && amount.amount > 0 && (tab == 1 || viewModel.isAddress(address))
        MainButton(
            stringResource(if (tab == 0) R.string.wallet_send else R.string.scruple_make_token),
            Modifier.fillMaxWidth(), enabled = isReady, isBusy = viewModel.isBusy
        ) {
            if (tab == 0) viewModel.withdraw(address, amount.amount, current!!.id) else viewModel.sendToken(amount.amount, current!!.id)
        }
        Muted(
            stringResource(R.string.scruple_balance, grains(current?.balance ?: 0)),
            Modifier.fillMaxWidth().padding(top = 12.dp), TextAlign.Center
        )
    }
    if (isScanning) Scanner(stringResource(R.string.pt_scan_prompt), { isScanning = false }) {
        // Wallets may write it as a link with an amount.
        address = it.trim().substringAfter("scruple:").removePrefix("//").substringBefore('?')
    }
}

@Composable
private fun ReceivePage(viewModel: ScrupleViewModel, state: ScrupleState) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val amount = rememberSaveable(saver = AmountInput.Saver) { AmountInput(1_000_000) }
    var token by remember { mutableStateOf("") }
    var received by remember { mutableStateOf<Long?>(null) }
    var isScanning by remember { mutableStateOf(false) }
    var mint by remember { mutableStateOf(state.mints.firstOrNull()) }
    val clipboard = rememberTextClipboard()
    val current = state.mints.firstOrNull { it.id == mint?.id } ?: state.mints.firstOrNull()

    Page {
        PageHeader(stringResource(R.string.wallet_receive), viewModel::back)
        SegmentedTabs(
            listOf(
                SegmentedTab(stringResource(R.string.scruple_on_chain_tab), painterResource(R.drawable.ic_pt_scruple)),
                SegmentedTab(stringResource(R.string.scruple_as_ecash_tab), rememberVectorPainter(Icons.Default.ArrowDownward))
            ), tab, { tab = it; viewModel.clearError() }
        )
        Spacer(Modifier.height(24.dp))
        if (tab == 0) {
            AmountField(amount, stringResource(R.string.scruple_grains_and_xsl, xsl(amount.amount)))
            Spacer(Modifier.height(24.dp))
            MintPicker(state.mints, current) { mint = it }
            if (current != null) Note(Icons.Outlined.Info, stringResource(R.string.scruple_deposit_note, grains(current.minDeposit)))
            viewModel.error?.let { Problem(it.asString()) }
            Spacer(Modifier.height(16.dp))
            MainButton(
                stringResource(R.string.scruple_get_address), Modifier.fillMaxWidth(),
                enabled = current != null && amount.amount >= current.minDeposit, isBusy = viewModel.isBusy
            ) { viewModel.requestDeposit(amount.amount, current!!.id) }
        } else {
            Panel {
                Column {
                    BasicTextField(
                        value = token, onValueChange = { token = it; received = null }, enabled = !viewModel.isBusy, maxLines = 6,
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(SatoriThemeColors.zapColor),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            Box(Modifier.heightIn(min = 112.dp).padding(16.dp)) {
                                if (token.isEmpty()) Muted(stringResource(R.string.scruple_token_placeholder))
                                inner()
                            }
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        PanelButton(Icons.Default.ContentPaste, stringResource(R.string.wallet_paste)) {
                            clipboard.readText { token = it.trim(); received = null }
                        }
                        Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
                        PanelButton(Icons.Outlined.QrCodeScanner, stringResource(R.string.wallet_scan_qr)) { isScanning = true }
                    }
                }
            }
            received?.let {
                Spacer(Modifier.height(16.dp))
                Note(Icons.Default.Check, stringResource(R.string.scruple_got, grains(it)), SatoriThemeColors.repostColor)
            }
            viewModel.error?.let { Problem(it.asString()) }
            Spacer(Modifier.height(16.dp))
            MainButton(
                stringResource(R.string.wallet_receive), Modifier.fillMaxWidth(),
                enabled = token.isNotBlank(), isBusy = viewModel.isBusy
            ) { viewModel.receiveToken(token) { received = it; token = "" } }
        }
    }
    if (isScanning) Scanner(stringResource(R.string.scruple_token_placeholder), { isScanning = false }) { token = it.trim(); received = null }
}

/** Shown once there's more than one mint to pick from. */
@Composable
private fun MintPicker(mints: List<ScrupleMintState>, selected: ScrupleMintState?, onSelect: (ScrupleMintState) -> Unit) {
    if (mints.size < 2) return
    Panel {
        Column {
            mints.forEachIndexed { index, mint ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Row(
                    Modifier.fillMaxWidth().selectable(mint.id == selected?.id, role = Role.RadioButton) { onSelect(mint) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(mint.host, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        Muted(stringResource(R.string.scruple_balance, grains(mint.balance)))
                    }
                    if (mint.id == selected?.id) Icon(Icons.Default.Check, contentDescription = null, tint = SatoriThemeColors.zapColor)
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun Scanner(prompt: String, onDismiss: () -> Unit, onResult: (String) -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                QrScanner(
                    onResult = { onDismiss(); onResult(it) }, modifier = Modifier.fillMaxWidth().height(320.dp), promptText = prompt
                )
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) }
            }
        }
    }
}

// ── History ──────────────────────────────────────────────────────────────────

@Composable
private fun HistoryPage(viewModel: ScrupleViewModel, state: ScrupleState) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        PageHeader(stringResource(R.string.wallet_transactions), viewModel::back)
        LazyColumn(Modifier.fillMaxSize()) {
            items(state.records.shown(), key = { it.id }) { RecordRow(it, viewModel) }
        }
    }
}

@Composable
private fun RecordRow(record: ScrupleRecord, viewModel: ScrupleViewModel) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { viewModel.openDetails(record) }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape), contentAlignment = Alignment.Center
        ) {
            val icon = when (record.kind) {
                Kind.ZAP_SENT, Kind.ZAP_RECEIVED -> painterResource(R.drawable.ic_bolt)
                Kind.TOKEN_SENT, Kind.WITHDRAWAL -> rememberVectorPainter(Icons.Default.ArrowUpward)
                Kind.TOKEN_RECEIVED, Kind.DEPOSIT -> rememberVectorPainter(Icons.Default.ArrowDownward)
            }
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title(record, viewModel), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            val status = status(record)
            Text(
                status ?: date(record.createdAt), style = MaterialTheme.typography.bodySmall,
                color = if (record.isUndelivered) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            signedAmount(record), style = MaterialTheme.typography.bodyLarge,
            // Not in the balance, or not any more.
            color = if (record.status == Status.DONE) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private val ScrupleRecord.isIncoming: Boolean
    get() = kind == Kind.ZAP_RECEIVED || kind == Kind.TOKEN_RECEIVED || kind == Kind.DEPOSIT

private fun signedAmount(record: ScrupleRecord) = (if (record.isIncoming) "+" else "-") + grains(record.amount)

@Composable
private fun date(seconds: Long): String = shortDate(seconds, appLocale(), withTime = true)

@Composable
private fun title(record: ScrupleRecord, viewModel: ScrupleViewModel): String {
    val name = record.person?.let { viewModel.profile(it)?.displayString ?: "${it.take(8)}…" }
    return when (record.kind) {
        Kind.ZAP_SENT -> stringResource(R.string.scruple_zap_to, name ?: stringResource(R.string.zap_someone))
        Kind.ZAP_RECEIVED -> stringResource(R.string.scruple_zap_from, name ?: stringResource(R.string.zap_someone))
        Kind.TOKEN_SENT -> stringResource(R.string.scruple_sent_ecash)
        Kind.TOKEN_RECEIVED -> stringResource(R.string.scruple_received_ecash)
        Kind.DEPOSIT -> stringResource(R.string.scruple_deposit)
        Kind.WITHDRAWAL -> stringResource(R.string.scruple_withdrawal)
    }
}

/** Null once there's nothing left to say. */
@Composable
private fun status(record: ScrupleRecord): String? = when (record.status) {
    Status.DONE -> null
    Status.FAILED -> stringResource(
        if (record.kind == Kind.DEPOSIT) R.string.wallet_tx_failed else R.string.scruple_returned
    )
    Status.PENDING -> when {
        record.isUndelivered -> stringResource(R.string.scruple_not_delivered)
        record.kind == Kind.DEPOSIT -> stringResource(R.string.scruple_waiting_deposit)
        record.kind == Kind.TOKEN_SENT && record.token != null -> stringResource(R.string.scruple_not_shared)
        else -> stringResource(R.string.wallet_tx_pending)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordDetails(viewModel: ScrupleViewModel, state: ScrupleState) {
    val record = state.records.firstOrNull { it.id == viewModel.openRecord } ?: return
    val sheet = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    val clipboard = rememberTextClipboard()
    val context = LocalContext.current
    if (record.isWaitingForMint) LaunchedEffect(record.id) {
        Foreground.app.everyWhileInFront(CHECK_EVERY_MS) { viewModel.check() }
    }
    ModalBottomSheet(onDismissRequest = { viewModel.openDetails(null) }, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                title(record, viewModel), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Balance(record.amount)
            Spacer(Modifier.height(4.dp))
            Muted(listOfNotNull(date(record.createdAt), status(record)).joinToString(" · "), align = TextAlign.Center)
            if (record.message.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(record.message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(16.dp))

            val isWaiting = record.status == Status.PENDING
            val copyable = when {
                record.kind == Kind.TOKEN_SENT -> record.token
                record.kind == Kind.DEPOSIT && isWaiting -> record.address
                record.kind == Kind.WITHDRAWAL -> record.address
                else -> null
            }
            if (copyable != null) {
                if (record.kind != Kind.WITHDRAWAL && copyable.length <= MAX_QR_LENGTH) {
                    val qr = remember(copyable) { generateQrBitmap(copyable) }
                    Box(Modifier.size(224.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(8.dp)) {
                        Image(qr.asImageBitmap(), contentDescription = stringResource(R.string.scruple_qr), modifier = Modifier.matchParentSize())
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Panel {
                    Text(
                        copyable, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(16.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            when {
                record.kind == Kind.DEPOSIT && isWaiting -> Muted(stringResource(R.string.scruple_deposit_waiting_note), align = TextAlign.Center)
                record.kind == Kind.WITHDRAWAL && isWaiting -> Muted(stringResource(R.string.scruple_withdrawal_note), align = TextAlign.Center)
                record.kind == Kind.TOKEN_SENT && record.token != null -> Muted(stringResource(R.string.scruple_token_warning), align = TextAlign.Center)
                record.isUndelivered -> Muted(
                    stringResource(
                        when {
                            record.zap?.isElsewhere == true -> R.string.scruple_elsewhere
                            record.zap?.signed == null -> R.string.scruple_err_not_signed
                            else -> R.string.scruple_err_undelivered
                        }
                    ),
                    align = TextAlign.Center
                )
            }
            viewModel.error?.let { Problem(it.asString()) }
            Spacer(Modifier.height(16.dp))
            when {
                record.isUndelivered -> MainButton(stringResource(R.string.tor_setup_retry), Modifier.fillMaxWidth(), isBusy = viewModel.isBusy) {
                    viewModel.retryZap(record.id)
                }
                record.kind == Kind.TOKEN_SENT && record.token != null -> {
                    MainButton(stringResource(R.string.scruple_share), Modifier.fillMaxWidth()) {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, record.token)
                        context.startActivity(Intent.createChooser(send, null))
                        viewModel.markShared(record.id)
                    }
                    TextButton(onClick = { clipboard.setText(record.token, isSecret = true); viewModel.markShared(record.id) }) {
                        Text(stringResource(R.string.scruple_copy))
                    }
                }
                copyable != null -> MainButton(stringResource(R.string.wallet_copy_address), Modifier.fillMaxWidth()) { clipboard.setText(copyable) }
            }
        }
    }
}

// ── Settings ─────────────────────────────────────────────────────────────────

@Composable
private fun SettingsPage(viewModel: ScrupleViewModel, state: ScrupleState) {
    val context = LocalContext.current
    val receiving by viewModel.receiving.collectAsState()
    var isAdding by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    Page {
        PageHeader(stringResource(R.string.scruple_ecash), viewModel::back)
        if (LocalCanSign.current) {
            ReceivingSwitch(receiving == Receiving.ON, enabled = !viewModel.isBusy && state.canZap) { viewModel.setReceiving(it) }
            if (receiving == Receiving.ANOTHER_WALLET) {
                Spacer(Modifier.height(12.dp))
                Note(Icons.Outlined.Info, stringResource(R.string.scruple_other_wallet_note))
            }
            Spacer(Modifier.height(16.dp))
        }
        viewModel.error?.let { Problem(it.asString()); Spacer(Modifier.height(16.dp)) }

        Panel {
            Row(
                Modifier.fillMaxWidth().clickable { authenticateForPrivateKey(context, R.string.scruple_show_24, null) { viewModel.showWords() } }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Key, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.scruple_show_24), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        Spacer(Modifier.height(24.dp))

        Muted(stringResource(R.string.scruple_mints))
        Spacer(Modifier.height(8.dp))
        Panel {
            Column {
                state.mints.forEach { mint ->
                    Column(Modifier.padding(16.dp)) {
                        Text(mint.host, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        Muted(stringResource(R.string.scruple_mint_details, grains(mint.balance), mint.threshold, mint.operators))
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }
                Text(
                    stringResource(R.string.scruple_add_mint), style = MaterialTheme.typography.bodyLarge, color = SatoriThemeColors.zapTextColor,
                    modifier = Modifier.fillMaxWidth().clickable { viewModel.clearError(); isAdding = true }.padding(16.dp)
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Note(Icons.Outlined.WarningAmber, stringResource(R.string.scruple_experimental), SatoriThemeColors.paidColor)
        Spacer(Modifier.height(24.dp))
        TextButton(onClick = { isDeleting = true }, modifier = Modifier.offset(x = (-12).dp)) {
            Text(stringResource(R.string.scruple_delete), color = MaterialTheme.colorScheme.error)
        }
    }

    if (isAdding) {
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { isAdding = false },
            title = { Text(stringResource(R.string.scruple_add_mint)) },
            text = {
                Column {
                    Text(stringResource(R.string.scruple_add_mint_body))
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = url, onValueChange = { url = it }, singleLine = true,
                        label = { Text(stringResource(R.string.scruple_mint_address)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                    )
                    viewModel.error?.let { Problem(it.asString()) }
                }
            },
            confirmButton = {
                TextButton(enabled = url.isNotBlank() && !viewModel.isBusy, onClick = { viewModel.addMint(url) { isAdding = false } }) {
                    Text(stringResource(R.string.btn_add))
                }
            },
            dismissButton = { TextButton(onClick = { isAdding = false }) { Text(stringResource(R.string.btn_cancel)) } }
        )
    }
    if (isDeleting) AlertDialog(
        onDismissRequest = { isDeleting = false },
        title = { Text(stringResource(R.string.scruple_delete_title)) },
        text = {
            Column {
                Text(if (state.isOpen) stringResource(R.string.scruple_delete_body, grains(state.balance)) else stringResource(R.string.scruple_delete_unopened))
                // The words bring back money in the wallet, not money that's on its way.
                val open = state.records.count { it.status == Status.PENDING }
                if (open > 0) {
                    Spacer(Modifier.height(12.dp))
                    Text(pluralStringResource(R.plurals.scruple_delete_open, open, open), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { isDeleting = false; authenticateForPrivateKey(context, R.string.scruple_delete, null) { viewModel.deleteWallet() } }) {
                Text(stringResource(R.string.scruple_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { isDeleting = false }) { Text(stringResource(R.string.btn_cancel)) } }
    )
}

@Composable
private fun DeleteAnywayDialog(viewModel: ScrupleViewModel) {
    if (!viewModel.askToDeleteAnyway) return
    AlertDialog(
        onDismissRequest = viewModel::keepWallet,
        title = { Text(stringResource(R.string.scruple_delete_title)) },
        text = { Text(stringResource(R.string.scruple_delete_still_on)) },
        confirmButton = {
            TextButton(onClick = { viewModel.deleteWallet(anyway = true) }) {
                Text(stringResource(R.string.scruple_delete_anyway), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = viewModel::keepWallet) { Text(stringResource(R.string.btn_cancel)) } }
    )
}

// ── Pieces ───────────────────────────────────────────────────────────────────

@Composable
private fun Page(horizontal: Alignment.Horizontal = Alignment.Start, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        horizontalAlignment = horizontal, content = content
    )
}

@Composable
private fun PageHeader(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // Lines the arrow up with the page's edge.
        BackButton(onClick = onBack, modifier = Modifier.offset(x = (-12).dp))
        // As in the app bar on the Lightning tab, so the title stays put when switching tabs.
        Text(
            title, style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f).offset(x = (-8).dp)
        )
        actions()
    }
}

@Composable
private fun CloseRow(onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.End) {
        Surface(Modifier.clip(CircleShape).clickable(onClick = onClose), color = MaterialTheme.colorScheme.surfaceVariant, shape = CircleShape) {
            Text(
                stringResource(R.string.wallet_close), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun Mark() = Icon(
    painterResource(R.drawable.ic_pt_scruple), contentDescription = null,
    tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(48.dp)
)

@Composable
private fun Title(text: String) = Text(
    text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
    color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center
)

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) = Text(
    text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = align, modifier = modifier
)

@Composable
private fun Problem(text: String) = Text(
    text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
    modifier = Modifier.fillMaxWidth().padding(top = 12.dp), textAlign = TextAlign.Center
)

@Composable
private fun Panel(content: @Composable () -> Unit) = Surface(
    Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, content = content
)

@Composable
private fun androidx.compose.foundation.layout.RowScope.PanelButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.weight(1f).clickable(onClick = onClick).heightIn(min = 48.dp).padding(8.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = SatoriThemeColors.zapColor, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun Note(icon: ImageVector, text: String, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(top = 2.dp).size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Notice(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Surface(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = SatoriThemeColors.paidColor, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f).padding(vertical = 4.dp, horizontal = 0.dp))
            if (action != null) TextButton(onClick = onAction) { Text(action, fontWeight = FontWeight.SemiBold) } else Spacer(Modifier.width(10.dp))
        }
    }
}

@Composable
private fun MainButton(
    label: String, modifier: Modifier = Modifier, enabled: Boolean = true, isBusy: Boolean = false, onClick: () -> Unit
) {
    Button(onClick = onClick, enabled = enabled && !isBusy, shape = CircleShape, modifier = modifier.heightIn(min = 52.dp)) {
        if (isBusy) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
        }
        Text(
            label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
}
