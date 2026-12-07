package io.github.letdown2491.satori.ui.screen

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.relay.TorManager
import io.github.letdown2491.satori.repo.TorPreferences
import io.github.letdown2491.satori.ui.component.TextButton
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors
import io.github.letdown2491.satori.viewmodel.TorSetup

/**
 * Asks whether to use Tor before signing in or creating an account (#34), and waits for Tor
 * when it's on. It only carries on by itself once Tor is ready. If Tor fails, the person
 * chooses to try again or to continue without it.
 */
@Composable
fun TorSetupScreen(
    onToggleTor: (Boolean) -> Unit,
    onContinue: () -> Unit
) {
    val torEnabled by TorPreferences.enabled.collectAsState()
    val torState by TorManager.state.collectAsState()
    val screen = TorSetup.screen(torEnabled, torState)
    val context = LocalContext.current
    // Tor runs without this permission. It only lets its status notification show on API 33+.
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    LaunchedEffect(screen) {
        if (screen == TorSetup.Screen.Ready) {
            // Tor may have been turned on with the onion button instead of this screen's choice.
            TorPreferences.markAsked()
            onContinue()
        }
    }

    val useTor = {
        TorPreferences.markAsked()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        onToggleTor(true)
    }
    val withoutTor = {
        TorPreferences.markAsked()
        if (torEnabled) onToggleTor(false)
        onContinue()
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp, vertical = 48.dp)
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_onion),
            contentDescription = null,
            tint = when (screen) {
                TorSetup.Screen.Failed -> MaterialTheme.colorScheme.error
                TorSetup.Screen.Ask -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> SatoriThemeColors.repostColor
            },
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.tor_setup_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(16.dp))

        when (screen) {
            TorSetup.Screen.Ask -> {
                Paragraph(stringResource(R.string.tor_setup_body))
                Paragraph(stringResource(R.string.tor_setup_slower))
                Paragraph(stringResource(R.string.tor_setup_not_covered))
                Spacer(Modifier.height(16.dp))
                Button(onClick = useTor, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.tor_setup_use))
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = withoutTor, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.tor_setup_skip))
                }
            }
            is TorSetup.Screen.Starting, TorSetup.Screen.Ready -> {
                val percent = (screen as? TorSetup.Screen.Starting)?.percent ?: 100
                Text(
                    text = stringResource(R.string.tor_setup_starting, percent),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                Spacer(Modifier.height(16.dp))
                LinearProgressIndicator(
                    progress = { percent / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))
                // Leaving now turns Tor off and continues without it, the same as when it fails.
                TextButton(onClick = withoutTor, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.tor_setup_skip))
                }
            }
            TorSetup.Screen.Failed -> {
                Text(
                    text = stringResource(R.string.tor_setup_failed),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { onToggleTor(true) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.tor_setup_retry))
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = withoutTor, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.tor_setup_skip))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.tor_setup_later),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun Paragraph(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(bottom = 12.dp)
    )
}
