package io.github.letdown2491.satori.ui.component

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CurrencyBitcoin
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.Nip30
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors
import kotlin.math.sin

/**
 * The buttons under a post: Reply, React, Zap, Repost (a menu with Repost and Quote) and Add to List.
 * Counts aren't shown here. The post's details list the reactions, zaps and reposts.
 *
 * Buttons are 48dp wide, or share the width equally when there isn't enough room.
 */
@Composable
fun ActionBar(
    onReply: () -> Unit,
    modifier: Modifier = Modifier,
    /** Direct replies that aren't muted or likely spam. Hidden when 0. */
    replyCount: Int = 0,
    onReact: (String) -> Unit = {},
    userReactionEmojis: Set<String> = emptySet(),
    onRepost: () -> Unit = {},
    onQuote: () -> Unit = {},
    hasUserReposted: Boolean = false,
    onZap: () -> Unit = {},
    onZapLongPress: (() -> Unit)? = null,
    hasUserZapped: Boolean = false,
    onAddToList: () -> Unit = {},
    isInList: Boolean = false,
    isZapAnimating: Boolean = false,
    isZapInProgress: Boolean = false,
    reactionEmojiUrls: Map<String, String> = emptyMap(),
    resolvedEmojis: Map<String, String> = emptyMap(),
    unicodeEmojis: List<String> = emptyList(),
    onOpenEmojiLibrary: (() -> Unit)? = null,
    isPrivate: Boolean = false,
    zapEnabled: Boolean = true,
    onZapDisabledTap: () -> Unit = {},
) {
    // Every button here signs something, so a read-only account gets none of them.
    if (!LocalCanSign.current) return
    val useZapBoltIcon = io.github.letdown2491.satori.ui.util.useBoltIcon()
    var showEmojiPicker by remember { mutableStateOf(false) }
    var showRepostMenu by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        ActionButton(onClick = onReply, wide = replyCount > 0) {
            if (replyCount > 0) {
                val label = pluralStringResource(R.plurals.cd_reply_count, replyCount, replyCount)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ActionIcon(R.drawable.ic_satori_reply, label, muted)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = remember(replyCount) { compactCount(replyCount) },
                        style = MaterialTheme.typography.labelMedium,
                        color = muted,
                        maxLines = 1,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }
            } else {
                ActionIcon(R.drawable.ic_satori_reply, stringResource(R.string.cd_reply), muted)
            }
        }
        ActionButton(
            onClick = { showEmojiPicker = true },
            onLongClick = { onReact("") }
        ) {
            val displayEmoji = userReactionEmojis.firstOrNull()
            val displayEmojiUrl = displayEmoji?.let { reactionEmojiUrls[it] ?: resolvedEmojis[it.removeSurrounding(":")] }
            if (displayEmoji != null && displayEmojiUrl != null) {
                AsyncImage(
                    model = displayEmojiUrl,
                    contentDescription = displayEmoji,
                    modifier = Modifier.size(20.dp)
                )
            } else if (displayEmoji != null && displayEmoji !in HEART_REACTIONS) {
                Text(text = displayEmoji, fontSize = 18.sp)
            } else {
                ActionIcon(
                    R.drawable.ic_satori_like,
                    stringResource(R.string.cd_react),
                    if (displayEmoji != null) MaterialTheme.colorScheme.primary else muted
                )
            }
            if (showEmojiPicker) {
                EmojiReactionPopup(
                    onSelect = onReact,
                    onDismiss = { showEmojiPicker = false },
                    selectedEmojis = userReactionEmojis,
                    resolvedEmojis = resolvedEmojis,
                    unicodeEmojis = unicodeEmojis,
                    onOpenEmojiLibrary = onOpenEmojiLibrary,
                    onRemoveEmoji = emojiRemoveCallback
                )
            }
        }
        // Pin a fired-flag so the tap handler doesn't also fire when the
        // long press completes.
        val longPressFired = remember { mutableStateOf(false) }
        val haptics = LocalHapticFeedback.current
        ActionButton(
            enabled = !isZapInProgress,
            onClick = {
                if (longPressFired.value) {
                    longPressFired.value = false
                } else if (zapEnabled) {
                    onZap()
                } else {
                    onZapDisabledTap()
                }
            },
            onLongClick = if (zapEnabled && onZapLongPress != null) {
                {
                    longPressFired.value = true
                    // Confirms the long press before the zap is sent, so the
                    // user knows they can lift their finger.
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onZapLongPress()
                }
            } else null
        ) {
            val zapTint = when {
                !zapEnabled -> muted.copy(alpha = 0.35f)
                hasUserZapped -> SatoriThemeColors.zapColor
                else -> muted
            }
            if (isZapInProgress) {
                LightningAnimation(modifier = Modifier.size(width = 14.dp, height = 22.dp))
            } else if (useZapBoltIcon) {
                ActionIcon(R.drawable.ic_satori_zap, stringResource(R.string.cd_zaps), zapTint)
            } else {
                Icon(
                    Icons.Outlined.CurrencyBitcoin,
                    contentDescription = stringResource(R.string.cd_zaps),
                    tint = zapTint,
                    modifier = Modifier.size(20.dp)
                )
            }
            // Takes no layout space and draws above the icon.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .wrapContentSize(unbounded = true, align = Alignment.Center)
            ) {
                ZapBurstEffect(
                    isActive = isZapAnimating,
                    modifier = Modifier.size(160.dp)
                )
            }
        }
        // Reposting or quoting a private reply would publish the ID of the
        // encrypted message. Reactions and zaps to private replies stay private.
        if (!isPrivate) {
            ActionButton(onClick = { showRepostMenu = true }) {
                ActionIcon(
                    R.drawable.ic_satori_boost,
                    stringResource(
                        if (hasUserReposted) R.string.cd_repost_or_quote_reposted else R.string.cd_repost_or_quote
                    ),
                    if (hasUserReposted) SatoriThemeColors.repostedColor else muted
                )
                // Reposting is public, so it takes a second tap.
                RepostMenu(
                    expanded = showRepostMenu,
                    hasUserReposted = hasUserReposted,
                    onRepost = {
                        showRepostMenu = false
                        onRepost()
                    },
                    onQuote = {
                        showRepostMenu = false
                        onQuote()
                    },
                    onDismiss = { showRepostMenu = false }
                )
            }
        }
        ActionButton(onClick = onAddToList) {
            ActionIcon(
                R.drawable.ic_satori_bookmark,
                stringResource(R.string.cd_add_to_list),
                if (isInList) SatoriThemeColors.bookmarkColor else muted
            )
        }
    }
}

