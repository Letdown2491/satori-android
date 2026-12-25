package io.github.letdown2491.satori.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.ProfileData
import io.github.letdown2491.satori.nostr.toNpub
import io.github.letdown2491.satori.relay.TorManager
import io.github.letdown2491.satori.repo.AccountInfo
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors


@Composable
fun SatoriDrawerContent(
    profile: ProfileData?,
    pubkey: String?,
    hasScrupleWallet: Boolean = false,
    isDarkTheme: Boolean = true,
    onToggleTheme: () -> Unit = {},
    accounts: List<AccountInfo> = emptyList(),
    onSwitchAccount: (String) -> Unit = {},
    onAddAccount: () -> Unit = {},
    onMoveAccount: (pubkeyHex: String, offset: Int) -> Unit = { _, _ -> },
    anonModeActive: Boolean = false,
    anonName: String? = null,
    onEnterAnonMode: () -> Unit = {},
    onExitAnonMode: () -> Unit = {},
    onProfile: () -> Unit,
    onBookmarks: () -> Unit,
    onLists: () -> Unit,
    onDrafts: () -> Unit,
    onWallet: () -> Unit,
    onRelaySettings: () -> Unit,
    onSettings: () -> Unit,
    onLogout: () -> Unit,
    torState: TorManager.State = TorManager.State.Off,
    onToggleTor: () -> Unit = {},
    userStatus: String? = null,
    onUpdateStatus: ((String) -> Unit)? = null,
    onScanResult: (String) -> Unit = {},
) {
    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surface,
        windowInsets = androidx.compose.foundation.layout.WindowInsets(0)
    ) {
        val scrollState = rememberScrollState()
        Column(modifier = Modifier
            .fillMaxHeight()
            .statusBarsPadding()
            .verticalScroll(scrollState)
        ) {
        var showProfileQr by remember { mutableStateOf(false) }
        var showAccountSwitcher by remember { mutableStateOf(false) }

        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(modifier = Modifier.clickable(onClick = onProfile)) {
                    ProfilePicture(url = profile?.picture, size = 64)
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onToggleTheme) {
                    Icon(
                        if (isDarkTheme) Icons.Outlined.DarkMode else Icons.Outlined.LightMode,
                        contentDescription = stringResource(R.string.cd_toggle_theme),
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { showProfileQr = true }) {
                    Icon(
                        Icons.Outlined.QrCodeScanner,
                        contentDescription = stringResource(R.string.cd_show_qr_code),
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = profile?.displayString ?: stringResource(R.string.zap_anonymous),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Spacer(Modifier.height(2.dp))
            if (!profile?.nip05.isNullOrBlank()) {
                Text(
                    text = profile.nip05,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (pubkey != null) {
                Text(
                    text = pubkey.toNpub().let { it.take(16) + "..." },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // User status — tap to edit
            if (onUpdateStatus != null && LocalCanSign.current) {
                var showStatusDialog by remember { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clickable { showStatusDialog = true }
                        .padding(top = 4.dp)
                ) {
                    if (userStatus.isNullOrBlank()) {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = stringResource(R.string.status_set),
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.status_set_ellipsis),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                        )
                    } else {
                        Text(
                            text = userStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = stringResource(R.string.status_edit),
                            modifier = Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (showStatusDialog) {
                    var statusText by remember { mutableStateOf(userStatus ?: "") }
                    AlertDialog(
                        onDismissRequest = { showStatusDialog = false },
                        title = { Text(stringResource(R.string.status_update)) },
                        text = {
                            io.github.letdown2491.satori.ui.component.OutlinedTextField(
                                value = statusText,
                                onValueChange = { new -> if (!io.github.letdown2491.satori.ui.component.NsecPasteGuard.blockIfNsec(statusText, new)) statusText = new },
                                label = { Text(stringResource(R.string.status_prompt)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                onUpdateStatus(statusText.trim())
                                showStatusDialog = false
                            }) {
                                Text(stringResource(if (statusText.isBlank()) R.string.btn_clear else R.string.btn_update))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showStatusDialog = false }) {
                                Text(stringResource(R.string.btn_cancel))
                            }
                        }
                    )
                }
            }

            // Anon mode row — always visible (not tied to the account switcher sheet)
            HorizontalDivider(modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
            if (anonModeActive) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.size(36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.material3.Text("🕶️", fontSize = MaterialTheme.typography.titleMedium.fontSize)
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.anon_mode),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (anonName != null) {
                            Text(
                                text = anonName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = stringResource(R.string.cd_active),
                        modifier = Modifier.size(18.dp),
                        tint = SatoriThemeColors.repostColor
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEnterAnonMode() }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.size(36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.material3.Text("🕶️", fontSize = MaterialTheme.typography.titleMedium.fontSize)
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.anon_mode),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Icon(
                        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 22.dp).size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (showAccountSwitcher) {
            AccountSwitcherSheet(
                accounts = accounts,
                activePubkey = pubkey,
                activeProfile = profile,
                onSwitchAccount = onSwitchAccount,
                onAddAccount = onAddAccount,
                onMoveAccount = onMoveAccount,
                onDismiss = { showAccountSwitcher = false }
            )
        }

        // Anon mode persistent banner
        if (anonModeActive) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onExitAnonMode() }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.material3.Text("🕶️", fontSize = MaterialTheme.typography.bodyLarge.fontSize)
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.anon_mode),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (anonName != null) {
                        Text(
                            text = stringResource(R.string.anon_posting_as, anonName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    Icons.AutoMirrored.Filled.ExitToApp,
                    contentDescription = stringResource(R.string.anon_exit),
                    modifier = Modifier.size(16.dp),
                    tint = SatoriThemeColors.repostColor
                )
            }
            HorizontalDivider()
        }

        if (showProfileQr && pubkey != null) {
            ProfileQrSheet(
                pubkeyHex = pubkey,
                avatarUrl = profile?.picture,
                lud16 = profile?.lud16,
                onNavigate = { route ->
                    showProfileQr = false
                    onScanResult(route)
                },
                onDismiss = { showProfileQr = false }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Your menu, in the shared design's order (satori-desktop
        // docs/design.md, Navigation): Profile, Bookmarks, Lists, Drafts,
        // Wallet, Relays, then Settings after a separator. Android adds
        // Switch account, Tor and Log out below it.
        NavigationDrawerItem(
            icon = { Icon(Icons.Outlined.Person, contentDescription = null) },
            label = { Text(stringResource(R.string.drawer_profile)) },
            selected = false,
            onClick = onProfile,
            modifier = Modifier.height(48.dp).padding(horizontal = 12.dp)
        )
        NavigationDrawerItem(
            icon = { Icon(Icons.Outlined.BookmarkBorder, contentDescription = null) },
            label = { Text(stringResource(R.string.drawer_bookmarks)) },
            selected = false,
            onClick = onBookmarks,
            modifier = Modifier.height(48.dp).padding(horizontal = 12.dp)
        )
        NavigationDrawerItem(
            icon = { Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, contentDescription = null) },
            label = { Text(stringResource(R.string.drawer_lists)) },
            selected = false,
            onClick = onLists,
            modifier = Modifier.height(48.dp).padding(horizontal = 12.dp)
        )
        // Drafts are private, so a read-only account can't read or write them.
        if (LocalCanSign.current) {
            NavigationDrawerItem(
                icon = { Icon(painterResource(R.drawable.ic_satori_pen), contentDescription = null) },
                label = { Text(stringResource(R.string.drawer_drafts)) },
                selected = false,
                onClick = onDrafts,
                modifier = Modifier.height(48.dp).padding(horizontal = 12.dp)
            )
        }
        // Watch-only accounts need Wallet too, because it isn't in the footer. There's no balance
        // here: sats and grains can't be added up. The wallet and relays belong to the account, so
        // Anon Mode hides them.
        if (!anonModeActive) {
            NavigationDrawerItem(
                icon = { Icon(painterResource(R.drawable.ic_satori_wallet), contentDescription = null, modifier = Modifier.size(24.dp)) },
                label = { Text(stringResource(R.string.title_wallet)) },
                selected = false,
                onClick = onWallet,
                modifier = Modifier.height(48.dp).padding(horizontal = 12.dp)
            )
            NavigationDrawerItem(
                icon = { Icon(Icons.Outlined.Hub, contentDescription = null) },
                label = { Text(stringResource(R.string.drawer_relays)) },
                selected = false,
                onClick = onRelaySettings,
                modifier = Modifier.height(48.dp).padding(horizontal = 12.dp)
            )
        }

        HorizontalDivider(modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp))

        NavigationDrawerItem(
            icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
            label = { Text(stringResource(R.string.drawer_settings)) },
            selected = false,
            onClick = onSettings,
            modifier = Modifier.height(48.dp).padding(horizontal = 12.dp)
        )
        // Opens the account switcher, which also adds accounts. The badge
        // counts the other signed-in accounts.
        val otherAccountCount = (accounts.size - 1).coerceAtLeast(0)
        NavigationDrawerItem(
            icon = { Icon(Icons.Outlined.People, contentDescription = null) },
            label = { Text(stringResource(R.string.cd_switch_account)) },
            badge = if (otherAccountCount > 0) {{
                Text(
                    text = "+$otherAccountCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }} else null,
            selected = false,
            onClick = { showAccountSwitcher = true },
            modifier = Modifier.height(48.dp).padding(horizontal = 12.dp)
        )
        NavigationDrawerItem(
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_onion),
                    contentDescription = stringResource(R.string.cd_tor_toggle),
                    modifier = Modifier.size(24.dp),
                    tint = when (torState) {
                        is TorManager.State.On -> SatoriThemeColors.repostColor
                        is TorManager.State.Starting, TorManager.State.Stopping -> SatoriThemeColors.paidColor
                        is TorManager.State.Error -> MaterialTheme.colorScheme.error
                        else -> androidx.compose.material3.LocalContentColor.current
                    }
                )
            },
            label = { Text(stringResource(R.string.drawer_tor)) },
            badge = {
                when (val s = torState) {
                    is TorManager.State.Starting -> Text(
                        stringResource(R.string.tor_status_connecting, s.bootstrapPercent),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    is TorManager.State.On -> Box(
                        Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(SatoriThemeColors.repostColor)
                    )
                    is TorManager.State.Error -> Text(
                        stringResource(R.string.tor_status_error),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    else -> {}
                }
            },
            selected = torState is TorManager.State.On,
            // Drawer intentionally stays open so the user can watch bootstrap progress.
            onClick = onToggleTor,
            modifier = Modifier.height(48.dp).padding(horizontal = 12.dp)
        )

        var showLogoutDialog by remember { mutableStateOf(false) }

        NavigationDrawerItem(
            icon = {
                Icon(
                    Icons.AutoMirrored.Filled.ExitToApp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            label = {
                Text(stringResource(R.string.btn_logout), color = MaterialTheme.colorScheme.error)
            },
            selected = false,
            onClick = { showLogoutDialog = true },
            modifier = Modifier.height(48.dp).padding(horizontal = 12.dp)
        )

        if (showLogoutDialog) {
            // Only these accounts lose a key. If the account isn't listed, show the warning anyway.
            val hasSavedKey = accounts.find { it.pubkeyHex == pubkey }
                .let { it == null || it.signingMode == io.github.letdown2491.satori.repo.SigningMode.LOCAL }
            AlertDialog(
                onDismissRequest = { showLogoutDialog = false },
                title = { Text(stringResource(R.string.btn_logout)) },
                text = if (!hasSavedKey && !hasScrupleWallet) null else ({
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (hasSavedKey) Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                Icons.Outlined.Key,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(R.string.private_key_backup_note),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (hasScrupleWallet) Text(
                            stringResource(R.string.scruple_logout_note),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }),
                confirmButton = {
                    TextButton(onClick = {
                        showLogoutDialog = false
                        onLogout()
                    }) {
                        Text(stringResource(R.string.btn_logout), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showLogoutDialog = false }) {
                        Text(stringResource(R.string.btn_cancel))
                    }
                }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
