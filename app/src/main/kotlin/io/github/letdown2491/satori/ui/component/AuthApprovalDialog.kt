package io.github.letdown2491.satori.ui.component

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.letdown2491.satori.R

@Composable
fun AuthApprovalDialog(
    relayUrl: String,
    onAllow: () -> Unit,
    onDeny: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDeny,
        title = { Text(stringResource(R.string.relay_auth_title)) },
        text = {
            Text(
                text = stringResource(R.string.relay_auth_body, relayUrl),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(onClick = onAllow) {
                Text(stringResource(R.string.btn_allow))
            }
        },
        dismissButton = {
            TextButton(onClick = onDeny) {
                Text(stringResource(R.string.btn_deny))
            }
        }
    )
}
