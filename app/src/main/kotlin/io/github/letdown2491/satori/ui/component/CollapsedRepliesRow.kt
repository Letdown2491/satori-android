package io.github.letdown2491.satori.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors
import io.github.letdown2491.satori.viewmodel.thread.ThreadItem

/**
 * Folded-subtree affordance: "Show N more replies". Tapping expands the subtree inline — the
 * caller's [onExpand] handles the VM toggle (and scroll anchoring, where used). The guide rail
 * is dashed at the top to signal it continues upward to the anchor note. Shared by ThreadScreen
 * and ArticleScreen so the two progressive-disclosure surfaces stay consistent.
 */
@Composable
fun CollapsedRepliesRow(
    item: ThreadItem.CollapsedReplies,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) = FoldRow(
    depth = item.depth,
    text = pluralStringResource(R.plurals.thread_continue, item.hiddenCount, item.hiddenCount),
    onExpand = onExpand,
    modifier = modifier
)

/**
 * A reply from outside your network, folded with the replies under it (#63): "N from outside
 * your network". It sits where the reply would, so the rail reads the same.
 */
@Composable
fun OutsideRepliesRow(
    item: ThreadItem.OutsideReplies,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) = FoldRow(
    depth = item.depth,
    text = pluralStringResource(R.plurals.thread_outside_network, item.hiddenCount, item.hiddenCount),
    onExpand = onExpand,
    modifier = modifier
)

/** Notifications from outside your network behind one row: tap to show or hide them (#63). */
@Composable
fun OutsideNotificationsRow(
    count: Int,
    open: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) = FoldRow(
    depth = 0,
    text = pluralStringResource(R.plurals.thread_outside_network, count, count),
    onExpand = onToggle,
    modifier = modifier,
    open = open
)

@Composable
private fun FoldRow(
    depth: Int,
    text: String,
    onExpand: () -> Unit,
    modifier: Modifier,
    open: Boolean = false
) {
    val indent = threadIndentDp(depth)
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    Row(
        modifier = modifier
            .fillMaxWidth()
            .threadConnector(show = depth > 0, indent = indent, lineColor = lineColor, dashedTop = true)
            .clickable(onClick = onExpand)
            .padding(start = indent, top = 8.dp, bottom = 8.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = SatoriThemeColors.linkColor
        )
    }
}
