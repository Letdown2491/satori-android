package io.github.letdown2491.satori.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.ProfileData
import io.github.letdown2491.satori.ui.component.FollowToggleButton
import io.github.letdown2491.satori.ui.component.ProfilePicture
import io.github.letdown2491.satori.ui.component.StackedAvatars
import io.github.letdown2491.satori.ui.component.TextButton
import io.github.letdown2491.satori.viewmodel.OnboardingViewModel
import io.github.letdown2491.satori.viewmodel.SectionType
import io.github.letdown2491.satori.viewmodel.SuggestionSection

@Composable
fun OnboardingSuggestionsScreen(
    activeNow: SuggestionSection,
    creators: SuggestionSection,
    selectedPubkeys: Set<String>,
    onToggleFollowAll: (SectionType) -> Unit,
    onTogglePubkey: (String) -> Unit,
    totalSelected: Int,
    saving: Boolean,
    onContinue: () -> Unit,
    onSkip: () -> Unit = {}
) {
    // Leaving now would cancel the save partway through
    BackHandler(enabled = saving) {}

    // Ask for 5 accounts, or every suggestion if fewer load, so sign-up can't get stuck.
    val requiredCount = if (activeNow.isLoading) 5 else {
        (activeNow.profiles.map { it.pubkey } + OnboardingViewModel.CREATOR_PUBKEYS)
            .distinct().size.coerceAtMost(5)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(48.dp))

            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.sugg_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(onClick = onSkip, enabled = !saving) {
                    Text(stringResource(R.string.btn_skip), style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = pluralStringResource(R.plurals.sugg_follow_at_least, requiredCount, requiredCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(24.dp))

            // Section: Creators
            CreatorsSection(
                section = creators,
                selectedPubkeys = selectedPubkeys,
                enabled = !saving,
                onTogglePubkey = onTogglePubkey
            )

            Spacer(Modifier.height(24.dp))

            // Section: Active Right Now
            ActiveNowSection(
                section = activeNow,
                selectedPubkeys = selectedPubkeys,
                enabled = !saving,
                onToggleFollowAll = { onToggleFollowAll(SectionType.ACTIVE_NOW) },
                onTogglePubkey = onTogglePubkey
            )

            Spacer(Modifier.height(24.dp))

        }

        // Bottom pinned button — above system nav bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            val enabled = totalSelected >= requiredCount
            Button(
                onClick = onContinue,
                enabled = enabled && !saving,
                modifier = Modifier.fillMaxWidth().wrapContentWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    if (saving) stringResource(R.string.onboarding_publishing)
                    else if (enabled) pluralStringResource(R.plurals.sugg_follow_n, totalSelected, totalSelected)
                    else stringResource(R.string.sugg_select_at_least, requiredCount, totalSelected),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun CreatorsSection(
    section: SuggestionSection,
    selectedPubkeys: Set<String>,
    enabled: Boolean,
    onTogglePubkey: (String) -> Unit
) {
    Text(
        text = stringResource(R.string.sugg_creator),
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurface
    )
    Spacer(Modifier.height(8.dp))

    if (section.isLoading) {
        Box(modifier = Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        }
    } else if (section.profiles.isEmpty()) {
        // Show cards without profile data
        CreatorCards(profiles = emptyList(), selectedPubkeys = selectedPubkeys, enabled = enabled, onTogglePubkey = onTogglePubkey)
    } else {
        CreatorCards(profiles = section.profiles, selectedPubkeys = selectedPubkeys, enabled = enabled, onTogglePubkey = onTogglePubkey)
    }
}

@Composable
private fun CreatorCards(
    profiles: List<ProfileData>,
    selectedPubkeys: Set<String>,
    enabled: Boolean,
    onTogglePubkey: (String) -> Unit
) {
    val creatorDescriptions = mapOf(
        "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d" to stringResource(R.string.sugg_creator_of_nostr)
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        creatorDescriptions.forEach { (pubkey, role) ->
            val profile = profiles.find { it.pubkey == pubkey }
            val isSelected = pubkey in selectedPubkeys
            Card(
                modifier = Modifier.weight(1f),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    ProfilePicture(url = profile?.picture, size = 56)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = profile?.displayString ?: pubkey.take(8) + "...",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = role,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    FollowToggleButton(
                        isSelected = isSelected,
                        enabled = enabled,
                        onClick = { onTogglePubkey(pubkey) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveNowSection(
    section: SuggestionSection,
    selectedPubkeys: Set<String>,
    enabled: Boolean,
    onToggleFollowAll: () -> Unit,
    onTogglePubkey: (String) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.sugg_active),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!section.isLoading && section.profiles.isNotEmpty()) {
                Text(
                    text = pluralStringResource(R.plurals.sugg_posting_now, section.profiles.size, section.profiles.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (!section.isLoading && section.profiles.isNotEmpty()) {
            val allSelected = section.profiles.all { it.pubkey in selectedPubkeys }
            FilledTonalButton(
                onClick = onToggleFollowAll,
                enabled = enabled,
                shape = RoundedCornerShape(12.dp),
                colors = if (allSelected) ButtonDefaults.filledTonalButtonColors()
                else ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    stringResource(if (allSelected) R.string.btn_unfollow_all else R.string.btn_follow_all_caps),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }

    Spacer(Modifier.height(8.dp))

    if (section.isLoading) {
        Box(modifier = Modifier.fillMaxWidth().height(60.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        }
    } else if (section.profiles.isEmpty()) {
        Text(
            text = stringResource(R.string.sugg_no_active),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp)
        )
    } else {
        StackedAvatars(
            profiles = section.profiles,
            selectedPubkeys = selectedPubkeys,
            enabled = enabled,
            onTogglePubkey = onTogglePubkey
        )
    }
}
