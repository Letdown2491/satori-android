package io.github.letdown2491.satori.ui.component

import io.github.letdown2491.satori.ui.util.rememberTextClipboard
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.NipA3
import io.github.letdown2491.satori.nostr.NipScruple
import io.github.letdown2491.satori.nostr.ProfileData
import io.github.letdown2491.satori.repo.InterfacePreferences
import io.github.letdown2491.satori.repo.ScrupleException
import io.github.letdown2491.satori.repo.ScrupleProblem
import io.github.letdown2491.satori.repo.ScrupleRepository
import io.github.letdown2491.satori.repo.ScrupleState
import io.github.letdown2491.satori.repo.WalletProvider
import io.github.letdown2491.satori.repo.ZapPreferences
import io.github.letdown2491.satori.repo.ZapPreset
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors
import io.github.letdown2491.satori.ui.util.asString
import io.github.letdown2491.satori.ui.util.shortAmount
import io.github.letdown2491.satori.ui.util.text
import io.github.letdown2491.satori.ui.util.xsl
import io.github.letdown2491.satori.viewmodel.ScrupleZapper
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Lets a zap sheet offer Scruple. Null where there's no wallet to pay from, such as in previews. */
val LocalScrupleZapper = staticCompositionLocalOf<ScrupleZapper?> { null }

/** The Lightning wallet, for showing its balance in a zap sheet. */
val LocalLightningWallet = staticCompositionLocalOf<WalletProvider?> { null }

private enum class ZapMethod { LIGHTNING, SCRUPLE, OTHER }

