package io.github.letdown2491.satori.ui.screen

import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.platform.LocalResources
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors
import io.github.letdown2491.satori.ui.component.BackButton
import android.widget.Toast
import kotlinx.coroutines.launch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import io.github.letdown2491.satori.ui.component.OutlinedButton
import io.github.letdown2491.satori.ui.component.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import io.github.letdown2491.satori.ui.component.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.NipA3
import io.github.letdown2491.satori.ui.component.PaymentTargetGlyph
import io.github.letdown2491.satori.ui.component.QrScanner

/**
 * NIP-A3 payment targets (kind 10133).
 *
 * Lives under Settings rather than the wallet: targets are Nostr profile
 * metadata published as a replaceable event, and publishing them never
 * requires a connected Lightning wallet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentTargetsScreen(
    targets: List<NipA3.PaymentTarget>,
    isLoading: Boolean,
    error: String?,
    isDirty: Boolean,
    onLoad: () -> Unit,
    onAdd: (type: String, authority: String) -> Boolean,
    onRemove: (NipA3.PaymentTarget) -> Unit,
    onSave: suspend () -> Boolean,
    onBack: () -> Unit,
    /** The profile's kind-0 lud16, if set. Used to warn that a Lightning payto
     *  target duplicates the zap address NIP-57 clients already use. */
    profileLightningAddress: String? = null
) {
    var typeInput by remember { mutableStateOf("") }
    var authorityInput by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var publishing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current
    // Declared here (not beside the dropdown) because the QR handler sets it too.
    var customType by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { onLoad() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.drawer_payment_targets)) },
                navigationIcon = {
                    BackButton(onClick = { if (scanning) scanning = false else onBack() })
                }
            )
        }
    ) { padding ->
        if (scanning) {
            QrScanner(
                onResult = { raw ->
                    val scan = NipA3.parseScannedUri(raw)
                    // A bare address carries no scheme, so keep whatever type is selected.
                    scan.type?.let {
                        typeInput = it
                        // An unrecognized scanned type (payto://iban/...) has no menu
                        // entry, so drop into custom mode to keep it editable.
                        customType = it !in NipA3.RECOGNIZED
                    }
                    authorityInput = scan.authority
                    scanning = false
                },
                promptText = stringResource(R.string.pt_scan_prompt),
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
            )
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(8.dp))

            Text(
                stringResource(R.string.pt_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (isLoading) {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                }
            }

            Spacer(Modifier.height(16.dp))

            if (targets.isEmpty() && !isLoading) {
                Text(
                    stringResource(R.string.pt_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            targets.forEach { target ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PaymentTargetGlyph(
                                    type = target.type,
                                    size = 18.dp,
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                                Text(
                                    NipA3.displayName(target.type),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                target.authority,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onRemove(target) }) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.pt_remove),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            Text(
                stringResource(R.string.pt_add_target),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(Modifier.height(12.dp))

            val usedTypes = targets.map { it.type }.toSet()
            val typeAlreadyUsed = typeInput.trim().lowercase() in usedTypes
            var typeMenuExpanded by remember { mutableStateOf(false) }
            val typeFocusRequester = remember { FocusRequester() }
            val profileLn = profileLightningAddress?.takeIf { it.isNotBlank() }
            val lightningSelected = typeInput.trim().lowercase() == "lightning"

            ExposedDropdownMenuBox(
                expanded = typeMenuExpanded,
                onExpandedChange = { typeMenuExpanded = it },
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = if (customType) typeInput else NipA3.displayName(typeInput).takeIf { typeInput.isNotBlank() } ?: "",
                    onValueChange = {
                        if (customType) {
                            if (it != typeInput) authorityInput = ""
                            typeInput = it
                        }
                    },
                    readOnly = !customType,
                    label = { Text(stringResource(if (customType) R.string.pt_custom_type_label else R.string.pt_network_type)) },
                    placeholder = { Text(if (customType) "iban" else "bitcoin") },
                    singleLine = true,
                    isError = typeAlreadyUsed,
                    supportingText = when {
                        typeAlreadyUsed -> {
                            {
                                Text(stringResource(R.string.pt_already_added))
                            }
                        }
                        lightningSelected && profileLn != null -> {
                            {
                                Text(stringResource(R.string.pt_lightning_same, profileLn))
                            }
                        }
                        customType -> {
                            {
                                Text(stringResource(R.string.pt_custom_type))
                            }
                        }
                        else -> null
                    },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeMenuExpanded)
                    },
                    modifier = Modifier
                        .menuAnchor(
                            if (customType) ExposedDropdownMenuAnchorType.PrimaryEditable
                            else ExposedDropdownMenuAnchorType.PrimaryNotEditable
                        )
                        .focusRequester(typeFocusRequester)
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = typeMenuExpanded,
                    onDismissRequest = { typeMenuExpanded = false }
                ) {
                    NipA3.RECOGNIZED.keys.forEach { type ->
                        val used = type in usedTypes
                        DropdownMenuItem(
                            enabled = !used,
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PaymentTargetGlyph(
                                        type = type,
                                        size = 18.dp,
                                        modifier = Modifier.padding(end = 8.dp)
                                    )
                                    Text(NipA3.displayName(type))
                                    if (used) {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            stringResource(R.string.pt_already_added_short),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            },
                            onClick = {
                                // An address is type-specific, so a leftover one is
                                // wrong the moment the type changes.
                                if (typeInput != type) authorityInput = ""
                                typeInput = type
                                customType = false
                                // Seed from the profile's zap address so a Lightning
                                // target starts out matching lud16 instead of diverging.
                                if (type == "lightning" && authorityInput.isBlank() && profileLn != null) {
                                    authorityInput = profileLn
                                }
                                typeMenuExpanded = false
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.pt_custom_ellipsis),
                                color = SatoriThemeColors.linkColor
                            )
                        },
                        onClick = {
                            typeInput = ""
                            authorityInput = ""
                            customType = true
                            typeMenuExpanded = false
                            typeFocusRequester.requestFocus()
                        }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = authorityInput,
                onValueChange = { authorityInput = it },
                label = { Text(stringResource(R.string.pt_address)) },
                placeholder = { Text("bc1q…") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = { scanning = true }) {
                        Icon(
                            Icons.Outlined.QrCodeScanner,
                            contentDescription = stringResource(R.string.pt_scan_qr)
                        )
                    }
                }
            )

            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(Modifier.height(12.dp))

            OutlinedButton(
                onClick = {
                    if (onAdd(typeInput, authorityInput)) {
                        typeInput = ""
                        authorityInput = ""
                    }
                },
                enabled = typeInput.trim().isNotEmpty() && authorityInput.trim().isNotEmpty() && !typeAlreadyUsed,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.btn_add))
            }

            Spacer(Modifier.height(24.dp))

            Button(
                onClick = {
                    publishing = true
                    scope.launch {
                        val ok = onSave()
                        publishing = false
                        Toast.makeText(
                            context,
                            resources.getString(if (ok) R.string.pt_published else R.string.pt_not_published),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                enabled = isDirty && !publishing,
                modifier = Modifier.fillMaxWidth().wrapContentWidth()
            ) {
                if (publishing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text(stringResource(R.string.pt_save_publish))
                }
            }

            Spacer(Modifier.height(32.dp))
        }
    }
}
