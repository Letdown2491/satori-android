package io.github.letdown2491.satori.ui.screen

import io.github.letdown2491.satori.viewmodel.ScrupleViewModel
import io.github.letdown2491.satori.viewmodel.ScruplePage
import io.github.letdown2491.satori.ui.component.SegmentedTabs
import io.github.letdown2491.satori.ui.component.SegmentedTab
import io.github.letdown2491.satori.ui.component.LocalWalletOff
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalResources
import io.github.letdown2491.satori.ui.util.appLocale
import io.github.letdown2491.satori.ui.util.asString
import io.github.letdown2491.satori.ui.util.fullDate
import io.github.letdown2491.satori.ui.util.relativeAge
import io.github.letdown2491.satori.ui.util.windowHeightDp
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import io.github.letdown2491.satori.ui.util.rememberTextClipboard
import androidx.core.graphics.set
import androidx.core.graphics.createBitmap
import androidx.compose.foundation.layout.wrapContentWidth
import android.Manifest
import android.content.ClipData
import android.widget.Toast
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Surface
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CameraAlt

import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import io.github.letdown2491.satori.ui.component.BackButton
import io.github.letdown2491.satori.ui.component.OutlinedButton
import io.github.letdown2491.satori.ui.component.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import io.github.letdown2491.satori.ui.component.TextButton
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import io.github.letdown2491.satori.ui.component.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.letdown2491.satori.util.QrDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.NipA3
import io.github.letdown2491.satori.repo.BalanceUnit
import io.github.letdown2491.satori.repo.WalletBalanceDisplayMode
import io.github.letdown2491.satori.repo.WalletTransaction
import io.github.letdown2491.satori.ui.component.NsecPasteGuard
import io.github.letdown2491.satori.ui.component.SatsNumpad
import io.github.letdown2491.satori.ui.util.AmountFormatter
import io.github.letdown2491.satori.viewmodel.NwcRestoreState
import io.github.letdown2491.satori.viewmodel.FeeState
import io.github.letdown2491.satori.viewmodel.DeleteBackupStatus
import io.github.letdown2491.satori.viewmodel.WalletPage
import io.github.letdown2491.satori.viewmodel.WalletState
import io.github.letdown2491.satori.viewmodel.WalletViewModel
import io.github.letdown2491.satori.repo.TransactionStatus