/**
 * The zap sheet: Lightning, Scruple eCash and the recipient's other payment addresses, each in its
 * own tab. Only what the recipient takes is shown, so with a single way to pay there are no tabs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZapDialog(
    isWalletConnected: Boolean,
    onDismiss: () -> Unit,
    onZap: (amountMsats: Long, message: String, isAnonymous: Boolean, isPrivate: Boolean) -> Unit,
    /** Opens Wallet on the Scruple tab, or on the Lightning one. */
    onGoToWallet: (scruple: Boolean) -> Unit,
    /** The account's own presets, from the same instance the rest of the app uses. */
    zapPrefsRepo: ZapPreferences,
    canPrivateZap: Boolean = false,
    /**
     * Only allow private zaps. Used for a private reply, whose ID must never reach public relays.
     */
    forcePrivate: Boolean = false,
    /** Start with this amount, such as a preset picked in a chat's menu. */
    initialSatsHint: Int? = null,
    recipientPubkey: String? = null,
    profileLookup: (String) -> ProfileData? = { null },
    /** False when the recipient's profile has no lightning address. */
    recipientHasLud16: Boolean = true,
    fetchPaymentTargets: (suspend (String) -> List<NipA3.PaymentTarget>)? = null,
    /** What a Scruple zap would be for. Null where only Lightning works, such as zap polls. */
    scrupleTarget: NipScruple.Target? = null,
    /** Called when a Scruple zap is on its way. The sheet closes by itself. */
    onScrupleZap: (grains: Long) -> Unit = {}
) {
    val walletOff = LocalWalletOff.current
    val zapper = LocalScrupleZapper.current.takeIf { !walletOff && !forcePrivate && scrupleTarget != null && it?.isAllowed(scrupleTarget) == true }
    val scrupleWallet = zapper?.wallet?.collectAsState()?.value ?: ScrupleState()

    var paymentTargets by remember { mutableStateOf<List<NipA3.PaymentTarget>>(emptyList()) }
    var scrupleConfig by remember { mutableStateOf<NipScruple.Config?>(null) }
    var isLooking by remember { mutableStateOf(recipientPubkey != null) }
    LaunchedEffect(recipientPubkey) {
        val pubkey = recipientPubkey ?: return@LaunchedEffect
        coroutineScope {
            launch { paymentTargets = fetchPaymentTargets?.invoke(pubkey).orEmpty() }
            launch { scrupleConfig = zapper?.configOf(pubkey) }
        }
        isLooking = false
    }

    val methods = buildList {
        if (recipientHasLud16 && !walletOff) add(ZapMethod.LIGHTNING)
        if (scrupleConfig != null) add(ZapMethod.SCRUPLE)
        if (paymentTargets.isNotEmpty()) add(ZapMethod.OTHER)
    }
    var chosen by remember { mutableStateOf<ZapMethod?>(null) }
    val method = chosen?.takeIf { it in methods }
        // Prefer one that works right away.
        ?: methods.firstOrNull { it == ZapMethod.LIGHTNING && isWalletConnected }
        ?: methods.firstOrNull { it == ZapMethod.SCRUPLE && scrupleWallet.canZap }
        // Picking before everything is found could change the sheet under the user's finger.
        ?: methods.firstOrNull().takeIf { !isLooking }
    var openTarget by remember { mutableStateOf<NipA3.PaymentTarget?>(null) }

    val profile = recipientPubkey?.let(profileLookup)
    val name = profile?.displayString ?: stringResource(R.string.zap_someone)

    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    fun closeSheet(then: () -> Unit = {}) {
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss(); then() }
    }

    // Kept here so that switching tabs doesn't lose what was typed.
    val context = LocalContext.current
    val quickZap = remember { InterfacePreferences(context) }
    val sats = remember {
        val start = initialSatsHint?.toLong()?.coerceAtLeast(1)
            ?: quickZap.getQuickZapAmountSats().toLong().takeIf { it > 0 }
            ?: zapPrefsRepo.getPresets().minOfOrNull { it.amountSats } ?: 21L
        AmountInput(start)
    }
    val grains = rememberSaveable(saver = AmountInput.Saver) { AmountInput(10_000L) }
    var message by remember { mutableStateOf(if (initialSatsHint == null) quickZap.getQuickZapMessage() else "") }
    var privacy by remember(forcePrivate) { mutableStateOf(if (forcePrivate) ZapPrivacy.PRIVATE else ZapPrivacy.PUBLIC) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            val target = openTarget
            if (target != null) {
                BackHandler { openTarget = null }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BackButton(onClick = { openTarget = null }, modifier = Modifier.offset(x = (-12).dp))
                    Text(
                        stringResource(R.string.zap_pay_with, name, paymentTargetName(target)),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                PaymentTargetDetails(target)
                return@Column
            }

            ZapHeader(
                title = stringResource(if (method == ZapMethod.OTHER) R.string.zap_pay_name else R.string.zap_name, name),
                subtitle = when (method) {
                    ZapMethod.LIGHTNING -> profile?.lud16
                    ZapMethod.SCRUPLE -> stringResource(R.string.scruple_ecash)
                    ZapMethod.OTHER -> pluralStringResource(R.plurals.zap_ways_to_pay, paymentTargets.size, paymentTargets.size)
                    null -> null
                },
                picture = profile?.picture,
                address = profile?.lud16.takeIf { method == ZapMethod.LIGHTNING },
                onClose = { closeSheet() }
            )
            if (methods.size > 1 && method != null) {
                Spacer(Modifier.height(16.dp))
                SegmentedTabs(
                    tabs = methods.map { it.tab() }, selected = methods.indexOf(method),
                    onSelect = { chosen = methods[it] }
                )
            }
            Spacer(Modifier.height(20.dp))
            when (method) {
                ZapMethod.LIGHTNING ->
                    if (!isWalletConnected) {
                        NeedsWallet(
                            icon = painterResource(R.drawable.ic_bolt),
                            title = stringResource(R.string.zap_wallet_not_connected),
                            body = stringResource(R.string.zap_connect_wallet),
                            button = stringResource(R.string.btn_go_to_wallet),
                            onClick = { closeSheet { onGoToWallet(false) } }
                        )
                    } else {
                        LightningZap(sats, message, { message = it }, privacy, { privacy = it }, zapPrefsRepo, quickZap, canPrivateZap, forcePrivate, { closeSheet { onGoToWallet(false) } }) { amount ->
                            onZap(amount * 1000, message.trim(), privacy == ZapPrivacy.ANONYMOUS, privacy == ZapPrivacy.PRIVATE)
                        }
                    }
                ZapMethod.SCRUPLE ->
                    if (!scrupleWallet.exists) {
                        NeedsWallet(
                            icon = painterResource(R.drawable.ic_pt_scruple),
                            title = stringResource(R.string.zap_need_scruple),
                            body = stringResource(R.string.zap_need_scruple_body, name),
                            button = stringResource(R.string.zap_set_up_scruple),
                            onClick = { closeSheet { onGoToWallet(true) } }
                        )
                    } else {
                        // Scruple has no private zaps. Someone who picked that on the other tab doesn't want their name out.
                        val scruplePrivacy = if (privacy == ZapPrivacy.PRIVATE) ZapPrivacy.ANONYMOUS else privacy
                        ScrupleZap(scrupleWallet, scrupleConfig!!, grains, message, { message = it }, scruplePrivacy, { privacy = it }, zapPrefsRepo, { closeSheet { onGoToWallet(true) } }) { amount ->
                            zapper?.zap(scrupleTarget!!, amount, message.trim(), scruplePrivacy == ZapPrivacy.ANONYMOUS)
                            onScrupleZap(amount)
                            onDismiss()
                        }
                    }
                ZapMethod.OTHER -> OtherWaysToPay(name, paymentTargets) { openTarget = it }
                null -> if (isLooking) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(R.string.zap_looking), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Text(
                        if (walletOff) stringResource(R.string.zap_off_anonymous) else stringResource(R.string.zap_no_way_to_pay, name),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp)
                    )
                }
            }
        }
    }
}

