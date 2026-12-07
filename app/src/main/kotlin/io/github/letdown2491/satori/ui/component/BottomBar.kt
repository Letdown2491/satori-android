package io.github.letdown2491.satori.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CurrencyBitcoin
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.Routes

enum class BottomTab(
    val route: String,
    val labelResId: Int,
    val iconRes: Int
) {
    HOME(Routes.FEED, R.string.nav_home, R.drawable.ic_satori_home),
    SEARCH(Routes.SEARCH, R.string.nav_search, R.drawable.ic_satori_search),
    NOTIFICATIONS(Routes.NOTIFICATIONS, R.string.nav_notifications, R.drawable.ic_satori_notifications),
    MESSAGES(Routes.DM_LIST, R.string.nav_messages, R.drawable.ic_satori_messages)
}

/**
 * Icon tabs with a New post button in the center. A short accent line marks the
 * current tab, and a dot marks new items. New post is a button, so it's never selected.
 */
@Composable
fun SatoriBottomBar(
    currentRoute: String?,
    hasUnreadHome: Boolean,
    hasUnreadMessages: Boolean,
    hasUnreadNotifications: Boolean,
    isZapAnimating: Boolean = false,
    isReplyAnimating: Boolean = false,
    notifSoundEnabled: Boolean = true,
    /** A read-only account can't post or read messages, so New post and Messages are left out. */
    canSign: Boolean = true,
    onTabSelected: (BottomTab) -> Unit,
    onNewPost: () -> Unit
) {
    val useBolt = io.github.letdown2491.satori.ui.util.useBoltIcon()
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // Applied during layout, so the bar doesn't jump on the first frame.
                .windowInsetsPadding(NavigationBarDefaults.windowInsets)
                .height(56.dp)
                .selectableGroup()
        ) {
            BottomTab.entries.forEach { tab ->
                if (!canSign && tab == BottomTab.MESSAGES) return@forEach
                if (canSign && tab == BottomTab.NOTIFICATIONS) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(role = Role.Button, onClick = onNewPost)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_satori_pen),
                            contentDescription = stringResource(R.string.cd_new_post),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(25.dp)
                        )
                    }
                }
                val selected = currentRoute == tab.route
                val hasUnread = when (tab) {
                    BottomTab.HOME -> hasUnreadHome
                    BottomTab.SEARCH -> false
                    BottomTab.MESSAGES -> hasUnreadMessages
                    BottomTab.NOTIFICATIONS -> hasUnreadNotifications
                }
                val tint = if (selected) MaterialTheme.colorScheme.onBackground
                    else MaterialTheme.colorScheme.onSurfaceVariant

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = { onTabSelected(tab) }
                        )
                ) {
                    if (selected) {
                        Box(
                            Modifier
                                .align(Alignment.TopCenter)
                                .size(width = 20.dp, height = 2.dp)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    Box(
                        modifier = Modifier.requiredSize(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val label = stringResource(tab.labelResId)
                        if (tab == BottomTab.NOTIFICATIONS && isZapAnimating && !useBolt) {
                            Icon(
                                imageVector = Icons.Outlined.CurrencyBitcoin,
                                contentDescription = label,
                                tint = tint,
                                modifier = Modifier.size(23.dp)
                            )
                        } else {
                            val iconRes = if (tab == BottomTab.NOTIFICATIONS && isZapAnimating)
                                R.drawable.ic_satori_zap else tab.iconRes
                            Icon(
                                painter = painterResource(iconRes),
                                contentDescription = label,
                                tint = tint,
                                modifier = Modifier.size(23.dp)
                            )
                        }
                        if (hasUnread) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .align(Alignment.TopEnd)
                                    .offset(x = 3.dp, y = (-2).dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                            )
                        }
                        if (tab == BottomTab.NOTIFICATIONS) {
                            val zeroFootprintModifier = Modifier
                                .size(120.dp)
                                .layout { measurable, constraints ->
                                    val placeable = measurable.measure(
                                        constraints.copy(
                                            minWidth = 0,
                                            minHeight = 0
                                        )
                                    )
                                    layout(0, 0) {
                                        placeable.place(
                                            -placeable.width / 2,
                                            -placeable.height / 2
                                        )
                                    }
                                }
                            ZapBurstEffect(
                                isActive = isZapAnimating,
                                modifier = zeroFootprintModifier,
                                soundEnabled = notifSoundEnabled
                            )
                            IcqFlowerBurstEffect(
                                isActive = isReplyAnimating,
                                modifier = zeroFootprintModifier,
                                soundEnabled = notifSoundEnabled
                            )
                        }
                    }
                }
            }
        }
    }
}