// Full-screen wallet bottom sheets (Transactions, Send, Receive) expand all
// the way to the top of the window — push the grab handle below the status
// bar/camera cutout so it isn't visually clipped by device chrome.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WalletSheetDragHandle() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        BottomSheetDefaults.DragHandle()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(
    viewModel: WalletViewModel,
    scruple: ScrupleViewModel,
    onBack: () -> Unit,
    /** Which tab to open on. Null picks one that has a wallet. */
    startOnScruple: Boolean? = null
) {
    val walletState by viewModel.walletState.collectAsState()
    val currentPage by viewModel.currentPage.collectAsState()

    // Always refresh wallet state when this screen appears
    LaunchedEffect(Unit) {
        viewModel.refreshState()
    }

    // Scruple has pages of its own. Anonymous mode has no wallet at all.
    // The bottom bar and links leave Wallet without closing its pages. The 24 words must not wait there.
    val activity = LocalActivity.current
    DisposableEffect(scruple) {
        scruple.entered()
        onDispose { if (activity?.isChangingConfigurations != true) scruple.left() }
    }
    if (scruple.page != ScruplePage.Home) {
        ScruplePages(scruple)
        return
    }
    val scrupleState by scruple.state.collectAsState()
    val hasScruple = scrupleState.exists
    val isLightningConnected = walletState is WalletState.Connected
    val walletOff = LocalWalletOff.current
    // With no wallet yet, one page offers both.
    val showsTabs = !walletOff && (hasScruple || isLightningConnected)
    var picked by rememberSaveable { mutableStateOf(startOnScruple) }
    val showsScruple = showsTabs && currentPage !is WalletPage.NwcSetup && (picked ?: (hasScruple && !viewModel.nwcRepo.hasConnection()))
    val tabs: @Composable () -> Unit = {
        if (showsTabs) SegmentedTabs(
            listOf(
                SegmentedTab(stringResource(R.string.zap_tab_lightning), painterResource(R.drawable.ic_bolt)),
                SegmentedTab(stringResource(R.string.scruple_name), painterResource(R.drawable.ic_pt_scruple))
            ), if (showsScruple) 1 else 0, { picked = it == 1 }
        )
    }
    if (showsScruple) {
        ScrupleHome(scruple, onBack, tabs)
        return
    }

    // Until a wallet is connected, every page except NWC setup shows the mode picker.
    val showsModePicker = walletState !is WalletState.Connected && currentPage !is WalletPage.NwcSetup
    val goBack: () -> Unit = {
        if (showsModePicker || !viewModel.navigateBack()) onBack()
    }
    // Back goes through Wallet's own pages before leaving it.
    BackHandler(enabled = !showsModePicker && currentPage !is WalletPage.Home, onBack = goBack)

    // The main page has Back in its own top row, and NWC setup has a Close
    // button. The mode picker uses the app bar.
    val hideAppBar = !showsModePicker && (currentPage is WalletPage.Home ||
        currentPage is WalletPage.Transactions ||
        currentPage is WalletPage.ModeSelection ||
        currentPage is WalletPage.NwcSetup ||
        currentPage is WalletPage.SendInput ||
        currentPage is WalletPage.SendAmount ||
        currentPage is WalletPage.SendConfirm ||
        currentPage is WalletPage.Sending ||
        currentPage is WalletPage.SendResult ||
        currentPage is WalletPage.ReceiveAmount ||
        currentPage is WalletPage.ReceiveInvoice ||
        currentPage is WalletPage.ReceiveSuccess)

    // Send and Receive each render as a full-screen bottom sheet over the
    // Home dashboard, matching the Transactions sheet treatment.
    val isSendFlow = currentPage is WalletPage.SendInput ||
        currentPage is WalletPage.SendAmount ||
        currentPage is WalletPage.SendConfirm ||
        currentPage is WalletPage.Sending ||
        currentPage is WalletPage.SendResult
    val isReceiveFlow = currentPage is WalletPage.ReceiveAmount ||
        currentPage is WalletPage.ReceiveInvoice ||
        currentPage is WalletPage.ReceiveSuccess

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (!hideAppBar) {
                TopAppBar(
                    title = { Text(stringResource(R.string.title_wallet)) },
                    navigationIcon = {
                        BackButton(onClick = goBack)
                    }
                )
            }
        }
    ) { padding ->
        when (walletState) {
            is WalletState.NotConnected,
            is WalletState.Connecting,
            is WalletState.Error -> {
                if (currentPage !is WalletPage.NwcSetup) {
                    // Mode picker — must NOT live inside a verticalScroll, otherwise
                    // weighted spacers collapse and the NWC row rides up to the top
                    // of the page instead of anchoring near the bottom.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(horizontal = 16.dp)
                    ) {
                        tabs()
                        WalletModeSelectionContent(
                            onSelectNwc = { viewModel.selectNwcMode() },
                            onSelectScruple = if (showsTabs || walletOff) null else {
                                { scruple.show(ScruplePage.Setup) }
                            }
                        )
                    }
                } else {
                    // NWC setup renders with no TopAppBar, so the Column itself
                    // owns the status-bar inset to keep the Close pill clear of
                    // the device chrome.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        when (currentPage) {
                            is WalletPage.NwcSetup -> WalletConnectionContent(
                                walletState = walletState,
                                connectionString = viewModel.connectionString.collectAsState().value,
                                statusLines = viewModel.statusLines.collectAsState().value.map { it.asString() },
                                nwcRestoreState = viewModel.nwcRestoreState.collectAsState().value,
                                onConnectionStringChange = { viewModel.updateConnectionString(it) },
                                onConnect = { viewModel.connectNwcWallet() },
                                onDisconnect = { viewModel.disconnectWallet() },
                                onRestoreFromBackup = { viewModel.restoreFromNwcBackup() },
                                onDismissRestore = { viewModel.dismissNwcRestore() },
                                onClose = { viewModel.navigateHome() }
                            )
                            else -> {} // handled above (mode picker branch)
                        }
                    }
                }
            }
            is WalletState.Connected -> {
                val balanceMsats = (walletState as WalletState.Connected).balanceMsats
                when (currentPage) {
                    is WalletPage.Home -> {
                        // Preload recent transactions for the inline footer.
                        LaunchedEffect(walletState) {
                            if (walletState is WalletState.Connected) viewModel.loadTransactions()
                        }
                        val profileKey = viewModel.profileRefreshKey.collectAsState().value
                        WalletHomeContent(
                            onBack = onBack,
                            tabs = tabs,
                            balanceMsats = balanceMsats,
                            balanceUnit = viewModel.balanceUnit.collectAsState().value,
                            onSend = { viewModel.navigateTo(WalletPage.SendInput) },
                            onReceive = {
                                viewModel.navigateTo(WalletPage.ReceiveAmount)
                            },
                            onTransactions = {
                                viewModel.loadTransactions()
                                viewModel.navigateTo(WalletPage.Transactions)
                            },
                            onRefresh = { viewModel.refreshBalance() },
                            onSettings = { viewModel.navigateTo(WalletPage.Settings) },
                            lightningAddress = viewModel.lightningAddress.collectAsState().value,
                            recentTransactions = viewModel.transactions.collectAsState().value,
                            profileLookup = remember(profileKey) { { viewModel.getProfileData(it) } },
                            nwcNodeAlias = viewModel.nwcNodeAlias.collectAsState().value,
                            pubkey = viewModel.keyRepo.getPubkeyHex(),
                            modifier = Modifier.padding(padding)
                        )
                    }
                    is WalletPage.ScanQR -> ScanQRContent(
                        onResult = { scanned ->
                            viewModel.updateSendInput(scanned)
                            viewModel.navigateTo(WalletPage.SendInput)
                        },
                        modifier = Modifier.padding(padding)
                    )
                    is WalletPage.SendInput,
                    is WalletPage.SendAmount,
                    is WalletPage.SendConfirm,
                    is WalletPage.Sending,
                    is WalletPage.SendResult -> {
                        // Home stays visible behind the send bottom sheet.
                        val profileKey = viewModel.profileRefreshKey.collectAsState().value
                        WalletHomeContent(
                            onBack = onBack,
                            tabs = tabs,
                            balanceMsats = balanceMsats,
                            balanceUnit = viewModel.balanceUnit.collectAsState().value,
                            onSend = {},
                            onReceive = { viewModel.navigateTo(WalletPage.ReceiveAmount) },
                            onTransactions = {
                                viewModel.loadTransactions()
                                viewModel.navigateTo(WalletPage.Transactions)
                            },
                            onRefresh = { viewModel.refreshBalance() },
                            onSettings = { viewModel.navigateTo(WalletPage.Settings) },
                            lightningAddress = viewModel.lightningAddress.collectAsState().value,
                            recentTransactions = viewModel.transactions.collectAsState().value,
                            profileLookup = remember(profileKey) { { viewModel.getProfileData(it) } },
                            nwcNodeAlias = viewModel.nwcNodeAlias.collectAsState().value,
                            pubkey = viewModel.keyRepo.getPubkeyHex(),
                            modifier = Modifier.padding(padding)
                        )
                    }
                    is WalletPage.ReceiveAmount,
                    is WalletPage.ReceiveInvoice,
                    is WalletPage.ReceiveSuccess -> {
                        // Home stays visible behind the receive bottom sheet.
                        val profileKey = viewModel.profileRefreshKey.collectAsState().value
                        WalletHomeContent(
                            onBack = onBack,
                            tabs = tabs,
                            balanceMsats = balanceMsats,
                            balanceUnit = viewModel.balanceUnit.collectAsState().value,
                            onSend = { viewModel.navigateTo(WalletPage.SendInput) },
                            onReceive = {},
                            onTransactions = {
                                viewModel.loadTransactions()
                                viewModel.navigateTo(WalletPage.Transactions)
                            },
                            onRefresh = { viewModel.refreshBalance() },
                            onSettings = { viewModel.navigateTo(WalletPage.Settings) },
                            lightningAddress = viewModel.lightningAddress.collectAsState().value,
                            recentTransactions = viewModel.transactions.collectAsState().value,
                            profileLookup = remember(profileKey) { { viewModel.getProfileData(it) } },
                            nwcNodeAlias = viewModel.nwcNodeAlias.collectAsState().value,
                            pubkey = viewModel.keyRepo.getPubkeyHex(),
                            modifier = Modifier.padding(padding)
                        )
                    }
                    is WalletPage.Transactions -> {
                        // Home stays visible behind the transactions bottom sheet.
                        val profileKey = viewModel.profileRefreshKey.collectAsState().value
                        WalletHomeContent(
                            onBack = onBack,
                            tabs = tabs,
                            balanceMsats = balanceMsats,
                            balanceUnit = viewModel.balanceUnit.collectAsState().value,
                            onSend = { viewModel.navigateTo(WalletPage.SendInput) },
                            onReceive = { viewModel.navigateTo(WalletPage.ReceiveAmount) },
                            onTransactions = {},
                            onRefresh = { viewModel.refreshBalance() },
                            onSettings = { viewModel.navigateTo(WalletPage.Settings) },
                            lightningAddress = viewModel.lightningAddress.collectAsState().value,
                            recentTransactions = viewModel.transactions.collectAsState().value,
                            profileLookup = remember(profileKey) { { viewModel.getProfileData(it) } },
                            nwcNodeAlias = viewModel.nwcNodeAlias.collectAsState().value,
                            pubkey = viewModel.keyRepo.getPubkeyHex(),
                            modifier = Modifier.padding(padding)
                        )
                    }
                    is WalletPage.Settings -> WalletSettingsContent(
                        balanceUnit = viewModel.balanceUnit.collectAsState().value,
                        onBalanceUnitChange = { viewModel.setBalanceUnit(it) },
                        lightningAddress = viewModel.lightningAddress.collectAsState().value,
                        onDeleteWallet = { viewModel.navigateTo(WalletPage.DeleteWalletConfirm) },
                        deleteBackupStatus = viewModel.deleteBackupStatus.collectAsState().value,
                        onDeleteNwcRelayBackup = { viewModel.deleteNwcRelayBackup() },
                        onResetDeleteBackupStatus = { viewModel.resetDeleteBackupStatus() },
                        nwcNodeAlias = viewModel.nwcNodeAlias.collectAsState().value,
                        nwcConnectionInfo = viewModel.nwcConnectionInfo.collectAsState().value,
                        nwcSupportedMethods = viewModel.nwcSupportedMethods.collectAsState().value,
                        modifier = Modifier.padding(padding)
                    )
                    is WalletPage.DeleteWalletConfirm -> {
                        val context = LocalContext.current
                        val resources = LocalResources.current
                        DeleteWalletConfirmContent(
                            onDelete = {
                                viewModel.deleteWallet()
                                Toast.makeText(context, resources.getString(R.string.wallet_disconnected), Toast.LENGTH_SHORT).show()
                            },
                            onCancel = { viewModel.navigateBack() },
                            modifier = Modifier.padding(padding)
                        )
                    }
                    else -> {
                        // ModeSelection, NwcSetup: shouldn't appear while connected
                        val profileKey = viewModel.profileRefreshKey.collectAsState().value
                        WalletHomeContent(
                            onBack = onBack,
                            tabs = tabs,
                            balanceMsats = balanceMsats,
                            balanceUnit = viewModel.balanceUnit.collectAsState().value,
                            onSend = { viewModel.navigateTo(WalletPage.SendInput) },
                            onReceive = { viewModel.navigateTo(WalletPage.ReceiveAmount) },
                            onTransactions = {
                                viewModel.loadTransactions()
                                viewModel.navigateTo(WalletPage.Transactions)
                            },
                            onRefresh = { viewModel.refreshBalance() },
                            onSettings = { viewModel.navigateTo(WalletPage.Settings) },
                            lightningAddress = viewModel.lightningAddress.collectAsState().value,
                            recentTransactions = viewModel.transactions.collectAsState().value,
                            profileLookup = remember(profileKey) { { viewModel.getProfileData(it) } },
                            nwcNodeAlias = viewModel.nwcNodeAlias.collectAsState().value,
                            pubkey = viewModel.keyRepo.getPubkeyHex(),
                            modifier = Modifier.padding(padding)
                        )
                    }
                }

                // Transactions full-screen bottom sheet — swipe down to dismiss
                if (currentPage is WalletPage.Transactions) {
                    val txSheetState = rememberBottomSheetState(
                        initialValue = SheetValue.Hidden,
                        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
                    )
                    val txProfileKey = viewModel.profileRefreshKey.collectAsState().value
                    ModalBottomSheet(
                        onDismissRequest = { viewModel.navigateBack() },
                        sheetState = txSheetState,
                        dragHandle = { WalletSheetDragHandle() }
                    ) {
                        TransactionHistoryContent(
                            transactions = viewModel.transactions.collectAsState().value,
                            error = viewModel.transactionsError.collectAsState().value?.asString(),
                            isLoading = viewModel.isLoading.collectAsState().value,
                            isLoadingMore = viewModel.isLoadingMore.collectAsState().value,
                            hasMore = viewModel.hasMoreTransactions.collectAsState().value,
                            onLoadMore = { viewModel.loadMoreTransactions() },
                            profileLookup = { viewModel.getProfileData(it) },
                            profileRefreshKey = txProfileKey,
                            pubkey = viewModel.keyRepo.getPubkeyHex(),
                        )
                    }
                }

                // Send flow full-screen bottom sheet — swipe down to dismiss back to Home.
                // Content swaps internally as the user moves through SendInput →
                // SendAmount → SendConfirm → Sending → SendResult so the sheet
                // itself never closes and reopens mid-flow.
                if (isSendFlow) {
                    val sendSheetState = rememberBottomSheetState(
                        initialValue = SheetValue.Hidden,
                        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
                    )
                    ModalBottomSheet(
                        onDismissRequest = { viewModel.navigateHome() },
                        sheetState = sendSheetState,
                        dragHandle = { WalletSheetDragHandle() }
                    ) {
                        when (val page = currentPage) {
                            is WalletPage.SendInput -> SendInputContent(
                                input = viewModel.sendInput.collectAsState().value,
                                error = viewModel.sendError.collectAsState().value?.asString(),
                                onInputChange = { viewModel.updateSendInput(it) },
                                onNext = { viewModel.processInput() },
                                onScanQR = { viewModel.navigateTo(WalletPage.ScanQR) }
                            )
                            is WalletPage.SendAmount -> {
                                SendAmountContent(
                                    address = page.address,
                                    amount = viewModel.sendAmount.collectAsState().value,
                                    error = viewModel.sendError.collectAsState().value?.asString(),
                                    isLoading = viewModel.isLoading.collectAsState().value,
                                    onDigit = { viewModel.updateSendAmount(it) },
                                    onBackspace = { viewModel.sendAmountBackspace() },
                                    onConfirm = {
                                        val sats = viewModel.sendAmount.value.toLongOrNull() ?: return@SendAmountContent
                                        viewModel.resolveLightningAddress(page.address, sats)
                                    }
                                )
                            }
                            is WalletPage.SendConfirm -> {
                                val feeState by viewModel.feeState.collectAsState()
                                LaunchedEffect(page.invoice) {
                                    viewModel.prepareFee()
                                }
                                SendConfirmContent(
                                    invoice = page.invoice,
                                    amountSats = page.amountSats,
                                    description = page.description,
                                    feeState = feeState,
                                    networkName = "NWC",
                                    onPay = { viewModel.payInvoice(page.invoice) },
                                    onCancel = { viewModel.navigateBack() }
                                )
                            }
                            is WalletPage.Sending -> SendingContent()
                            is WalletPage.SendResult -> SendResultContent(
                                success = page.success,
                                message = page.message.asString(),
                                onDone = { viewModel.navigateHome() }
                            )
                            else -> {}
                        }
                    }
                }

                // Receive flow full-screen bottom sheet — swipe down to dismiss back to Home.
                if (isReceiveFlow) {
                    val receiveSheetState = rememberBottomSheetState(
                        initialValue = SheetValue.Hidden,
                        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
                    )
                    ModalBottomSheet(
                        onDismissRequest = { viewModel.navigateHome() },
                        sheetState = receiveSheetState,
                        dragHandle = { WalletSheetDragHandle() }
                    ) {
                        when (val page = currentPage) {
                            is WalletPage.ReceiveAmount -> ReceiveAmountContent(
                                amount = viewModel.receiveAmount.collectAsState().value,
                                isLoading = viewModel.isLoading.collectAsState().value,
                                lightningAddress = viewModel.lightningAddress.collectAsState().value,
                                onAmountChange = { viewModel.setReceiveAmount(it) },
                                onGenerate = { sats, note, expirySecs -> viewModel.generateInvoice(sats, note, expirySecs) }
                            )
                            is WalletPage.ReceiveInvoice -> ReceiveInvoiceContent(
                                invoice = page.invoice,
                                amountSats = page.amountSats,
                                onDone = { viewModel.navigateHome() }
                            )
                            is WalletPage.ReceiveSuccess -> ReceiveSuccessContent(
                                amountSats = page.amountSats,
                                onDone = { viewModel.navigateHome() }
                            )
                            else -> {}
                        }
                    }
                }
            }
        }
    }
}