private enum class ZapPrivacy { PUBLIC, ANONYMOUS, PRIVATE }

@Composable
private fun ZapMethod.tab(): SegmentedTab = when (this) {
    ZapMethod.LIGHTNING -> SegmentedTab(stringResource(R.string.zap_tab_lightning), painterResource(R.drawable.ic_bolt))
    ZapMethod.SCRUPLE -> SegmentedTab(stringResource(R.string.scruple_name), painterResource(R.drawable.ic_pt_scruple))
    ZapMethod.OTHER -> SegmentedTab(stringResource(R.string.zap_tab_other), rememberVectorPainter(Icons.Filled.MoreHoriz))
}

/** On-chain Scruple needs telling apart from zaps in Scruple eCash. */
@Composable
private fun paymentTargetName(target: NipA3.PaymentTarget): String =
    if (target.type == "scruple") stringResource(R.string.scruple_on_chain) else NipA3.displayName(target.type)

/** [address] is the person's Lightning address, if that's what [subtitle] shows, so it can be copied. */
@Composable
private fun ZapHeader(title: String, subtitle: String?, picture: String?, address: String?, onClose: () -> Unit) {
    val clipboard = rememberTextClipboard()
    val context = LocalContext.current
    val copied = stringResource(R.string.toast_address_copied)
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = picture,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) Text(
                subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        if (!address.isNullOrBlank()) IconButton(
            onClick = {
                clipboard.setText(address)
                Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.offset(x = 12.dp)
        ) {
            Icon(
                Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.cd_copy_ln_address),
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)
            )
        }
        IconButton(onClick = onClose, modifier = Modifier.offset(x = 12.dp)) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.btn_close), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NeedsWallet(icon: Painter, title: String, body: String, button: String, onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(8.dp))
        Text(
            body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        ZapButton(button, enabled = true, onClick = onClick)
    }
}

