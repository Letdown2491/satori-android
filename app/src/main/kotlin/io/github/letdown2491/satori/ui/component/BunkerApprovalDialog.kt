package io.github.letdown2491.satori.ui.component

import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import io.github.letdown2491.satori.R
import java.net.URI

/** Asks before opening a remote signer's approval page. */
@Composable
fun BunkerApprovalDialog(url: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.bunker_approval_title)) },
        text = { Text(stringResource(R.string.bunker_approval_text, URI(url).host)) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                try {
                    uriHandler.openUri(url)
                } catch (_: Exception) {
                    Toast.makeText(context, R.string.bunker_approval_failed, Toast.LENGTH_LONG).show()
                }
            }) {
                Text(stringResource(R.string.bunker_approval_open))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) }
        }
    )
}