/** Aligns the first icon with the post text, since each icon is centered in a wider button. */
internal val ActionBarInset = 14.dp

/** A plain like, or a heart emoji. Both show as a colored heart icon. */
private val HEART_REACTIONS = setOf("+", "\u2764", "\u2764\uFE0F")

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.ActionButton(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    /** Grows past 48dp to fit a count beside the icon. */
    wide: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .weight(1f, fill = false)
            .then(if (wide) Modifier.height(48.dp).widthIn(min = 48.dp).padding(horizontal = 8.dp) else Modifier.size(48.dp))
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = androidx.compose.material3.ripple(bounded = false, radius = 24.dp),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick
            ),
        content = content
    )
}

@Composable
private fun ActionIcon(iconRes: Int, label: String, tint: Color) {
    Icon(
        painter = painterResource(iconRes),
        contentDescription = label,
        tint = tint,
        modifier = Modifier.size(20.dp)
    )
}

@Composable
internal fun LightningAnimation(modifier: Modifier = Modifier) {
    // White-core glow pulse — matches iOS commit #6 of feat/one-tap-zap.
    // Single sin-eased oscillator on a 0.9s period drives:
    //   sine  ∈ [-1, 1]
    //   phase ∈ [ 0, 1] = (sine + 1) / 2
    //   iconScale = 1.0 + 0.10 * sine        (0.90 → 1.10)
    //   verticalOffset = -0.5 * sine          (±0.5dp, centered on baseline)
    // The silhouette stays solid white — the three stacked stroked
    // shadows behind it do the warm-glow work (inner constant, medium
    // and outer breathing on the phase). Vertical motion is held to
    // ±0.5dp so the icon doesn't lift off the action-bar baseline and
    // misalign with neighbouring glyphs.
    val zapColor = SatoriThemeColors.zapColor
    val density = LocalDensity.current
    val transition = rememberInfiniteTransition(label = "bolt-pulse")

    val sineAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing)
        ),
        label = "bolt-sine"
    )

    val s = sin(sineAngle.toDouble()).toFloat()
    val phase = (s + 1f) / 2f
    val iconScale = 1.0f + 0.10f * s

    val verticalOffsetPx = with(density) { (-0.5f * s).dp.toPx() }
    val innerStrokePx = with(density) { 1.5.dp.toPx() }
    val medStrokePx = with(density) { (4f + 3f * phase).dp.toPx() }
    val outerStrokePx = with(density) { (8f + 6f * phase).dp.toPx() }

    Canvas(modifier = modifier) {
        translate(top = verticalOffsetPx) {
            val boltPath = icBoltPath(size.width, size.height, iconScale)

            // Outer halo — widest, lowest opacity, breathing with phase.
            drawPath(
                path = boltPath,
                color = zapColor.copy(alpha = 0.3f + 0.5f * phase),
                style = Stroke(width = outerStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Medium glow.
            drawPath(
                path = boltPath,
                color = zapColor.copy(alpha = 0.55f + 0.45f * phase),
                style = Stroke(width = medStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Inner — tight, constant 95%.
            drawPath(
                path = boltPath,
                color = zapColor.copy(alpha = 0.95f),
                style = Stroke(width = innerStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // White-core silhouette on top. Don't tint — the white IS
            // the luminous core; the warm halos do the heat work.
            drawPath(path = boltPath, color = Color.White)
        }
    }
}

/** Builds the ic_bolt shape path scaled to the given dimensions with optional scale. */
internal fun icBoltPath(w: Float, h: Float, scale: Float = 1f): Path {
    // Original ic_bolt viewBox: 55 x 94
    // Path: M35.563,0 V40.406 H54.969 L21.016,93.75 V51.719 H0 L35.563,0 Z
    val sx = w / 55f * scale
    val sy = h / 94f * scale
    val ox = w * (1f - scale) / 2f
    val oy = h * (1f - scale) / 2f
    return Path().apply {
        moveTo(ox + 35.563f * sx, oy + 0f)
        lineTo(ox + 35.563f * sx, oy + 40.406f * sy)
        lineTo(ox + 54.969f * sx, oy + 40.406f * sy)
        lineTo(ox + 21.016f * sx, oy + 93.75f * sy)
        lineTo(ox + 21.016f * sx, oy + 51.719f * sy)
        lineTo(ox + 0f * sx, oy + 51.719f * sy)
        lineTo(ox + 35.563f * sx, oy + 0f)
        close()
    }
}

/** Repost (or Undo repost) and Quote. Closing it any other way does nothing. */
@Composable
private fun RepostMenu(
    expanded: Boolean,
    hasUserReposted: Boolean,
    onRepost: () -> Unit,
    onQuote: () -> Unit,
    onDismiss: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(if (hasUserReposted) R.string.btn_undo_repost else R.string.btn_retweet)) },
            leadingIcon = {
                Icon(
                    painterResource(R.drawable.ic_satori_boost),
                    contentDescription = null,
                    tint = if (hasUserReposted) SatoriThemeColors.repostedColor else LocalContentColor.current,
                    modifier = Modifier.size(20.dp)
                )
            },
            onClick = onRepost
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.title_quote)) },
            leadingIcon = {
                Icon(painterResource(R.drawable.ic_satori_quote), contentDescription = null, modifier = Modifier.size(20.dp))
            },
            onClick = onQuote
        )
    }
}

/** A count shortened for the user's language, such as 1.2K. */
private fun compactCount(n: Int): String =
    if (n < 1000) n.toString()
    else android.icu.text.CompactDecimalFormat
        .getInstance(java.util.Locale.getDefault(), android.icu.text.CompactDecimalFormat.CompactStyle.SHORT)
        .format(n)