@Composable
private fun OtherWaysToPay(name: String, targets: List<NipA3.PaymentTarget>, onOpen: (NipA3.PaymentTarget) -> Unit) {
    Text(
        stringResource(R.string.zap_other_note, name), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(16.dp))
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column {
            targets.forEachIndexed { index, target ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onOpen(target) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PaymentTargetGlyph(target.type, size = 20.dp, tint = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        paymentTargetName(target), style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f)
                    )
                    NipA3.ticker(target.type)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                    }
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LightningZap(
    input: AmountInput,
    message: String,
    onMessage: (String) -> Unit,
    privacy: ZapPrivacy,
    onPrivacy: (ZapPrivacy) -> Unit,
    zapPrefsRepo: ZapPreferences,
    interfacePrefs: InterfacePreferences,
    canPrivateZap: Boolean,
    forcePrivate: Boolean,
    onOpenWallet: () -> Unit,
    onSend: (Long) -> Unit
) {
    var presets by remember { mutableStateOf(zapPrefsRepo.getPresets().sortedBy { it.amountSats }) }
    var isEditing by remember { mutableStateOf(false) }
    var isConfirming by remember { mutableStateOf(false) }
    val wallet = LocalLightningWallet.current
    val balance = wallet?.balance?.collectAsState()?.value
    // Zapping needs the wallet connected anyway, so connect it now and show what's in it.
    LaunchedEffect(wallet) {
        if (wallet == null || !wallet.hasConnection()) return@LaunchedEffect
        wallet.connectIfNeeded()
        wallet.isConnected.first { it }
        wallet.fetchBalance()
    }
    val amount = input.amount

    AmountField(input, stringResource(R.string.zap_sats), SatoriThemeColors.zapColor)
    PresetRow(presets, amount, onEdit = { isEditing = true }) { preset ->
        pick(preset, presets, input, message, onMessage)
    }
    ZapDetails(
        message, onMessage, privacy, onPrivacy,
        choices = when {
            forcePrivate -> emptyList()
            canPrivateZap -> listOf(ZapPrivacy.PUBLIC, ZapPrivacy.ANONYMOUS, ZapPrivacy.PRIVATE)
            else -> listOf(ZapPrivacy.PUBLIC, ZapPrivacy.ANONYMOUS)
        },
        help = {
            when (it) {
                ZapPrivacy.PUBLIC -> stringResource(R.string.zap_public_helper)
                ZapPrivacy.ANONYMOUS -> stringResource(R.string.zap_anonymous_helper)
                ZapPrivacy.PRIVATE -> stringResource(R.string.zap_private_helper)
            }
        }
    )
    ZapButton(stringResource(R.string.zap_amount_button, "%,d".format(amount)), enabled = amount in 1..ZAP_HARD_CAP_SATS) {
        if (amount > ZAP_SOFT_CONFIRM_SATS) isConfirming = true else onSend(amount)
    }
    when {
        amount > ZAP_HARD_CAP_SATS -> ZapNote(stringResource(R.string.zap_max_per_zap, "%,d".format(ZAP_HARD_CAP_SATS)), isError = true)
        balance != null -> ZapBalance(stringResource(R.string.zap_balance_sats, "%,d".format(balance / 1000)), onOpenWallet)
    }

    if (isConfirming) ConfirmLargeZap(
        stringResource(R.string.zap_confirm_large_title, "%,d".format(amount)), { isConfirming = false }
    ) { onSend(amount) }
    if (isEditing) EditPresetsSheet(
        initial = presets,
        accent = SatoriThemeColors.zapColor,
        interfacePrefs = interfacePrefs,
        onDismiss = { isEditing = false },
        onSave = { edited ->
            zapPrefsRepo.setPresets(edited)
            presets = edited.sortedBy { it.amountSats }
            isEditing = false
        }
    )
}

@Composable
private fun ScrupleZap(
    wallet: ScrupleState,
    config: NipScruple.Config,
    input: AmountInput,
    message: String,
    onMessage: (String) -> Unit,
    privacy: ZapPrivacy,
    onPrivacy: (ZapPrivacy) -> Unit,
    zapPrefsRepo: ZapPreferences,
    onOpenWallet: () -> Unit,
    onSend: (Long) -> Unit
) {
    var presets by remember { mutableStateOf(zapPrefsRepo.getGrainPresets().sortedBy { it.amountSats }) }
    var isEditing by remember { mutableStateOf(false) }
    var isConfirming by remember { mutableStateOf(false) }
    val amount = input.amount
    val picked = remember(wallet.mints, config, amount) {
        runCatching { ScrupleRepository.pickMint(wallet.mints, config, amount) }
    }
    val problem = (picked.exceptionOrNull() as? ScrupleException)?.problem
    // Two quick taps must not pay twice.
    var isSent by remember { mutableStateOf(false) }
    val send = { if (!isSent) { isSent = true; onSend(amount) } }

    AmountField(input, stringResource(R.string.scruple_grains_and_xsl, xsl(amount)), SatoriThemeColors.zapColor)
    PresetRow(presets, amount, onEdit = { isEditing = true }) { pick(it, presets, input, message, onMessage) }
    ZapDetails(
        message, onMessage, privacy, onPrivacy,
        choices = listOf(ZapPrivacy.PUBLIC, ZapPrivacy.ANONYMOUS),
        help = {
            stringResource(if (it == ZapPrivacy.ANONYMOUS) R.string.zap_scruple_anonymous_helper else R.string.zap_scruple_public_helper)
        }
    )
    ZapButton(stringResource(R.string.zap_grains_button, "%,d".format(amount)), enabled = picked.isSuccess) {
        if (amount > SCRUPLE_SOFT_CONFIRM_GRAINS) isConfirming = true else send()
    }
    val fee = picked.getOrNull()?.fee ?: wallet.mints.firstOrNull()?.fee ?: 0
    when {
        // Wallet says what's wrong and can try again.
        wallet.problem != null -> ZapBalance(wallet.problem.text().asString(), onOpenWallet, isError = true)
        !wallet.isOpen -> ZapNote(stringResource(R.string.scruple_opening))
        wallet.mints.isEmpty() -> ZapNote(ScrupleProblem.UNREACHABLE.text().asString(), isError = true)
        problem != null && amount > 0 && problem != ScrupleProblem.BALANCE -> ZapNote(problem.text().asString(), isError = true)
        else -> ZapBalance(
            pluralStringResource(R.plurals.scruple_balance_and_fee, fee.toInt(), "%,d".format(wallet.balance), "%,d".format(fee)),
            onOpenWallet,
            isError = problem == ScrupleProblem.BALANCE
        )
    }

    if (isConfirming) ConfirmLargeZap(
        stringResource(R.string.zap_confirm_large_grains, "%,d".format(amount)), { isConfirming = false }
    ) { send() }
    if (isEditing) EditPresetsSheet(
        initial = presets,
        accent = SatoriThemeColors.zapColor,
        interfacePrefs = null,
        onDismiss = { isEditing = false },
        onSave = { edited ->
            zapPrefsRepo.setGrainPresets(edited)
            presets = edited.sortedBy { it.amountSats }
            isEditing = false
        }
    )
}

@Composable
private fun ZapNote(text: String, isError: Boolean = false) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
    )
}

