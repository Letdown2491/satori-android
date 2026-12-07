package io.github.letdown2491.satori.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.ui.component.BackButton
import io.github.letdown2491.satori.ui.component.TopAppBar

/**
 * Settings, grouped as the shared design orders them (satori-desktop
 * docs/design.md, Navigation): Account, Feed, Relays, Wallet, Appearance,
 * About. Android has no Privacy group yet, because Tor stays in your menu.
 * Items tied to the signed-in account are left out in Anon Mode.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    anonModeActive: Boolean,
    onBack: () -> Unit,
    onKeys: () -> Unit,
    onPowSettings: () -> Unit,
    onCustomEmojis: () -> Unit,
    onSafety: () -> Unit,
    onSocialGraph: () -> Unit,
    onRelays: () -> Unit,
    onMediaServers: () -> Unit,
    onRelayHealth: () -> Unit,
    onWallet: () -> Unit,
    onPaymentTargets: () -> Unit,
    onInterface: () -> Unit,
    onConsole: () -> Unit,
) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.drawer_settings)) },
                navigationIcon = { BackButton(onClick = onBack) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp)
        ) {
            SettingsGroup(stringResource(R.string.settings_group_account))
            SettingsRow(Icons.Outlined.Key, stringResource(R.string.drawer_keys), onKeys)
            SettingsRow(Icons.Outlined.Shield, stringResource(R.string.drawer_proof_of_work), onPowSettings)
            SettingsRow(Icons.Outlined.EmojiEmotions, stringResource(R.string.drawer_custom_emojis), onCustomEmojis)

            SettingsGroup(stringResource(R.string.settings_group_feed))
            SettingsRow(Icons.Outlined.Block, stringResource(R.string.drawer_safety), onSafety)
            SettingsRow(Icons.Outlined.Hub, stringResource(R.string.drawer_social_graph), onSocialGraph)

            SettingsGroup(stringResource(R.string.drawer_relays))
            if (!anonModeActive) {
                SettingsRow(Icons.Outlined.Settings, stringResource(R.string.drawer_relays), onRelays)
                SettingsRow(Icons.Outlined.Cloud, stringResource(R.string.drawer_media_servers), onMediaServers)
            }
            SettingsRow(Icons.Outlined.FavoriteBorder, stringResource(R.string.drawer_relay_health), onRelayHealth)

            if (!anonModeActive) {
                SettingsGroup(stringResource(R.string.title_wallet))
                SettingsRow(painterResource(R.drawable.ic_satori_wallet), stringResource(R.string.title_wallet), onWallet)
                SettingsRow(Icons.Outlined.TrackChanges, stringResource(R.string.drawer_payment_targets), onPaymentTargets)
            }

            SettingsGroup(stringResource(R.string.settings_group_appearance))
            SettingsRow(Icons.Outlined.Palette, stringResource(R.string.drawer_interface), onInterface)

            SettingsGroup(stringResource(R.string.settings_group_about))
            SettingsRow(Icons.Outlined.BugReport, stringResource(R.string.drawer_console), onConsole)
            VersionLine()
        }
    }
}

@Composable
private fun SettingsGroup(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun SettingsRow(icon: ImageVector, label: String, onClick: () -> Unit) =
    SettingsRow(rememberVectorPainter(icon), label, onClick)

@Composable
private fun SettingsRow(icon: Painter, label: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp)
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun VersionLine() {
    val context = LocalContext.current
    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        } catch (_: Exception) { "?" }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_satori_logo),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "Satori v$versionName",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
