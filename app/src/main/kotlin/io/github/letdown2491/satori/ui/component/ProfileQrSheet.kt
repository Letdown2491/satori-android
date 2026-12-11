package io.github.letdown2491.satori.ui.component

import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import io.github.letdown2491.satori.ui.util.rememberTextClipboard
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.outlined.CurrencyBitcoin
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.Nip19
import io.github.letdown2491.satori.nostr.hexToByteArray
import io.github.letdown2491.satori.toRoute
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors
import kotlinx.coroutines.launch

/**
 * Consolidated QR sheet showing Nostr identity, Lightning address, and a scan
 * tab in a tabbed bottom sheet with swipeable pages.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ProfileQrSheet(
    pubkeyHex: String,
    avatarUrl: String? = null,
    lud16: String? = null,
    onNavigate: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    val scope = rememberCoroutineScope()
    val clipboardManager = rememberTextClipboard()
    val context = LocalContext.current
    val useZapBolt = io.github.letdown2491.satori.ui.util.useBoltIcon()

    val npub = remember(pubkeyHex) { Nip19.npubEncode(pubkeyHex.hexToByteArray()) }
    val npubQr = remember(npub) { generateQrBitmap(npub) }
    val lightningQr = remember(lud16) { lud16?.let { generateQrBitmap(it) } }
    val hasLightning = lud16 != null
    // Page indices: 0 = Nostr, 1 = Lightning (if present), last = Scan.
    val lightningPage = if (hasLightning) 1 else -1
    val scanPage = if (hasLightning) 2 else 1
    val pageCount = if (hasLightning) 3 else 2
    val pagerState = rememberPagerState(pageCount = { pageCount })
    var scanError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Full-height sheet, inset below the status
        // bar so the drag handle clears the camera cutout.
        modifier = Modifier
            .fillMaxHeight()
            .statusBarsPadding()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 32.dp)
        ) {
            // iOS-style segmented control: rounded container with a pill
            // highlight on the selected segment.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(4.dp)
            ) {
                SegmentedTab(
                    label = "Nostr",
                    selected = pagerState.currentPage == 0,
                    modifier = Modifier.weight(1f),
                    onClick = { scope.launch { pagerState.animateScrollToPage(0) } }
                )
                if (hasLightning) {
                    SegmentedTab(
                        label = "Lightning",
                        selected = pagerState.currentPage == lightningPage,
                        modifier = Modifier.weight(1f),
                        onClick = { scope.launch { pagerState.animateScrollToPage(lightningPage) } }
                    )
                }
                SegmentedTab(
                    label = stringResource(R.string.qr_scan),
                    icon = { Icon(Icons.Outlined.QrCodeScanner, null, modifier = Modifier.size(16.dp)) },
                    selected = pagerState.currentPage == scanPage,
                    modifier = Modifier.weight(1f),
                    onClick = { scope.launch { pagerState.animateScrollToPage(scanPage) } }
                )
            }

            Spacer(Modifier.height(16.dp))

            // Fill the remaining sheet height and top-align every page so the
            // pager doesn't resize/re-center when pages of different heights
            // compose in — that's what made the content shift on tab change.
            HorizontalPager(
                state = pagerState,
                verticalAlignment = Alignment.Top,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { page ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp)
                ) {
                    when (page) {
                        0 -> {
                            // Nostr QR
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(240.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(androidx.compose.ui.graphics.Color.White)
                                    .padding(8.dp)
                            ) {
                                Image(
                                    bitmap = npubQr.asImageBitmap(),
                                    contentDescription = stringResource(R.string.cd_qr_code),
                                    modifier = Modifier.matchParentSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(androidx.compose.ui.graphics.Color.White)
                                        .padding(3.dp)
                                ) {
                                    if (avatarUrl != null) {
                                        AsyncImage(
                                            model = avatarUrl,
                                            contentDescription = stringResource(R.string.cd_avatar),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.matchParentSize().clip(CircleShape)
                                        )
                                    } else {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_satori_logo),
                                            contentDescription = "Satori",
                                            tint = androidx.compose.ui.graphics.Color.Unspecified,
                                            modifier = Modifier.matchParentSize()
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(16.dp))

                            Text(
                                "npub",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            CopyableRow(text = npub, onCopy = {
                                clipboardManager.setText(AnnotatedString(npub))
                            })
                        }
                        lightningPage -> {
                            if (lightningQr != null && lud16 != null) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(240.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(androidx.compose.ui.graphics.Color.White)
                                        .padding(8.dp)
                                ) {
                                    Image(
                                        bitmap = lightningQr.asImageBitmap(),
                                        contentDescription = stringResource(R.string.cd_ln_qr),
                                        modifier = Modifier.matchParentSize()
                                    )
                                    // Avatar in the QR center, matching iOS's
                                    // qrWithCenterAvatar and the Nostr pane.
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(androidx.compose.ui.graphics.Color.White)
                                            .padding(3.dp)
                                    ) {
                                        if (avatarUrl != null) {
                                            AsyncImage(
                                                model = avatarUrl,
                                                contentDescription = stringResource(R.string.cd_avatar),
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.matchParentSize().clip(CircleShape)
                                            )
                                        } else if (useZapBolt) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_bolt),
                                                contentDescription = "Lightning",
                                                tint = SatoriThemeColors.zapColor,
                                                modifier = Modifier.matchParentSize().padding(4.dp)
                                            )
                                        } else {
                                            Icon(
                                                Icons.Outlined.CurrencyBitcoin,
                                                contentDescription = "Bitcoin",
                                                tint = SatoriThemeColors.zapColor,
                                                modifier = Modifier.matchParentSize().padding(4.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.height(16.dp))

                                Text(
                                    "Lightning address",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(4.dp))
                                CopyableRow(text = lud16, onCopy = {
                                    clipboardManager.setText(AnnotatedString(lud16))
                                })
                            }
                        }
                        scanPage -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(360.dp)
                            ) {
                                QrScanner(
                                    onResult = { raw ->
                                        val route = Nip19.decodeNostrQr(raw)?.toRoute()
                                        if (route != null) {
                                            scanError = null
                                            onNavigate(route)
                                            onDismiss()
                                        } else {
                                            scanError = "Not a Nostr QR code"
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    promptText = scanError
                                        ?: "Point at an npub, note, profile, event, or address QR"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentedTab(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.surfaceVariant
                else androidx.compose.ui.graphics.Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp)
    ) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CopyableRow(text: String, onCopy: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onCopy) {
            Icon(
                Icons.Default.ContentCopy,
                contentDescription = stringResource(R.string.btn_copy),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