// --- Connection UI (not connected / connecting / error) ---

@Composable
private fun WalletConnectionContent(
    walletState: WalletState,
    connectionString: String,
    statusLines: List<String>,
    nwcRestoreState: NwcRestoreState = NwcRestoreState.Idle,
    onConnectionStringChange: (String) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onRestoreFromBackup: () -> Unit = {},
    onDismissRestore: () -> Unit = {},
    onClose: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboardManager = rememberTextClipboard()
    val isConnecting = walletState is WalletState.Connecting
    var showScanner by remember { mutableStateOf(false) }

    // iOS 1:1 layout — top-right Close pill (no app bar), centered NWC
    // logo + title + subtitle, paste/scan card, helper text, full-width
    // Connect button. The Recommended wallets stack is removed: NWC
    // ecosystem links live on a separate discovery surface; this screen
    // is purely "paste your string and connect."
    val accent = SatoriThemeColors.zapColor

    Spacer(Modifier.height(12.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Surface(
            modifier = Modifier.clickable(onClick = onClose),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = CircleShape
        ) {
            Text(
                stringResource(R.string.wallet_close),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }

    Spacer(Modifier.height(8.dp))

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.ic_nwc_logo),
            contentDescription = null,
            modifier = Modifier.height(56.dp)
        )
    }
    Spacer(Modifier.height(16.dp))
    Text(
        stringResource(R.string.wallet_nwc_title),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(R.string.wallet_nwc_paste_prompt),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    )

    if (nwcRestoreState is NwcRestoreState.Searching) {
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.wallet_nwc_restore_searching),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (nwcRestoreState is NwcRestoreState.Found) {
        Spacer(Modifier.height(16.dp))
        val dateStr = remember(nwcRestoreState.createdAt) {
            val fmt = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
            fmt.format(java.util.Date(nwcRestoreState.createdAt * 1000L))
        }
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.CloudDownload,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.wallet_nwc_restore_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.wallet_nwc_restore_body, dateStr),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onRestoreFromBackup,
                    enabled = !isConnecting,
                    modifier = Modifier.fillMaxWidth().wrapContentWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text(
                        stringResource(R.string.wallet_nwc_restore_action),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(24.dp))

    // Paste / Scan card — top half displays the pasted string (or
    // stays empty while the user hasn't pasted anything); bottom row
    // splits a Paste button and a Scan QR button with a vertical
    // divider. Matches iOS 1:1 — no separate text field, no trailing
    // icon, no Recommended-wallets stack.
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .padding(14.dp)
            ) {
                if (connectionString.isBlank()) {
                    Text(
                        "nostr+walletconnect://…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        connectionString,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = !isConnecting) {
                            clipboardManager.readText { pasted ->
                                if (pasted.isNotBlank()
                                    && !NsecPasteGuard.blockIfNsec(connectionString, pasted)
                                ) {
                                    onConnectionStringChange(pasted.trim())
                                }
                            }
                        }
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.ContentPaste,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.wallet_paste),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SatoriThemeColors.zapTextColor
                    )
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = !isConnecting) { showScanner = true }
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.QrCode,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.wallet_scan_qr),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SatoriThemeColors.zapTextColor
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            Icons.Outlined.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp).padding(top = 2.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            stringResource(R.string.wallet_nwc_connection_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Spacer(Modifier.height(8.dp))
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            Icons.Outlined.CloudDownload,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp).padding(top = 2.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            stringResource(R.string.wallet_nwc_backup_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (showScanner) {
        // Dialog overlay matches the iOS "Scan QR" button on the NWC
        // entry sheet — opens the camera in-place, on success closes
        // the dialog and seeds the connection-string field. Stripping
        // `nostr+walletconnect://` is intentionally left to the scan
        // value: many wallet apps QR-encode the full URI, and that's
        // what the connect step expects.
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showScanner = false }
        ) {
            androidx.compose.material3.Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        stringResource(R.string.wallet_scan_qr_code),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(12.dp))
                    io.github.letdown2491.satori.ui.component.QrScanner(
                        onResult = { value ->
                            showScanner = false
                            onConnectionStringChange(value.trim())
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp),
                        promptText = stringResource(R.string.wallet_point_camera)
                    )
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { showScanner = false }) {
                        Text(stringResource(R.string.btn_cancel))
                    }
                }
            }
        }
    }

    if (walletState is WalletState.Error) {
        Spacer(Modifier.height(8.dp))
        Text(
            walletState.message.asString(),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall
        )
    }

    Spacer(Modifier.height(20.dp))

    Button(
        onClick = onConnect,
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentWidth()
            .height(52.dp),
        shape = RoundedCornerShape(12.dp),
        enabled = connectionString.isNotBlank() && !isConnecting
    ) {
        if (isConnecting) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = MaterialTheme.colorScheme.onPrimary,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.wallet_connecting))
        } else {
            Text(stringResource(R.string.wallet_connect))
        }
    }

    // Status-line stream (per-relay connect/relay-status output) is
    // intentionally suppressed on the NWC setup screen — the Connect
    // button's own spinner + "Connecting…" label covers the happy path,
    // and any failure surfaces via WalletState.Error above. Showing
    // verbose connect logs here just looked like noise (especially
    // after a one-tap backup restore).

    if (isConnecting) {
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onDisconnect,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.btn_cancel))
        }
    }

    Spacer(Modifier.height(32.dp))

    if (showScanner) {
        // Reuses the existing QrScanner dialog pattern from the send-
        // payment flow. Successful scan populates the connection
        // string field directly; user can then tap Connect.
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showScanner = false }
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        stringResource(R.string.wallet_scan_qr_code),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(12.dp))
                    io.github.letdown2491.satori.ui.component.QrScanner(
                        onResult = { value ->
                            showScanner = false
                            onConnectionStringChange(value.trim())
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp),
                        promptText = stringResource(R.string.wallet_point_camera)
                    )
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { showScanner = false }) {
                        Text(stringResource(R.string.btn_cancel))
                    }
                }
            }
        }
    }
}

