package io.github.letdown2491.satori.ui.screen

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.Nip46
import io.github.letdown2491.satori.nostr.RemoteSignerBridge
import io.github.letdown2491.satori.nostr.toHex
import io.github.letdown2491.satori.repo.SigningMode
import io.github.letdown2491.satori.ui.component.NsecPasteGuard
import io.github.letdown2491.satori.ui.component.OutlinedButton
import io.github.letdown2491.satori.ui.component.OutlinedTextField
import io.github.letdown2491.satori.ui.component.TextButton
import io.github.letdown2491.satori.ui.component.TorCornerButton
import io.github.letdown2491.satori.ui.component.authenticateForPrivateKey
import io.github.letdown2491.satori.ui.component.copyPrivateKey
import io.github.letdown2491.satori.viewmodel.AuthViewModel
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

@Composable
fun AuthScreen(
    viewModel: AuthViewModel,
    showSignUp: Boolean = true,
    onAuthenticated: (isNewAccount: Boolean) -> Unit,
    onToggleTor: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val readOnlyNotice = stringResource(R.string.auth_read_only_notice)
    val loginInput by viewModel.loginInput.collectAsState()
    val error by viewModel.error.collectAsState()
    val connecting by viewModel.connecting.collectAsState()
    val signedIn by viewModel.signedIn.collectAsState()
    var linkVisible by remember { mutableStateOf(false) }
    val signerAvailable = remember { RemoteSignerBridge.isSignerAvailable(context) }

    // Signer apps and remote signers can both finish while Satori is in the background, when
    // navigation would be ignored.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(signedIn) {
        if (!signedIn) return@LaunchedEffect
        lifecycle.withResumed {
            if (!viewModel.takeSignedIn()) return@withResumed
            // A pasted hex private key looks just like a public key, so say the account can't post
            if (viewModel.keyRepo.isReadOnly()) {
                Toast.makeText(
                    context,
                    readOnlyNotice,
                    Toast.LENGTH_LONG
                ).show()
            }
            onAuthenticated(false)
        }
    }

    val signerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult
        val result = data.getStringExtra("result") ?: return@rememberLauncherForActivityResult
        val pkg = data.getStringExtra("package")
        // Amber returns npub bech32 — decode to hex
        val pubkeyHex = if (result.startsWith("npub1")) {
            try { io.github.letdown2491.satori.nostr.Nip19.npubDecode(result).toHex() } catch (_: Exception) { return@rememberLauncherForActivityResult }
        } else {
            result
        }
        if (!Regex("[0-9a-f]{64}").matches(pubkeyHex)) return@rememberLauncherForActivityResult
        viewModel.loginWithSigner(pubkeyHex, pkg)
    }

    BackHandler(enabled = connecting) { viewModel.cancelConnecting() }
    DisposableEffect(Unit) {
        onDispose { viewModel.leaveLogin() }
    }

    val keyRemovalRequest by viewModel.keyRemovalRequest.collectAsState()
    keyRemovalRequest?.let { request ->
        RemoveSavedKeyDialog(
            readOnly = request.mode == SigningMode.READ_ONLY,
            onCopyKey = {
                authenticateForPrivateKey(context) {
                    viewModel.keyRepo.getSavedNsec(request.pubkeyHex)?.let { copyPrivateKey(context, it) }
                }
            },
            onConfirm = { viewModel.confirmKeyRemoval() },
            onDismiss = { viewModel.cancelKeyRemoval() }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_satori_logo),
                // The name is right below it.
                contentDescription = null,
                tint = androidx.compose.ui.graphics.Color.Unspecified,
                modifier = Modifier.size(96.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.auth_satori),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.auth_tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
    
            Spacer(Modifier.height(16.dp))
    
            if (showSignUp) {
                Button(
                    onClick = {
                        if (viewModel.signUp()) onAuthenticated(true)
                    },
                    modifier = Modifier.fillMaxWidth().wrapContentWidth()
                ) {
                    Text(stringResource(R.string.auth_sign_up))
                }
    
                Spacer(Modifier.height(24.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(24.dp))
    
                Text(
                    text = stringResource(R.string.auth_or_log_in_with_key),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
            } else {
                Spacer(Modifier.height(12.dp))
            }
    
    
            // A bunker link can include a secret
            val hasSecret = Nip46.isBunkerUri(loginInput)
            OutlinedTextField(
                value = loginInput,
                onValueChange = { new ->
                    if (!NsecPasteGuard.blockIfNsec(loginInput, new)) viewModel.updateLoginInput(new)
                },
                enabled = !connecting,
                label = { Text(stringResource(R.string.auth_npub_or_bunker)) },
                supportingText = { Text(stringResource(R.string.auth_npub_or_bunker_help)) },
                singleLine = true,
                visualTransformation = if (linkVisible || !hasSecret) VisualTransformation.None
                    else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = if (hasSecret) {
                    {
                        IconButton(onClick = { linkVisible = !linkVisible }) {
                            Icon(
                                imageVector = if (linkVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = stringResource(
                                    if (linkVisible) R.string.auth_hide_link else R.string.auth_show_link
                                )
                            )
                        }
                    }
                } else null,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(12.dp))

            if (connecting) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.auth_connecting),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            OutlinedButton(
                onClick = { if (connecting) viewModel.cancelConnecting() else viewModel.logIn() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(if (connecting) R.string.btn_cancel else R.string.auth_log_in))
            }

            // Next to the field it's about
            error?.let {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(it),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }

            if (signerAvailable) {
                Spacer(Modifier.height(24.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(24.dp))
    
                OutlinedButton(
                    onClick = {
                        val intent = RemoteSignerBridge.buildGetPublicKeyIntent()
                        signerLauncher.launch(intent)
                    },
                    enabled = !connecting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.auth_login_with_signer))
                }
            }
        }
        TorCornerButton(
            onToggle = onToggleTor,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(8.dp)
        )
    }
}

@Composable
private fun RemoveSavedKeyDialog(
    readOnly: Boolean,
    onCopyKey: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.remove_saved_key_title)) },
        text = {
            Column {
                Text(
                    stringResource(
                        if (readOnly) R.string.remove_saved_key_text_read_only
                        else R.string.remove_saved_key_text_signer
                    )
                )
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = onCopyKey, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.btn_copy_private_key))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(R.string.remove_saved_key_confirm),
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) }
        }
    )
}

/** Superellipse-based squircle shape (n≈5) for smooth continuous-curvature corners. */
private val SquircleShape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        val w = size.width
        val h = size.height
        val n = 5.0 // superellipse exponent — higher = more square, lower = more round
        val steps = 360
        for (i in 0 until steps) {
            val angle = 2.0 * Math.PI * i / steps
            val cosA = cos(angle)
            val sinA = sin(angle)
            val x = (w / 2) * abs(cosA).pow(2.0 / n) * sign(cosA) + w / 2
            val y = (h / 2) * abs(sinA).pow(2.0 / n) * sign(sinA) + h / 2
            if (i == 0) path.moveTo(x.toFloat(), y.toFloat())
            else path.lineTo(x.toFloat(), y.toFloat())
        }
        path.close()
        return Outline.Generic(path)
    }
}
