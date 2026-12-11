package io.github.letdown2491.satori.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.relay.OutboxRouter
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.ui.component.OutlinedButton
import io.github.letdown2491.satori.ui.component.OutlinedTextField
import io.github.letdown2491.satori.ui.component.TextButton
import io.github.letdown2491.satori.ui.util.asString
import io.github.letdown2491.satori.viewmodel.ComposeViewModel

private const val INTRO_PREFIX = "#introductions\n\n"

@Composable
fun OnboardingFirstPostScreen(
    viewModel: ComposeViewModel,
    relayPool: RelayPool,
    outboxRouter: OutboxRouter?,
    signer: NostrSigner?,
    onPosted: () -> Unit,
    onSkip: () -> Unit
) {
    val content by viewModel.content.collectAsState()
    val publishing by viewModel.publishing.collectAsState()
    val countdown by viewModel.countdownSeconds.collectAsState()
    val error by viewModel.error.collectAsState()

    val published by viewModel.published.collectAsState()
    LaunchedEffect(published) {
        if (published) {
            viewModel.onPublishedShown()
            onPosted()
        }
    }
    BackHandler(enabled = countdown != null) { viewModel.cancelPublish() }

    LaunchedEffect(Unit) {
        if (!content.text.contains("#introductions")) {
            val text = INTRO_PREFIX
            viewModel.updateContent(TextFieldValue(text, TextRange(text.length)))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(48.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.first_post_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(onClick = onSkip, enabled = !publishing) {
                    Text(stringResource(R.string.btn_skip), style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.first_post_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(24.dp))

            OutlinedTextField(
                value = content,
                onValueChange = { viewModel.updateContent(it) },
                placeholder = { Text(stringResource(R.string.first_post_placeholder)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                shape = RoundedCornerShape(12.dp),
                enabled = !publishing
            )

            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = error?.asString().orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(Modifier.height(24.dp))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (countdown != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { viewModel.cancelPublish() },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.btn_undo))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { viewModel.publishNow() },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            stringResource(R.string.compose_post_now, countdown!!),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            } else {
                Button(
                    onClick = {
                        viewModel.publish(
                            relayPool = relayPool,
                            outboxRouter = outboxRouter,
                            signer = signer
                        )
                    },
                    enabled = !publishing && content.text.trim().isNotEmpty() && signer != null,
                    modifier = Modifier.fillMaxWidth().wrapContentWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        stringResource(if (publishing) R.string.onboarding_publishing else R.string.first_post_publish),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