// --- Home screen ---

@Composable
private fun WalletHomeContent(
    onBack: () -> Unit,
    tabs: @Composable () -> Unit,
    balanceMsats: Long,
    modifier: Modifier = Modifier,
    balanceUnit: BalanceUnit = BalanceUnit.BITCOIN,
    onSend: () -> Unit,
    onReceive: () -> Unit,
    onTransactions: () -> Unit,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    lightningAddress: String? = null,
    recentTransactions: List<WalletTransaction> = emptyList(),
    profileLookup: (String) -> io.github.letdown2491.satori.nostr.ProfileData? = { null },
    nwcNodeAlias: String? = null,
    pubkey: String? = null,
) {
    val balanceSats = balanceMsats / 1000
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("satori_settings", android.content.Context.MODE_PRIVATE) }
    // Balance display (sats or hidden): tap the dashboard balance to
    // switch. Per-pubkey storage; migrates the
    // legacy global `balance_hidden` Bool on first read for a given
    // pubkey. iOS port of feat/wallet-balance-toggle (wisp-ios #166).
    var balanceDisplay by remember(pubkey) {
        mutableStateOf(WalletBalanceDisplayMode.read(prefs, pubkey))
    }
    val balanceHidden = balanceDisplay == WalletBalanceDisplayMode.HIDDEN
    val clipboard = remember { context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }
    val accent = SatoriThemeColors.zapColor

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // ── Top bar ─────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Lines the arrow up with the 16dp page edge.
            BackButton(onClick = onBack, modifier = Modifier.offset(x = (-12).dp))
            Box(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Native NWC brand colors — no colorFilter so the
                    // baked-in palette renders.
                    Image(
                        painter = painterResource(R.drawable.ic_nwc_logo),
                        contentDescription = "NWC",
                        modifier = Modifier.height(22.dp)
                    )
                    if (!nwcNodeAlias.isNullOrBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            nwcNodeAlias,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row {
                IconButton(onClick = onRefresh) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_balance),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onSettings) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = stringResource(R.string.drawer_settings),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        tabs()
        Spacer(Modifier.weight(1f))

        // ── Balance ─────────────────────────────────────────────────
        // Tap to switch between sats and hidden.
        // Fixed-height container so the balance occupies the same vertical
        // space regardless of which mode is showing — keeps the lightning-
        // address pill + Send/Receive row anchored at a stable Y across the
        // sats/BTC/⚡/hidden displays. One-line variants center vertically
        // within the reserved height; two-line variants (sats + subtitle,
        // hidden + "tap to reveal") fill it naturally.
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .heightIn(min = 96.dp)
                .clickable {
                    balanceDisplay = balanceDisplay.next()
                    WalletBalanceDisplayMode.write(prefs, pubkey, balanceDisplay)
                }
        ) {
            when (balanceDisplay) {
                WalletBalanceDisplayMode.HIDDEN -> {
                    Text(
                        "* * * * *",
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.wallet_tap_to_reveal),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                WalletBalanceDisplayMode.SATS -> {
                    // BalanceUnit selects between three sat denominations
                    // SATS ("1,234" + "sats" subtitle), BITCOIN ("₿ 0.00001234"
                    // BTC-denominated), LIGHTNING (⚡ + sats inline).
                    // The setting lives in Wallet Settings → Display Unit.
                    when (balanceUnit) {
                        BalanceUnit.SATS -> {
                            Text(
                                "%,d".format(balanceSats),
                                style = MaterialTheme.typography.displayLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.wallet_sats),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BalanceUnit.BITCOIN -> {
                            // Symbol rendered in onSurfaceVariant so the
                            // number stays the prominent reading: matches
                            // the muted "sats" subtitle in the SATS branch.
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "₿",
                                    style = MaterialTheme.typography.displayLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "%,d".format(balanceSats),
                                    style = MaterialTheme.typography.displayLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        BalanceUnit.LIGHTNING -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_bolt),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.height(40.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "%,d".format(balanceSats),
                                    style = MaterialTheme.typography.displayLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── Lightning address pill ─────────────────────────────────
        // NWC URIs may include `lud16=...`, which connectNwcWallet copies
        // into `lightningAddress`.
        if (!lightningAddress.isNullOrBlank()) {
            Spacer(Modifier.height(16.dp))
            Surface(
                modifier = Modifier.clickable {
                    clipboard.setPrimaryClip(ClipData.newPlainText("address", lightningAddress))
                },
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(50)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_bolt),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        lightningAddress,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // ── Send / Receive ─────────────────────────────────────────
        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterHorizontally)
        ) {
            WalletActionButton(
                icon = Icons.Default.ArrowUpward,
                label = stringResource(R.string.wallet_send),
                tint = accent,
                onClick = onSend
            )
            WalletActionButton(
                icon = Icons.Default.ArrowDownward,
                label = stringResource(R.string.wallet_receive),
                tint = accent,
                onClick = onReceive
            )
        }

        Spacer(Modifier.weight(1f))

        // ── Recent transactions inline footer ──────────────────────
        if (recentTransactions.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .pointerInput(onTransactions) {
                        var totalDrag = 0f
                        detectVerticalDragGestures(
                            onDragStart = { totalDrag = 0f },
                            onDragEnd = { totalDrag = 0f },
                            onDragCancel = { totalDrag = 0f }
                        ) { change, delta ->
                            totalDrag += delta
                            if (totalDrag < -40f) {
                                totalDrag = 0f
                                change.consume()
                                onTransactions()
                            }
                        }
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onTransactions)
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.wallet_recent).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.wallet_view_all),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Default.KeyboardArrowUp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                // Match iOS — show recent transactions inline, "View all"
                // expands to the full screen. Row count scales with the
                // device's available height so a compact phone (e.g.
                // ~640dp tall) doesn't crowd out the balance + Send/
                // Receive controls, while bigger displays still get up
                // to 5 rows like iOS.
                val screenHeightDp = windowHeightDp()
                val txCount = when {
                    screenHeightDp >= 800 -> 5
                    screenHeightDp >= 720 -> 4
                    screenHeightDp >= 640 -> 3
                    else -> 2
                }
                recentTransactions.take(txCount).forEach { tx ->
                    TransactionRow(tx, profileLookup, balanceDisplay)
                }
            }
        } else {
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
internal fun WalletActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .background(tint, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = label,
                modifier = Modifier.size(28.dp),
                tint = MaterialTheme.colorScheme.background
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// --- Send input ---

@Composable
private fun SendInputContent(
    input: String,
    error: String?,
    onInputChange: (String) -> Unit,
    onNext: () -> Unit,
    onScanQR: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboardManager = rememberTextClipboard()
    val context = LocalContext.current

    val scope = rememberCoroutineScope()

    // Gallery image picker → decode QR from image
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val value = withContext(Dispatchers.IO) {
                try {
                    QrDecoder.decode(context.contentResolver, uri)
                } catch (e: Exception) {
                    Log.e("WalletScreen", "Failed to decode QR from image", e)
                    null
                }
            }
            if (value != null) {
                // Strip common URI prefixes
                val cleaned = value
                    .removePrefix("lightning:")
                    .removePrefix("LIGHTNING:")
                    .removePrefix("bitcoin:")
                    .removePrefix("BITCOIN:")
                onInputChange(cleaned)
            }
        }
    }

    val accent = SatoriThemeColors.zapColor
    val fieldShape = RoundedCornerShape(12.dp)
    val fieldBg = MaterialTheme.colorScheme.surfaceVariant
    val hint = stringResource(R.string.wallet_lightning_address_invoice)

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(Modifier.height(8.dp))

        Text(
            stringResource(R.string.wallet_send),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(20.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp)
                .background(fieldBg, fieldShape)
                .padding(16.dp)
        ) {
            val entryStyle = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurface
            )
            BasicTextField(
                value = input,
                onValueChange = { new ->
                    if (!io.github.letdown2491.satori.ui.component.NsecPasteGuard.blockIfNsec(input, new)) onInputChange(new)
                },
                textStyle = entryStyle,
                cursorBrush = androidx.compose.ui.graphics.SolidColor(accent),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (input.isEmpty()) {
                        Text(hint, style = entryStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
                    }
                    inner()
                }
            )
        }

        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Spacer(Modifier.height(16.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(fieldBg, fieldShape)
        ) {
            SendInputAction(
                icon = Icons.Default.QrCode,
                label = stringResource(R.string.wallet_scan_qr),
                onClick = onScanQR,
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(modifier = Modifier.height(24.dp))
            SendInputAction(
                icon = Icons.Default.ContentPaste,
                label = stringResource(R.string.wallet_paste),
                onClick = {
                    clipboardManager.readText { new ->
                        if (!io.github.letdown2491.satori.ui.component.NsecPasteGuard.blockIfNsec(input, new)) onInputChange(new)
                    }
                },
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(modifier = Modifier.height(24.dp))
            SendInputAction(
                icon = Icons.Default.Image,
                label = stringResource(R.string.wallet_gallery),
                onClick = { galleryLauncher.launch("image/*") },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onNext,
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentWidth()
                .height(52.dp),
            shape = fieldShape,
            enabled = input.isNotBlank(),
            colors = ButtonDefaults.buttonColors(
                containerColor = accent,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                disabledContainerColor = fieldBg,
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        ) {
            Text(stringResource(R.string.wallet_next), fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SendInputAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TextButton(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.textButtonColors(contentColor = SatoriThemeColors.zapColor)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

// --- QR Scanner ---

@Composable
private fun ScanQRContent(
    onResult: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(16.dp))

        Text(
            stringResource(R.string.wallet_scan_qr_code),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(16.dp))

        io.github.letdown2491.satori.ui.component.QrScanner(
            onResult = { value ->
                val cleaned = value
                    .removePrefix("lightning:")
                    .removePrefix("LIGHTNING:")
                    .removePrefix("bitcoin:")
                    .removePrefix("BITCOIN:")
                onResult(cleaned)
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            promptText = stringResource(R.string.wallet_point_camera),
        )
    }
}

// --- Send amount (for lightning addresses) ---

@Composable
private fun SendAmountContent(
    address: String,
    amount: String,
    error: String?,
    isLoading: Boolean,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(16.dp))

        Text(
            stringResource(R.string.wallet_send_to),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            address,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(24.dp))

        if (isLoading) {
            CircularProgressIndicator()
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.wallet_resolving), style = MaterialTheme.typography.bodyMedium)
        } else {
            SatsNumpad(
                amount = amount,
                onDigit = onDigit,
                onBackspace = onBackspace,
                onConfirm = onConfirm,
                confirmEnabled = amount.isNotEmpty() && (amount.toLongOrNull() ?: 0) > 0
            )
        }

        if (error != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

// --- Send confirm ---

@Composable
private fun SendConfirmContent(
    invoice: String,
    amountSats: Long?,
    description: String?,
    feeState: FeeState,
    networkName: String,
    onPay: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val feeSats = (feeState as? FeeState.Estimated)?.feeSats
    val totalSats = if (amountSats != null && feeSats != null) amountSats + feeSats else amountSats
    val ctx = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(32.dp))

        Text(
            stringResource(R.string.wallet_confirm_payment),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(24.dp))

        if (amountSats != null) {
            Text(
                AmountFormatter.formatFull(amountSats, ctx),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(24.dp))
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                // To
                SummaryRow(
                    label = stringResource(R.string.placeholder_to),
                    value = truncateInvoice(invoice)
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Network
                SummaryRow(
                    label = stringResource(R.string.placeholder_network),
                    value = networkName
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Fees
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.wallet_fees),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    when (feeState) {
                        is FeeState.Loading -> CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                        is FeeState.Estimated -> Text(
                            AmountFormatter.formatFull(feeState.feeSats, ctx),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        else -> Text(
                            "·",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Total spent
                SummaryRow(
                    label = stringResource(R.string.wallet_total_spent),
                    value = if (totalSats != null) AmountFormatter.formatFull(totalSats, ctx) else amountSats?.let { AmountFormatter.formatFull(it, ctx) } ?: "·",
                    bold = true
                )
            }
        }

        if (description != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onPay,
            modifier = Modifier.fillMaxWidth().wrapContentWidth(),
            enabled = feeState !is FeeState.Loading
        ) {
            Icon(painter = painterResource(R.drawable.ic_bolt), contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.wallet_pay))
        }

        Spacer(Modifier.height(8.dp))

        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.btn_cancel))
        }
    }
}

@Composable
private fun SummaryRow(
    label: String,
    value: String,
    bold: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun truncateInvoice(invoice: String): String {
    val lower = invoice.lowercase()
    return if (lower.length > 16) {
        lower.take(8) + "..." + lower.takeLast(6)
    } else {
        lower
    }
}

// --- Sending animation ---

@Composable
private fun SendingContent(modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "sending")
    val scale by infiniteTransition.animateFloat(
        initialValue = 0.8f,
        targetValue = 1.3f,
        animationSpec = infiniteRepeatable(
            animation = tween(600),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alpha"
    )

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_bolt),
            contentDescription = null,
            modifier = Modifier
                .size(64.dp)
                .scale(scale),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = alpha)
        )
        Spacer(Modifier.height(24.dp))
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.wallet_sending_payment),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// --- Send result ---

@Composable
private fun SendResultContent(
    success: Boolean,
    message: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(80.dp)
                .background(
                    if (success) SatoriThemeColors.repostColor else MaterialTheme.colorScheme.error,
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (success) Icons.Default.Check else Icons.Default.Close,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.background
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            message,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp)
        )
        Spacer(Modifier.height(32.dp))
        Button(onClick = onDone) {
            Text(stringResource(R.string.btn_done))
        }
    }
}

// --- Receive amount ---

private enum class InvoiceExpiry(val seconds: Int) {
    ONE_HOUR(3600), ONE_DAY(86400), CUSTOM(0)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReceiveAmountContent(
    amount: String,
    isLoading: Boolean,
    lightningAddress: String?,
    onAmountChange: (String) -> Unit,
    onGenerate: (Long, String, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val satAmount: Long? = amount.toLongOrNull()

    var description by remember { mutableStateOf("") }
    var showAddressQR by remember { mutableStateOf(false) }
    var selectedExpiry by remember { mutableStateOf(InvoiceExpiry.ONE_HOUR) }
    var customHours by remember { mutableStateOf("") }
    val expirySecs = when (selectedExpiry) {
        InvoiceExpiry.ONE_HOUR -> 3600
        InvoiceExpiry.ONE_DAY -> 86400
        InvoiceExpiry.CUSTOM -> (customHours.toIntOrNull() ?: 0) * 3600
    }
    val canCreate = (satAmount ?: 0L) > 0L && !isLoading &&
        (selectedExpiry != InvoiceExpiry.CUSTOM || expirySecs > 0)

    val fieldShape = RoundedCornerShape(12.dp)
    val fieldBg = MaterialTheme.colorScheme.surfaceVariant
    val scrollState = rememberScrollState()
    var invoiceGenerating by remember { mutableStateOf(false) }

    // The shared isLoading flag can flip true from unrelated wallet
    // operations, so track invoice creation locally to avoid showing a
    // spinner just because the sheet opened while isLoading happened to be true.
    LaunchedEffect(isLoading) { if (!isLoading) invoiceGenerating = false }

    // Scroll to the QR card once AnimatedVisibility has expanded and laid out.
    LaunchedEffect(showAddressQR) {
        if (showAddressQR) {
            kotlinx.coroutines.delay(350)
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .verticalScroll(scrollState)
    ) {
        Spacer(Modifier.height(8.dp))

        Text(
            stringResource(R.string.wallet_receive),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(20.dp))

        // AMOUNT field
        Text(
            stringResource(R.string.wallet_receive_amount_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(fieldBg, fieldShape)
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            val amountTextStyle = TextStyle(
                fontSize = 32.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            BasicTextField(
                value = amount,
                onValueChange = { input ->
                    onAmountChange(input.filter { it.isDigit() })
                },
                textStyle = amountTextStyle,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword
                ),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (amount.isEmpty()) {
                            Text(
                                "0",
                                style = amountTextStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                            )
                        }
                        inner()
                    }
                }
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.wallet_sats),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(20.dp))

        // NOTE field
        Text(
            stringResource(R.string.wallet_receive_note_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(fieldBg, fieldShape)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            val noteStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface
            )
            BasicTextField(
                value = description,
                onValueChange = { description = it },
                textStyle = noteStyle,
                singleLine = true,
                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (description.isEmpty()) {
                        Text(
                            stringResource(R.string.wallet_receive_note_placeholder),
                            style = noteStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                        )
                    }
                    inner()
                }
            )
        }

        Spacer(Modifier.height(20.dp))

        // EXPIRES selector
        Text(
            stringResource(R.string.wallet_receive_expires_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                InvoiceExpiry.ONE_HOUR to stringResource(R.string.wallet_receive_expires_1h),
                InvoiceExpiry.ONE_DAY to stringResource(R.string.wallet_receive_expires_24h),
                InvoiceExpiry.CUSTOM to stringResource(R.string.wallet_receive_expires_custom)
            ).forEachIndexed { _, (expiry, label) ->
                val isSelected = selectedExpiry == expiry
                OutlinedButton(
                    onClick = { selectedExpiry = expiry },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isSelected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                        contentColor = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) { Text(label, style = MaterialTheme.typography.labelMedium) }
            }
        }
        if (selectedExpiry == InvoiceExpiry.CUSTOM) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = customHours,
                onValueChange = { customHours = it.filter { c -> c.isDigit() } },
                label = { Text(stringResource(R.string.wallet_receive_expires_hours)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(Modifier.height(24.dp))

        if (invoiceGenerating) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(fieldBg, fieldShape)
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.wallet_creating_invoice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            Button(
                onClick = {
                    val sats = satAmount ?: return@Button
                    invoiceGenerating = true
                    onGenerate(sats, description, expirySecs)
                },
                enabled = canCreate,
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentWidth()
                    .height(52.dp),
                shape = fieldShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                    disabledContainerColor = fieldBg,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Text(
                    stringResource(R.string.wallet_receive_create_invoice),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Lightning address — shown below invoice form as "or receive via" row
        if (!lightningAddress.isNullOrBlank()) {
            Spacer(Modifier.height(24.dp))
            LightningAddressReceiveRow(
                address = lightningAddress,
                onShowQR = { showAddressQR = !showAddressQR }
            )
            AnimatedVisibility(visible = showAddressQR) {
                val clipboardManager = rememberTextClipboard()
                val qrBitmap = remember(lightningAddress) {
                    val writer = QRCodeWriter()
                    val matrix = writer.encode(lightningAddress, BarcodeFormat.QR_CODE, 512, 512)
                    val bmp = createBitmap(matrix.width, matrix.height, Bitmap.Config.RGB_565)
                    for (x in 0 until matrix.width) {
                        for (y in 0 until matrix.height) {
                            bmp[x, y] = if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                        }
                    }
                    bmp
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(20.dp)
                ) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.cd_invoice_qr_code),
                        modifier = Modifier
                            .size(240.dp)
                            .background(Color.White, RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            lightningAddress,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { clipboardManager.setText(AnnotatedString(lightningAddress)) }) {
                            Icon(
                                Icons.Default.ContentCopy,
                                contentDescription = stringResource(R.string.wallet_copy_address),
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

// Lightning address displayed below the invoice form
@Composable
private fun LightningAddressReceiveRow(
    address: String,
    onShowQR: () -> Unit
) {
    val clipboardManager = rememberTextClipboard()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HorizontalDivider(modifier = Modifier.weight(1f))
            Text(
                stringResource(R.string.wallet_receive_via_address),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
            HorizontalDivider(modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(12.dp)
                )
                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
        ) {
            Icon(
                Icons.Outlined.Bolt,
                contentDescription = null,
                tint = SatoriThemeColors.zapColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                address,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onShowQR) {
                Icon(
                    Icons.Default.QrCode,
                    contentDescription = stringResource(R.string.wallet_receive_address_tab),
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { clipboardManager.setText(AnnotatedString(address)) }) {
                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = stringResource(R.string.cd_copy_invoice),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// --- Receive invoice (QR code) ---

@Composable
private fun ReceiveInvoiceContent(
    invoice: String,
    amountSats: Long,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboardManager = rememberTextClipboard()
    val ctx = LocalContext.current

    val qrBitmap = remember(invoice) {
        val writer = QRCodeWriter()
        val data = "lightning:$invoice"
        val matrix = writer.encode(data, BarcodeFormat.QR_CODE, 512, 512)
        val bitmap = createBitmap(matrix.width, matrix.height, Bitmap.Config.RGB_565)
        for (x in 0 until matrix.width) {
            for (y in 0 until matrix.height) {
                bitmap[x, y] = if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }
        }
        bitmap
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(16.dp))

        Text(
            AmountFormatter.formatFull(amountSats, ctx),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(24.dp))

        Image(
            bitmap = qrBitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.cd_invoice_qr_code),
            modifier = Modifier
                .size(280.dp)
                .background(Color.White, RoundedCornerShape(12.dp))
                .padding(12.dp)
        )

        Spacer(Modifier.height(20.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    invoice,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    clipboardManager.setText(AnnotatedString(invoice))
                }, colors = IconButtonDefaults.iconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.cd_copy_invoice),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        FilledTonalButton(onClick = onDone) {
            Text(stringResource(R.string.btn_done))
        }

        Spacer(Modifier.height(32.dp))
    }
}

// --- Receive Success ---

@Composable
private fun ReceiveSuccessContent(
    amountSats: Long,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val ctx = LocalContext.current

    // Animation progress: 0 → 1 over ~1.6s
    val animProgress = remember { Animatable(0f) }
    // Checkmark fade-in after rings finish
    val checkAlpha = remember { Animatable(0f) }
    // Text + button fade-in
    val contentAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        // Phase 1: Rings radiate out (0 → 1)
        animProgress.animateTo(1f, tween(1600, easing = LinearEasing))
        // Phase 2: Checkmark fades in
        checkAlpha.animateTo(1f, tween(400, easing = FastOutSlowInEasing))
        // Phase 3: Text and button
        contentAlpha.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Ring animation + checkmark occupy the same centered space
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(200.dp)
        ) {
            // Concentric rings radiating outward
            Canvas(modifier = Modifier.size(200.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val maxRadius = size.width / 2f

                // 4 rings, staggered in time like the satori logo layers
                val ringCount = 4
                for (i in 0 until ringCount) {
                    // Each ring starts at a staggered offset
                    val stagger = i * 0.15f
                    val ringProgress = ((animProgress.value - stagger) / (1f - stagger))
                        .coerceIn(0f, 1f)

                    if (ringProgress <= 0f) continue

                    // Ring expands from core (10%) to full radius
                    val radius = maxRadius * (0.1f + ringProgress * 0.9f)

                    // Fade: appear, peak, then fade out
                    val alpha = if (ringProgress < 0.3f) {
                        ringProgress / 0.3f  // fade in
                    } else {
                        1f - ((ringProgress - 0.3f) / 0.7f)  // fade out
                    }.coerceIn(0f, 1f)

                    // Outer rings are thinner and more transparent
                    val baseAlpha = 1f - (i * 0.2f)
                    val strokeWidth = (4f - i * 0.6f).coerceAtLeast(1.5f)

                    drawCircle(
                        color = primary.copy(alpha = alpha * baseAlpha * 0.8f),
                        radius = radius,
                        center = androidx.compose.ui.geometry.Offset(cx, cy),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                            width = strokeWidth * density
                        )
                    )
                }

                // Glowing core dot that shrinks as rings expand
                val coreAlpha = (1f - animProgress.value).coerceIn(0f, 1f)
                if (coreAlpha > 0f) {
                    // Outer glow
                    drawCircle(
                        color = primary.copy(alpha = coreAlpha * 0.3f),
                        radius = 24f,
                        center = androidx.compose.ui.geometry.Offset(cx, cy)
                    )
                    // Bright core
                    drawCircle(
                        color = primary.copy(alpha = coreAlpha),
                        radius = 10f,
                        center = androidx.compose.ui.geometry.Offset(cx, cy)
                    )
                    // Hot center
                    drawCircle(
                        color = androidx.compose.ui.graphics.Color.White.copy(alpha = coreAlpha),
                        radius = 4f,
                        center = androidx.compose.ui.geometry.Offset(cx, cy)
                    )
                }
            }

            // Checkmark circle fades in at the same center position
            if (checkAlpha.value > 0f) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier
                        .size(64.dp)
                        .background(
                            primary.copy(alpha = checkAlpha.value * 0.15f),
                            CircleShape
                        )
                        .padding(12.dp),
                    tint = primary.copy(alpha = checkAlpha.value)
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        Text(
            stringResource(R.string.wallet_payment_received),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha.value)
        )

        Spacer(Modifier.height(8.dp))

        Text(
            AmountFormatter.formatFull(amountSats, ctx),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha.value)
        )

        Spacer(Modifier.height(32.dp))

        if (contentAlpha.value > 0.5f) {
            Button(onClick = onDone) {
                Text(stringResource(R.string.btn_done))
            }
        }
    }
}

// --- Transaction History ---

@Composable
@Suppress("UNUSED_PARAMETER")
private fun TransactionHistoryContent(
    transactions: List<WalletTransaction>,
    error: String?,
    isLoading: Boolean,
    modifier: Modifier = Modifier,
    isLoadingMore: Boolean = false,
    hasMore: Boolean = false,
    onLoadMore: () -> Unit = {},
    profileLookup: (String) -> io.github.letdown2491.satori.nostr.ProfileData?,
    profileRefreshKey: Int = 0,
    pubkey: String? = null,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("satori_settings", android.content.Context.MODE_PRIVATE) }
    // Mirror the dashboard's display mode on tx rows so a
    // HIDDEN state masks both the dashboard balance AND every per-row
    // amount + fee. iOS port keeps these in lockstep via the same
    // per-pubkey storage key (`walletBalanceDisplay_<pubkey>`).
    val displayMode = remember(pubkey) { WalletBalanceDisplayMode.read(prefs, pubkey) }
    Column(
        modifier = modifier.fillMaxSize()
    ) {
        Text(
            stringResource(R.string.wallet_transactions),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
        )

        when {
            isLoading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
            error != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (error.contains("NOT_IMPLEMENTED", ignoreCase = true) ||
                            error.contains("not supported", ignoreCase = true))
                            stringResource(R.string.wallet_not_supported)
                        else error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
            transactions.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        stringResource(R.string.wallet_no_transactions),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            else -> {
                LazyColumn {
                    // Key by paymentHash + direction so a self-send's two legs
                    // (same hash, opposite type) keep distinct identities and
                    // both render. The list is deduped by (paymentHash, type)
                    // upstream, so these keys are unique.
                    items(transactions, key = { "${it.paymentHash}|${it.type}" }) { tx ->
                        TransactionRow(tx, profileLookup, displayMode, expandable = true)
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                    }
                    if (hasMore) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isLoadingMore) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(24.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    TextButton(onClick = onLoadMore) {
                                        Text(stringResource(R.string.wallet_load_more))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransactionRow(
    tx: WalletTransaction,
    profileLookup: (String) -> io.github.letdown2491.satori.nostr.ProfileData?,
    displayMode: WalletBalanceDisplayMode = WalletBalanceDisplayMode.SATS,
    expandable: Boolean = false
) {
    val isIncoming = tx.type == "incoming"
    val amountSats = tx.amountMsats / 1000
    val profile = tx.counterpartyPubkey?.let { profileLookup(it) }
    val ctx = LocalContext.current
    val clipboardManager = rememberTextClipboard()
    val isHidden = displayMode == WalletBalanceDisplayMode.HIDDEN
    var expanded by remember { mutableStateOf(false) }

  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (expandable) Modifier.clickable { expanded = !expanded } else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Avatar or direction icon
        if (profile?.picture != null) {
            AsyncImage(
                model = profile.picture,
                contentDescription = profile.displayString,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isIncoming) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                    contentDescription = if (isIncoming) stringResource(R.string.wallet_received) else stringResource(R.string.wallet_sent),
                    tint = if (isIncoming) SatoriThemeColors.repostColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        // Name/description + time
        Column(modifier = Modifier.weight(1f)) {
            val displayLabel = if (profile != null) {
                profile.displayString
            } else {
                // Try to get a meaningful description; skip raw zap request JSON
                val desc = tx.description?.takeIf {
                    it.isNotBlank() && it != "null" && !it.trimStart().startsWith("{")
                }
                desc
                    ?: if (isIncoming) stringResource(R.string.wallet_received) else stringResource(R.string.wallet_sent)
            }
            Text(
                displayLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                // A failed payment needs its own label: without one it
                // reads as an ordinary completed row, i.e. as sats spent.
                val statusLabel = when (tx.status) {
                    TransactionStatus.PENDING -> stringResource(R.string.wallet_tx_pending)
                    TransactionStatus.FAILED -> stringResource(R.string.wallet_tx_failed)
                    TransactionStatus.COMPLETED -> null
                }
                if (statusLabel != null) {
                    Text(
                        statusLabel,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = if (tx.failed) MaterialTheme.colorScheme.error
                        else SatoriThemeColors.zapTextColor
                    )
                    Text(
                        " · ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    relativeAge(tx.settledAt ?: tx.createdAt, appLocale()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Amount + fee. In HIDDEN mode every number is masked so a
        // "show my wallet without showing the numbers" screenshot
        // works.
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val sign = if (isIncoming) "+" else "-"
                // The sign and arrow show the direction. Red is only for errors.
                val signColor = MaterialTheme.colorScheme.onSurface
                when {
                    isHidden -> Text(
                        "$sign* * *",
                        style = MaterialTheme.typography.titleMedium,
                        color = signColor
                    )
                    else -> {
                        Text(
                            "$sign%,d".format(amountSats),
                            style = MaterialTheme.typography.titleMedium,
                            color = signColor
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.wallet_sats),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (!isIncoming && tx.feeMsats > 0) {
                val feeSats = tx.feeMsats / 1000
                val feeText = when {
                    isHidden -> stringResource(R.string.wallet_fee, 0).replace("0", "***")
                    else -> stringResource(R.string.wallet_fee, feeSats)
                }
                Text(
                    feeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (expandable) {
            Spacer(Modifier.width(4.dp))
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }

    if (expandable) {
        AnimatedVisibility(visible = expanded) {
            TransactionDetailPanel(
                tx = tx,
                onCopy = { clipboardManager.setText(AnnotatedString(it)) }
            )
        }
    }
  }
}

@Composable
private fun TransactionDetailPanel(
    tx: WalletTransaction,
    onCopy: (String) -> Unit
) {
    val sats = tx.amountMsats / 1000
    val feeSats = tx.feeMsats / 1000
    val locale = appLocale()
    val fullDate = remember(tx.settledAt, tx.createdAt, locale) {
        fullDate(tx.settledAt ?: tx.createdAt, locale, withTime = true)
    }
    val note = tx.description?.takeIf {
        it.isNotBlank() && it != "null" && !it.trimStart().startsWith("{")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .background(
                MaterialTheme.colorScheme.surfaceVariant,
                RoundedCornerShape(12.dp)
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TxDetailRow(
            stringResource(R.string.tab_status),
            when (tx.status) {
                TransactionStatus.PENDING -> stringResource(R.string.wallet_tx_pending)
                TransactionStatus.COMPLETED -> stringResource(R.string.wallet_tx_completed)
                TransactionStatus.FAILED -> stringResource(R.string.wallet_tx_failed_not_sent)
            }
        )
        TxDetailRow(stringResource(R.string.wallet_tx_type), "Lightning")
        TxDetailRow(stringResource(R.string.wallet_tx_amount), stringResource(R.string.sats_amount, "%,d".format(sats)))
        if (tx.feeMsats > 0) TxDetailRow(stringResource(R.string.wallet_tx_fee), stringResource(R.string.sats_amount, "%,d".format(feeSats)))
        TxDetailRow(stringResource(R.string.wallet_tx_date), fullDate)
        if (note != null) TxDetailRow(stringResource(R.string.wallet_tx_note), note)
        TxDetailRow(stringResource(R.string.wallet_tx_hash), tx.paymentHash, mono = true, onCopy = { onCopy(tx.paymentHash) })
    }
}

@Composable
private fun TxDetailRow(
    label: String,
    value: String,
    mono: Boolean = false,
    onCopy: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(110.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (mono) FontFamily.Monospace else null,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (onCopy != null) {
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.Default.ContentCopy,
                contentDescription = stringResource(R.string.action_copy),
                tint = SatoriThemeColors.zapColor,
                modifier = Modifier
                    .size(18.dp)
                    .clickable(onClick = onCopy)
            )
        }
    }
}

// --- Wallet Mode Selection ---

@Composable
internal fun WalletModeSelectionContent(
    onSelectNwc: () -> Unit,
    /** Null where Scruple isn't offered, or has its own tab. */
    onSelectScruple: (() -> Unit)?
) {
    val accent = SatoriThemeColors.zapColor

    // Use a Column with weighted spacers so logo+copy sit upper-middle
    // and the NWC row is bottom-anchored; mirrors the iOS layout.
    Column(modifier = Modifier.fillMaxSize()) {
        Spacer(Modifier.weight(1f))

        // Logo + title + subtitle
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(52.dp)
                    .background(accent, CircleShape)
            ) {
                Icon(
                    Icons.Outlined.Bolt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(32.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.wallet_connect_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(if (onSelectScruple != null) R.string.wallet_connect_either else R.string.wallet_connect_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }

        Spacer(Modifier.weight(2f))

        WalletModeRow(
            leadingIcon = {
                Image(
                    painter = painterResource(R.drawable.ic_nwc_logo),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = stringResource(R.string.wallet_nwc_title),
            subtitle = stringResource(R.string.wallet_nwc_subtitle),
            onClick = onSelectNwc
        )
        if (onSelectScruple != null) {
            Spacer(Modifier.height(10.dp))
            WalletModeRow(
                leadingIcon = {
                    Icon(
                        painterResource(R.drawable.ic_pt_scruple), contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(28.dp)
                    )
                },
                title = stringResource(R.string.scruple_ecash),
                subtitle = stringResource(R.string.scruple_picker_subtitle),
                onClick = onSelectScruple
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun WalletModeRow(
    leadingIcon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    highlighted: Boolean = false
) {
    val accent = SatoriThemeColors.zapColor
    val shape = RoundedCornerShape(12.dp)
    val containerColor = MaterialTheme.colorScheme.surfaceVariant
    val titleColor = MaterialTheme.colorScheme.onSurface
    val subtitleColor = MaterialTheme.colorScheme.onSurfaceVariant
    val arrowColor = if (highlighted) accent else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = containerColor,
        shape = shape
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(36.dp)
            ) { leadingIcon() }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = arrowColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

// --- Wallet Settings ---

@Composable
private fun WalletSettingsContent(
    modifier: Modifier = Modifier,
    balanceUnit: BalanceUnit = BalanceUnit.BITCOIN,
    onBalanceUnitChange: (BalanceUnit) -> Unit = {},
    lightningAddress: String?,
    onDeleteWallet: () -> Unit,
    deleteBackupStatus: DeleteBackupStatus = DeleteBackupStatus.Idle,
    onDeleteNwcRelayBackup: () -> Unit = {},
    onResetDeleteBackupStatus: () -> Unit = {},
    nwcNodeAlias: String? = null,
    nwcConnectionInfo: io.github.letdown2491.satori.repo.NwcRepository.ConnectionInfo? = null,
    nwcSupportedMethods: List<String> = emptyList(),
) {
    val clipboardManager = rememberTextClipboard()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(Modifier.height(16.dp))

        Text(
            stringResource(R.string.drawer_settings),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        // ── Wallet Info expandable ─────────────────
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.wallet_connection),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(12.dp))
        WalletInfoCard(
            nwcNodeAlias = nwcNodeAlias,
            nwcConnectionInfo = nwcConnectionInfo,
            nwcSupportedMethods = nwcSupportedMethods,
            lightningAddress = lightningAddress,
            onCopy = { value ->
                clipboardManager.setText(AnnotatedString(value))
            }
        )

        // Display section
        Spacer(Modifier.height(24.dp))

        Text(
            stringResource(R.string.wallet_display),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(12.dp))

        Text(
            stringResource(R.string.wallet_balance_unit),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
        val units = listOf(BalanceUnit.SATS, BalanceUnit.BITCOIN, BalanceUnit.LIGHTNING)
        units.forEach { unit ->
            val selected = balanceUnit == unit
            val tint = if (selected) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant
            OutlinedButton(
                onClick = { onBalanceUnitChange(unit) },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (selected)
                        MaterialTheme.colorScheme.surfaceVariant
                    else MaterialTheme.colorScheme.surface
                )
            ) {
                when (unit) {
                    BalanceUnit.BITCOIN -> Text(
                        "\u20BF 1,000",
                        color = tint,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1
                    )
                    BalanceUnit.LIGHTNING -> {
                        Icon(
                            painter = painterResource(R.drawable.ic_bolt),
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.height(14.dp)
                        )
                        Spacer(Modifier.width(2.dp))
                        Text("1,000", color = tint, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                    BalanceUnit.SATS -> Text(
                        stringResource(R.string.amount_sats_format, "%,d".format(1000)),
                        color = tint,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1
                    )
                }
            }
        }
        }

        // Disclaimer
        Spacer(Modifier.height(24.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Text(
                stringResource(R.string.wallet_disclaimer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
        }

        Spacer(Modifier.height(32.dp))

        Text(
            stringResource(R.string.wallet_disconnect_section),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, bottom = 6.dp)
        )
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onDeleteWallet),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.SwapHoriz,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.wallet_switch_wallet),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.wallet_switch_wallet_caption),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        // Delete the saved NWC connection backup from relays. Scoped to the
        // nwc-wallet-backup d-tag and nothing else.
        Spacer(Modifier.height(16.dp))
        DeleteRelayBackupControl(
            label = stringResource(R.string.wallet_delete_backup_label),
            deleteBackupStatus = deleteBackupStatus,
            onDelete = onDeleteNwcRelayBackup,
            onResetStatus = onResetDeleteBackupStatus
        )

        // Footer
        Spacer(Modifier.height(32.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(R.drawable.ic_nwc_logo),
                contentDescription = "NWC",
                modifier = Modifier.height(18.dp),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(
                    MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.wallet_nwc_title),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(32.dp))
    }
}

/**
 * Outlined button that deletes the user's wallet backup from Nostr relays
 * (scoped to one d-tag by the caller's [onDelete]), with a confirm
 * dialog and InProgress/Success/Error feedback via [deleteBackupStatus].
 */
@Composable
private fun DeleteRelayBackupControl(
    label: String,
    deleteBackupStatus: DeleteBackupStatus,
    onDelete: () -> Unit,
    onResetStatus: () -> Unit,
) {
    var showConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val resources = LocalResources.current
    // Toast the outcome prominently, then clear status so re-entering the
    // screen doesn't re-fire a stale toast.
    LaunchedEffect(deleteBackupStatus) {
        when (deleteBackupStatus) {
            is DeleteBackupStatus.Success -> {
                Toast.makeText(context, resources.getString(R.string.wallet_backup_deleted), Toast.LENGTH_SHORT).show()
                onResetStatus()
            }
            is DeleteBackupStatus.Error -> {
                Toast.makeText(context, deleteBackupStatus.message.asString(context), Toast.LENGTH_LONG).show()
                onResetStatus()
            }
            else -> {}
        }
    }
    OutlinedButton(
        onClick = { showConfirm = true },
        enabled = deleteBackupStatus !is DeleteBackupStatus.InProgress,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            if (deleteBackupStatus is DeleteBackupStatus.InProgress) stringResource(R.string.wallet_deleting)
            else label
        )
    }
    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text(stringResource(R.string.wallet_delete_backup_title)) },
            text = {
                Text(stringResource(R.string.wallet_delete_backup_body))
            },
            confirmButton = {
                TextButton(onClick = {
                    showConfirm = false
                    onDelete()
                }) { Text(stringResource(R.string.btn_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text(stringResource(R.string.btn_cancel)) }
            }
        )
    }
}

// --- Lightning Address Setup ---

// --- Lightning Address QR ---

// --- Delete Wallet Confirmation ---

@Composable
private fun DeleteWalletConfirmContent(
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(32.dp))

        // Same red as the entry-point card in wallet settings.
        val confirmAccent = MaterialTheme.colorScheme.error
        Icon(
            Icons.Default.Close,
            contentDescription = null,
            modifier = Modifier
                .size(64.dp)
                .background(confirmAccent.copy(alpha = 0.1f), CircleShape)
                .padding(16.dp),
            tint = confirmAccent
        )

        Spacer(Modifier.height(24.dp))

        Text(
            stringResource(R.string.wallet_disconnect_nwc),
            style = MaterialTheme.typography.headlineMedium,
            color = confirmAccent
        )

        Spacer(Modifier.height(16.dp))

        Text(
            stringResource(R.string.wallet_disconnect_nwc_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onDelete,
            modifier = Modifier.fillMaxWidth().wrapContentWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = confirmAccent,
                contentColor = MaterialTheme.colorScheme.onError
            )
        ) {
            Text(stringResource(R.string.btn_disconnect))
        }

        Spacer(Modifier.height(12.dp))

        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.btn_cancel))
        }

        Spacer(Modifier.height(32.dp))
    }
}

// --- Backup to Relay ---

// --- Restore from Relay ---

@OptIn(ExperimentalLayoutApi::class)

/**
 * Expandable card surfacing the active wallet's metadata. Collapsed
 * shows just the brand mark (+ alias on NWC); tap expands to reveal
 * the per-mode detail rows.
 */
@Composable
private fun WalletInfoCard(
    nwcNodeAlias: String?,
    nwcConnectionInfo: io.github.letdown2491.satori.repo.NwcRepository.ConnectionInfo?,
    nwcSupportedMethods: List<String>,
    lightningAddress: String?,
    onCopy: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // NWC: native brand colors (no tint).
                Image(
                    painter = painterResource(R.drawable.ic_nwc_logo),
                    contentDescription = "NWC",
                    modifier = Modifier.height(22.dp)
                )
                if (!nwcNodeAlias.isNullOrBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        nwcNodeAlias,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = stringResource(if (expanded) R.string.cd_collapse else R.string.cd_expand),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 16.dp)) {
                    nwcConnectionInfo?.let { info ->
                        WalletInfoRow(stringResource(R.string.wallet_service_pubkey), truncateMiddle(info.servicePubkeyHex),
                            onCopy = { onCopy(info.servicePubkeyHex) })
                        WalletInfoRow(stringResource(R.string.wallet_client_pubkey), truncateMiddle(info.clientPubkeyHex),
                            onCopy = { onCopy(info.clientPubkeyHex) })
                        WalletInfoRow(stringResource(R.string.tab_relay), info.relayUrl,
                            onCopy = { onCopy(info.relayUrl) })
                        WalletInfoRow(stringResource(R.string.wallet_encryption), info.encryption)
                    }
                    if (!lightningAddress.isNullOrBlank()) {
                        WalletInfoRow(stringResource(R.string.placeholder_lightning_address), lightningAddress,
                            onCopy = { onCopy(lightningAddress) })
                    }
                    if (nwcSupportedMethods.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.wallet_supported_methods),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        FlowMethodChips(nwcSupportedMethods)
                    }
                }
            }
        }
    }
}

@Composable
private fun WalletInfoRow(
    label: String,
    value: String,
    onCopy: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Fixed-width label column so values across rows align to the
        // same x-coordinate regardless of label length, and the value
        // text always has a stable container to ellipsize within.
        // Without this, "Lightning address" pushes its value column 30dp
        // to the right of "Relay" — the iOS settings panel uses the
        // same column-aligned layout.
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .widthIn(min = 110.dp)
                .padding(end = 12.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
        if (onCopy != null) {
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = onCopy,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = stringResource(R.string.btn_copy),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FlowMethodChips(methods: List<String>) {
    // Simple wrapping row using Compose's FlowRow.
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        methods.forEach { method ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Text(
                    method,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

private fun truncateMiddle(value: String, head: Int = 8, tail: Int = 8): String {
    if (value.length <= head + tail + 1) return value
    return "${value.take(head)}…${value.takeLast(tail)}"
}