/** Uses a preset's amount, and its message unless the user typed their own. */
private fun pick(preset: ZapPreset, presets: List<ZapPreset>, input: AmountInput, message: String, onMessage: (String) -> Unit) {
    input.set(preset.amountSats)
    if (message.isBlank() || presets.any { it.message.isNotEmpty() && it.message == message }) onMessage(preset.message)
}

/** The balance under the button. Tapping it opens that wallet. */
@Composable
private fun ZapBalance(text: String, onOpenWallet: () -> Unit, isError: Boolean = false) {
    val color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = stringResource(R.string.btn_go_to_wallet), role = Role.Button, onClick = onOpenWallet)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = color,
            modifier = Modifier.weight(1f, fill = false)
        )
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun ConfirmLargeZap(title: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(stringResource(R.string.zap_confirm_large_body)) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onConfirm() }) { Text(stringResource(R.string.cd_send), fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } }
    )
}

@Composable
private fun ZapButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = SatoriThemeColors.zapColor,
            contentColor = MaterialTheme.colorScheme.onPrimary
        )
    ) { Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
}

/** The number a zap sheet shows large, and edits in place. */
@Stable
class AmountInput(initial: Long) {
    var value by mutableStateOf(selected(initial))
    val amount: Long get() = value.text.toLongOrNull() ?: 0L

    fun set(amount: Long) { value = selected(amount) }

    /** So the first key typed replaces the number. */
    fun selectAll() { value = value.copy(selection = TextRange(0, value.text.length)) }

    companion object {
        val Saver = Saver<AmountInput, Long>({ it.amount }, { AmountInput(it) })
    }

    private fun selected(amount: Long) = amount.toString().let { TextFieldValue(it, TextRange(0, it.length)) }
}

