package io.github.letdown2491.satori.ui.component

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.IntrinsicMeasurable
import io.github.letdown2491.satori.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.repo.MuteRepository

/**
 * Extends past the parent's padding. This lines up an icon with the text above
 * it, even though the icon is centered in a wider button.
 */
internal fun Modifier.bleed(start: Dp = 0.dp, end: Dp = 0.dp): Modifier = layout { measurable, constraints ->
    val startPx = start.roundToPx()
    val extra = startPx + end.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = extra))
    layout((placeable.width - extra).coerceAtLeast(0), placeable.height) {
        placeable.placeRelative(-startPx, 0)
    }
}

/**
 * Lets swipeable media go inside layouts that measure their content first, such
 * as chat bubbles. Compose can't do that with pagers, and the app would crash.
 * Put this before the media's other size modifiers. [heightFor] returns the
 * height for a given width, both in pixels.
 */
internal fun Modifier.pagerIntrinsics(heightFor: Density.(width: Int) -> Int): Modifier =
    this then PagerIntrinsics(heightFor)

internal class PagerIntrinsics(private val heightFor: Density.(width: Int) -> Int) : LayoutModifier {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }

    // The media fills the width it gets, so this is only its preferred width.
    private fun Density.preferredWidth() = 320.dp.roundToPx()

    private fun Density.height(width: Int) =
        heightFor(if (width == Constraints.Infinity) preferredWidth() else width).coerceAtLeast(0)

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = 0
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = preferredWidth()
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = height(width)
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = height(width)
}

/** A quoted post or embed: a thin accent line at the start and no box. */
@Composable
internal fun QuoteBlock(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val lineColor = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp)
            .then(modifier)
            .drawBehind {
                val stroke = 1.dp.toPx()
                val x = if (layoutDirection == LayoutDirection.Ltr) stroke / 2 else size.width - stroke / 2
                drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), stroke)
            }
            .padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
        content = content
    )
}

/** Covers a post that has a content warning until it's tapped. */
@Composable
internal fun ContentWarningCover(warning: List<String>, onReveal: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onReveal)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 24.dp, horizontal = 16.dp)
        ) {
            Icon(
                Icons.Outlined.Warning,
                contentDescription = stringResource(R.string.cd_content_warning),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = warning.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.translate_sensitive_content),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.translate_tap_to_reveal),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private val LinksAndMentions = Regex("""(?i)(https?://|nostr:)\S+""")
private val Whitespace = Regex("""\s+""")

/**
 * One line from the post being replied to. Returns null if there's no text to
 * show, or if the post or its thread is muted, or it has a content warning. The event repository
 * already hides blocked and deleted posts.
 */
internal fun replyPreview(target: NostrEvent?, muteRepo: MuteRepository?): String? =
    replyPreview(target) { muteRepo != null && (muteRepo.isEventMuted(it) || muteRepo.isInMutedThread(it)) }

internal fun replyPreview(target: NostrEvent?, isMuted: (NostrEvent) -> Boolean): String? {
    if (target == null || isMuted(target)) return null
    if (target.tags.any { it.firstOrNull() == "content-warning" }) return null
    return target.content
        .replace(LinksAndMentions, " ")
        .replace(Whitespace, " ")
        .trim()
        .take(200)
        .ifEmpty { null }
}
