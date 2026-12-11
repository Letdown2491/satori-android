package io.github.letdown2491.satori.ui.component

import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.letdown2491.satori.R

@Composable
fun FollowButton(
    isFollowing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Following publishes a new follow list, which a read-only account can't sign.
    if (!LocalCanSign.current) return
    if (isFollowing) {
        OutlinedButton(onClick = onClick, modifier = modifier) {
            Text(stringResource(R.string.btn_following))
        }
    } else {
        Button(
            onClick = onClick,
            modifier = modifier,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary
            )
        ) {
            Text(stringResource(R.string.btn_follow))
        }
    }
}