@Composable
internal fun AmountField(input: AmountInput, unit: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    val accent = SatoriThemeColors.zapColor
    val digits = input.value.text.length
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    LaunchedEffect(isFocused) {
        if (!isFocused) return@LaunchedEffect
        // The tap that gives focus also places the cursor, right after.
        withFrameNanos { }
        input.selectAll()
    }
    val label = stringResource(R.string.wallet_tx_amount) + ", " + unit
    val style = TextStyle(
        color = if (input.amount > 0) color else MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = if (digits > 9) 40.sp else 56.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center
    )
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // The selection behind the number would look like a mistake.
        val selection = remember(accent) { TextSelectionColors(handleColor = accent, backgroundColor = Color.Transparent) }
        CompositionLocalProvider(LocalTextSelectionColors provides selection) {
            BasicTextField(
                value = input.value,
                onValueChange = { new ->
                    // The most a Scruple wallet holds has 11 digits.
                    val digitsOnly = new.text.filter { it in '0'..'9' }.take(12)
                    val kept = digitsOnly.trimStart('0').ifEmpty { digitsOnly.take(1) }
                    input.value = if (kept == new.text) new else new.copy(text = kept, selection = TextRange(kept.length))
                },
                textStyle = style,
                singleLine = true,
                interactionSource = interactions,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                cursorBrush = SolidColor(accent),
                visualTransformation = ThousandsSeparatorTransformation,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
                        if (input.value.text.isEmpty()) Text("0", style = style)
                        inner()
                    }
                }
            )
        }
        Text(unit, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PresetRow(presets: List<ZapPreset>, amount: Long, onEdit: () -> Unit, onPick: (ZapPreset) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        // Up to four share the width. More of them scroll.
        val scrolls = presets.size > 4
        Row(
            modifier = Modifier.weight(1f).then(if (scrolls) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { preset ->
                val isSelected = preset.amountSats == amount
                Surface(
                    modifier = (if (scrolls) Modifier.widthIn(min = 72.dp) else Modifier.weight(1f))
                        .clip(CircleShape)
                        .selectable(isSelected, role = Role.RadioButton) { onPick(preset) },
                    shape = CircleShape,
                    color = if (isSelected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                    border = BorderStroke(1.dp, if (isSelected) SatoriThemeColors.zapColor else MaterialTheme.colorScheme.outline)
                ) {
                    Box(modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                        Text(
                            shortAmount(preset.amountSats), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface, maxLines = 1
                        )
                    }
                }
            }
        }
        IconButton(onClick = onEdit, modifier = Modifier.offset(x = 8.dp)) {
            Icon(
                Icons.Outlined.Edit, contentDescription = stringResource(R.string.zap_edit_presets),
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** The message and who can see the zap. Without [choices] there's nothing to pick, only the current one. */
@Composable
private fun ZapDetails(
    message: String,
    onMessage: (String) -> Unit,
    privacy: ZapPrivacy,
    onPrivacy: (ZapPrivacy) -> Unit,
    choices: List<ZapPrivacy>,
    help: @Composable (ZapPrivacy) -> String
) {
    var isOpen by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column {
            BasicTextField(
                value = message,
                onValueChange = onMessage,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(SatoriThemeColors.zapColor),
                maxLines = 4,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    Box(Modifier.padding(16.dp)) {
                        if (message.isEmpty()) Text(
                            stringResource(R.string.zap_message_optional), style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        inner()
                    }
                }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Box {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = choices.isNotEmpty()) { isOpen = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(privacy.label()), style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(help(privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (choices.isNotEmpty()) Icon(
                        Icons.Filled.KeyboardArrowDown, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)
                    )
                }
                DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
                    choices.forEach { choice ->
                        DropdownMenuItem(
                            text = {
                                Column(Modifier.padding(vertical = 4.dp)) {
                                    Text(stringResource(choice.label()))
                                    Text(help(choice), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            onClick = { isOpen = false; onPrivacy(choice) }
                        )
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}

private fun ZapPrivacy.label(): Int = when (this) {
    ZapPrivacy.PUBLIC -> R.string.group_flag_public_label
    ZapPrivacy.ANONYMOUS -> R.string.zap_anonymous
    ZapPrivacy.PRIVATE -> R.string.btn_private
}

// ─── Helpers ─────────────────────────────────────────────────────────────

private const val ZAP_SOFT_CONFIRM_SATS = 10_000L
private const val ZAP_HARD_CAP_SATS = 1_000_000L
/** The largest preset. Anything above it was typed. */
private const val SCRUPLE_SOFT_CONFIRM_GRAINS = 1_000_000L

/**
 * Insert thousands separators in the hero number while typing without
 * mutating the underlying raw-digit state. Maps cursor positions so a
 * tap or arrow-key lands on the digit the user expects.
 */
private val ThousandsSeparatorTransformation: VisualTransformation = VisualTransformation { text ->
    val raw = text.text
    if (raw.isEmpty()) return@VisualTransformation TransformedText(text, OffsetMapping.Identity)
    val formatted = try { "%,d".format(raw.toLong()) } catch (_: NumberFormatException) { raw }
    val mapping = object : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int {
            val clamped = offset.coerceIn(0, raw.length)
            val digitsFromRight = raw.length - clamped
            val totalCommas = (raw.length - 1) / 3
            val commasFromRight = ((digitsFromRight - 1).coerceAtLeast(0)) / 3
            val commasBefore = totalCommas - commasFromRight
            return (clamped + commasBefore).coerceIn(0, formatted.length)
        }
        override fun transformedToOriginal(offset: Int): Int {
            val clamped = offset.coerceIn(0, formatted.length)
            var rawOffset = 0
            for (i in 0 until clamped) {
                if (formatted[i].isDigit()) rawOffset++
            }
            return rawOffset.coerceIn(0, raw.length)
        }
    }
    TransformedText(AnnotatedString(formatted), mapping)
}

/**
 * Pill-shaped text button — used for the toolbar's Close + Presets
 * actions. Border-only by default, fillable via `borderColor`.
 */
@Composable
private fun PillButton(
    text: String,
    onClick: () -> Unit,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color = MaterialTheme.colorScheme.outline
) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
        )
    }
}

/**
 * iOS-equivalent "Edit Presets" sheet — full list editor reachable from
 * the composer's "Presets" pill. Mirrors the iOS layout: each row has
 * inline editable amount + message text fields, a leading minus icon to
 * remove the row, and a final "+ Add preset" row in accent color. Done
 * persists the list via `zapPrefsRepo.setPresets`, which kicks the
 * NIP-78 debounced publish so the change propagates to the user's other
 * devices.
 *
 * The Add row is disabled while a blank row already exists so the
 * caller can't pile up empty entries (matches iOS behavior).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditPresetsSheet(
    initial: List<ZapPreset>,
    accent: Color,
    /** Null for presets in grains: instant zaps are in sats. */
    interfacePrefs: InterfacePreferences?,
    onDismiss: () -> Unit,
    onSave: (List<ZapPreset>) -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    val scope = rememberCoroutineScope()
    // Working copy — only committed back via `onSave` when Done is
    // pressed, so dismissing via drag-down / scrim discards in-progress
    // edits (matches the iOS sheet's Cancel-on-dismiss semantics).
    var rows by remember {
        mutableStateOf(initial.map { EditableRow(it.amountSats.toString(), it.message) })
    }
    var instantEnabled by remember { mutableStateOf(interfacePrefs?.isQuickZapEnabled() == true) }
    // Track the instant-zap amount by row index so it follows row edits.
    var instantIdx by remember {
        val savedSats = interfacePrefs?.getQuickZapAmountSats()
        val idx = initial.indexOfFirst { it.amountSats == savedSats }
        mutableIntStateOf(if (idx >= 0) idx else 0)
    }
    fun closeSheet(commit: Boolean) {
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            if (commit) {
                val parsed = rows.mapNotNull { r ->
                    val sats = r.amount.toLongOrNull() ?: return@mapNotNull null
                    if (sats <= 0) null else ZapPreset(sats, r.message.trim())
                }
                // Persist instant-zap settings — the selected preset becomes
                // the amount/message fired on long-press.
                interfacePrefs?.setQuickZapEnabled(instantEnabled)
                val safeIdx = instantIdx.coerceIn(0, (parsed.size - 1).coerceAtLeast(0))
                parsed.getOrNull(safeIdx)?.let { preset ->
                    interfacePrefs?.setQuickZapAmountSats(preset.amountSats)
                    interfacePrefs?.setQuickZapMessage(preset.message)
                }
                onSave(parsed)
            } else {
                onDismiss()
            }
        }
    }
    val hasBlankRow = rows.any { it.amount.isBlank() || (it.amount.toLongOrNull() ?: 0L) == 0L }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        // fillMaxHeight expands the sheet to the full available height
        // under the drag handle; ModalBottomSheet's outer container
        // reserves the system insets, so this stops just below the
        // status bar instead of bleeding into it.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            // Header row — "Edit Presets" centered, "Done" right-aligned.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.width(60.dp))
                Text(
                    stringResource(R.string.zap_edit_presets),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                PillButton(
                    text = stringResource(R.string.btn_done),
                    onClick = { closeSheet(commit = true) },
                    contentColor = accent,
                    borderColor = accent.copy(alpha = 0.45f)
                )
            }
            Spacer(Modifier.height(16.dp))

            if (interfacePrefs != null) {
            // ── Instant zap toggle ──────────────────────────────────
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_bolt),
                        contentDescription = null,
                        tint = if (instantEnabled) accent else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.zap_instant),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            stringResource(R.string.zap_instant_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = instantEnabled,
                        onCheckedChange = { instantEnabled = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = accent,
                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            uncheckedTrackColor = MaterialTheme.colorScheme.surface
                        )
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column {
                    rows.forEachIndexed { idx, row ->
                        if (idx > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outline,
                                thickness = 1.dp,
                                modifier = Modifier.padding(start = 14.dp)
                            )
                        }
                        // Keyed by stable row identity so swiping away one
                        // row doesn't leak its dismiss state into the next
                        // row sliding into its position.
                        val rowKey = remember { java.util.UUID.randomUUID().toString() }
                        val isInstantRow = instantEnabled && idx == instantIdx
                        val dismissState = rememberSwipeToDismissBoxState()
                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = false,
                            onDismiss = { target ->
                                if (target == SwipeToDismissBoxValue.EndToStart) {
                                    rows = rows.toMutableList().also { it.removeAt(idx) }
                                    if (instantIdx >= rows.size) instantIdx = (rows.size - 1).coerceAtLeast(0)
                                }
                            },
                            enableDismissFromEndToStart = true,
                            backgroundContent = {
                                // Trailing-swipe affordance: solid error-color
                                // panel with a trailing delete glyph. Sized
                                // to fillMaxSize so the panel spans the full
                                // row height and reaches the trailing edge.
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(MaterialTheme.colorScheme.error),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.zap_delete_preset),
                                        tint = MaterialTheme.colorScheme.onError,
                                        modifier = Modifier.padding(end = 24.dp)
                                    )
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surface)
                                    .padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BasicTextField(
                                    value = row.amount,
                                    onValueChange = { newVal ->
                                        val filtered = newVal.filter { it.isDigit() }
                                        rows = rows.toMutableList().also {
                                            it[idx] = it[idx].copy(amount = filtered)
                                        }
                                    },
                                    textStyle = TextStyle(
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 16.sp
                                    ),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    cursorBrush = SolidColor(accent),
                                    decorationBox = { inner ->
                                        Box {
                                            if (row.amount.isEmpty()) {
                                                Text(
                                                    stringResource(if (interfacePrefs != null) R.string.zap_sats_placeholder else R.string.scruple_grains),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        .copy(alpha = 0.7f),
                                                    fontSize = 16.sp
                                                )
                                            }
                                            inner()
                                        }
                                    },
                                    modifier = Modifier.width(96.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                BasicTextField(
                                    value = row.message,
                                    onValueChange = { newVal ->
                                        val sanitized = newVal.replace(",", "").replace(":", "")
                                        rows = rows.toMutableList().also {
                                            it[idx] = it[idx].copy(message = sanitized)
                                        }
                                    },
                                    textStyle = TextStyle(
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 16.sp
                                    ),
                                    singleLine = true,
                                    cursorBrush = SolidColor(accent),
                                    decorationBox = { inner ->
                                        Box {
                                            if (row.message.isEmpty()) {
                                                Text(
                                                    stringResource(R.string.zap_message_optional),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        .copy(alpha = 0.7f),
                                                    fontSize = 16.sp
                                                )
                                            }
                                            inner()
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                // Picks the preset instant zaps use
                                if (interfacePrefs != null) androidx.compose.material3.RadioButton(
                                    selected = isInstantRow,
                                    onClick = { if (instantEnabled) instantIdx = idx },
                                    enabled = instantEnabled,
                                    colors = androidx.compose.material3.RadioButtonDefaults.colors(
                                        selectedColor = accent,
                                        unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                        disabledSelectedColor = accent.copy(alpha = 0.4f),
                                        disabledUnselectedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f)
                                    )
                                )
                            }
                        }
                    }

                    if (rows.isNotEmpty()) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outline,
                            thickness = 1.dp,
                            modifier = Modifier.padding(start = 14.dp)
                        )
                    }
                    // Add preset row — iOS disables it while a blank row
                    // already exists so the user finishes the current
                    // entry before adding another.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !hasBlankRow) {
                                rows = rows + EditableRow("", "")
                            }
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = null,
                            tint = if (hasBlankRow) accent.copy(alpha = 0.35f) else accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.zap_add_preset),
                            color = if (hasBlankRow) MaterialTheme.colorScheme.onSurfaceVariant else SatoriThemeColors.zapTextColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** Working-copy row used inside the Edit Presets sheet. */
private data class EditableRow(val amount: String, val message: String)
