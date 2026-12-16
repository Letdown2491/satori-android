package io.github.letdown2491.satori.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GppBad
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.Attestation
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.EventRepository.Trust
import io.github.letdown2491.satori.ui.theme.SatoriThemeColors
import io.github.letdown2491.satori.ui.util.appLocale
import io.github.letdown2491.satori.ui.util.compactAge
import io.github.letdown2491.satori.ui.util.fullDate

/*
 * Attestations (kind 31871, #81), read-only, as on desktop (D171) and the web: the issuer's
 * stated status in words and a shield, never color alone; whose claim it is and where they sit
 * in your network; the dates it is valid between; what it is about; and the issuer's reason,
 * which the card's normal content shows. Satori checks nothing, and the card says so.
 */

@Composable
private fun statusLabel(status: Attestation.Status, compromised: Boolean = false): String = stringResource(
    if (compromised) R.string.attestation_status_compromised else when (status) {
        Attestation.Status.VALID -> R.string.attestation_status_valid
        Attestation.Status.INVALID -> R.string.attestation_status_invalid
        Attestation.Status.REVOKED -> R.string.attestation_status_revoked
        Attestation.Status.VERIFYING -> R.string.attestation_status_verifying
        Attestation.Status.UNKNOWN -> R.string.attestation_status_unknown
    }
)

@Composable
private fun statusColor(status: Attestation.Status): Color = when (status) {
    Attestation.Status.VALID -> MaterialTheme.colorScheme.tertiary
    Attestation.Status.INVALID -> MaterialTheme.colorScheme.error
    Attestation.Status.VERIFYING -> SatoriThemeColors.paidColor
    Attestation.Status.REVOKED, Attestation.Status.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun statusIcon(status: Attestation.Status): ImageVector = when (status) {
    Attestation.Status.VALID -> Icons.Outlined.GppGood
    Attestation.Status.INVALID, Attestation.Status.REVOKED -> Icons.Outlined.GppBad
    Attestation.Status.VERIFYING, Attestation.Status.UNKNOWN -> Icons.Outlined.GppMaybe
}

/**
 * The chip's words for where someone sits in your network: only what the screen doesn't already
 * say. A follow shows on the Follow button and the follows feed, you on the claim line, and
 * Unknown is the graph declining to answer. Same as satori-core's `Verdict::chip`.
 */
@Composable
internal fun trustLabel(trust: Trust): String? = when (trust) {
    Trust.NETWORK -> stringResource(R.string.trust_in_network)
    Trust.OUTSIDE -> stringResource(R.string.trust_not_in_network)
    Trust.SELF, Trust.FOLLOW, Trust.UNKNOWN -> null
}

@Composable
internal fun TrustChip(label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

/**
 * The part of a post card above an attestation's reason. Inside a quote, the attested post is a
 * link rather than another quote, so attestations never nest.
 */
@Composable
internal fun AttestationSection(
    event: NostrEvent,
    authorName: String?,
    eventRepo: EventRepository?,
    isQuote: Boolean,
    onProfileClick: ((String) -> Unit)?,
    onNoteClick: ((String) -> Unit)?,
    noteActions: NoteActions?,
    quoteDepth: Int
) {
    val parsed = remember(event.id) { Attestation.parse(event) } ?: return
    val locale = appLocale()
    val status = parsed.status
    val color = statusColor(status)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Icon(statusIcon(status), contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.attestation_status, statusLabel(status, parsed.compromised)),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
    val trust = remember(event.pubkey, eventRepo) { eventRepo?.trustOf(event.pubkey) ?: Trust.UNKNOWN }
    val claim = when {
        trust == Trust.SELF -> stringResource(R.string.attestation_claim_yours)
        authorName != null -> stringResource(R.string.attestation_claim_named, authorName)
        else -> stringResource(R.string.attestation_claim_unnamed)
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.padding(top = 2.dp)
    ) {
        Text(
            text = claim,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterVertically)
        )
        trustLabel(trust)?.let { TrustChip(it) }
    }
    val from = parsed.validFrom?.let { fullDate(it, locale) }
    val to = parsed.validTo?.let { fullDate(it, locale) }
    val window = when {
        from != null && to != null -> stringResource(R.string.attestation_valid_between, from, to)
        from != null -> stringResource(R.string.attestation_valid_from, from)
        to != null -> stringResource(R.string.attestation_valid_until, to)
        else -> null
    }
    if (window != null) {
        Text(
            text = window,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
    // About a person: a lone `p`, or their profile's coordinate (`0:<key>:`).
    val person = parsed.target?.person
    if (person != null) {
        val profile = rememberProfile(eventRepo, person)
        val name = profile?.displayString ?: (person.take(8) + "…")
        Text(
            text = stringResource(R.string.attestation_about, name),
            style = MaterialTheme.typography.bodyMedium,
            color = SatoriThemeColors.linkColor,
            textDecoration = SatoriThemeColors.linkDecoration,
            modifier = Modifier
                .padding(top = 6.dp)
                .clickable(role = Role.Button, enabled = onProfileClick != null) {
                    onProfileClick?.invoke(person)
                }
        )
        return
    }
    when (val target = parsed.target) {
        // Shown above as "About …".
        is Attestation.Target.Person -> Unit
        is Attestation.Target.Event -> {
            if (isQuote || eventRepo == null) {
                AttestedLink { onNoteClick?.invoke(target.id) }
            } else {
                QuotedNote(
                    eventId = target.id,
                    eventRepo = eventRepo,
                    relayHints = listOfNotNull(target.relay),
                    onNoteClick = onNoteClick,
                    noteActions = noteActions,
                    quoteDepth = quoteDepth + 1
                )
            }
        }
        is Attestation.Target.Address -> {
            if (eventRepo == null) {
                AttestedLink(enabled = false) {}
            } else if (isQuote) {
                // Observed, so the link works once the post arrives.
                val found = rememberAddressableEvent(eventRepo, target.kind, target.author, target.d)
                AttestedLink(enabled = found != null) { found?.let { onNoteClick?.invoke(it.id) } }
            } else {
                QuotedAddressableNote(
                    kind = target.kind,
                    dTag = target.d,
                    author = target.author,
                    relayHints = listOfNotNull(target.relay),
                    eventRepo = eventRepo,
                    onNoteClick = onNoteClick,
                    onProfileClick = onProfileClick,
                    noteActions = noteActions,
                    quoteDepth = quoteDepth + 1,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        null -> Text(
            text = stringResource(R.string.attestation_no_target),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun AttestedLink(enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        text = stringResource(R.string.attestation_open_target),
        style = MaterialTheme.typography.bodyMedium,
        color = SatoriThemeColors.linkColor,
        textDecoration = SatoriThemeColors.linkDecoration,
        modifier = Modifier
            .padding(top = 4.dp)
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
    )
}

/** Rows the panel shows from your network, and from everyone else once opened. */
private const val NETWORK_ROWS = 3
private const val OTHER_ROWS = 5

/**
 * What people say about someone, on their profile under the about text (#81). Those in your
 * network first, the rest folded behind "N more from others": unknown never reads as outside.
 * Shows nothing when no one has said anything.
 */
@Composable
internal fun AttestationPanel(
    subjectName: String,
    subject: String,
    me: String?,
    attestations: List<NostrEvent>,
    eventRepo: EventRepository,
    onOpen: (String) -> Unit,
    onChangeVouch: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    if (attestations.isEmpty()) return
    // Your own word on them is its own line, first, and doesn't count toward the title.
    val mine = remember(attestations, me) { me?.let { Attestation.vouchState(attestations, it, subject) } }
    val (network, others) = remember(attestations, mine) {
        attestations
            .filterNot { ev ->
                mine != null && ev.pubkey == me && Attestation.parse(ev)?.target?.person == subject
            }
            .partition { eventRepo.trustOf(it.pubkey) in setOf(Trust.SELF, Trust.FOLLOW, Trust.NETWORK) }
    }
    val sum = remember(network) { Attestation.summary(network) }
    val main = when {
        sum.attestations == 0 && sum.withdrew + sum.compromised > 0 ->
            stringResource(R.string.attestation_panel_none, subjectName)
        sum.attestations == 0 -> stringResource(R.string.attestation_panel_title, subjectName)
        sum.allValid -> pluralStringResource(R.plurals.attestation_panel_vouch, sum.people, sum.people, subjectName)
        else -> pluralStringResource(R.plurals.attestation_panel_count, sum.attestations, sum.attestations, subjectName)
    }
    val compromisedPart = if (sum.compromised > 0) {
        pluralStringResource(R.plurals.attestation_panel_compromised, sum.compromised, sum.compromised)
    } else null
    val withdrewPart = if (sum.withdrew > 0) {
        pluralStringResource(R.plurals.attestation_panel_withdrew, sum.withdrew, sum.withdrew)
    } else null
    val title = listOfNotNull(main, compromisedPart, withdrewPart).joinToString(" · ")
    var showOthers by rememberSaveable { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                Icon(
                    Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = stringResource(R.string.attestation_panel_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (mine != null) {
                val line = when (mine) {
                    Attestation.Vouch.VOUCH -> stringResource(R.string.vouch_mine_vouch, subjectName)
                    Attestation.Vouch.WITHDRAW -> stringResource(R.string.vouch_mine_withdrawn, subjectName)
                    Attestation.Vouch.COMPROMISED -> stringResource(R.string.vouch_mine_compromised, subjectName)
                }
                PanelLine(
                    text = line,
                    action = onChangeVouch?.let { stringResource(R.string.vouch_change) },
                    modifier = if (onChangeVouch != null) {
                        Modifier.clickable(role = Role.Button, onClick = onChangeVouch)
                    } else Modifier
                )
            }
            network.take(NETWORK_ROWS).forEach { AttestationRow(it, eventRepo, onOpen) }
            if (network.size > NETWORK_ROWS) {
                PanelLine(
                    text = pluralStringResource(
                        R.plurals.attestation_panel_more_network,
                        network.size - NETWORK_ROWS,
                        network.size - NETWORK_ROWS
                    )
                )
            }
            if (others.isNotEmpty()) {
                val toggle = stringResource(if (showOthers) R.string.btn_hide else R.string.thread_tap_to_show)
                val expanded = stringResource(R.string.cd_expanded)
                val collapsed = stringResource(R.string.cd_collapsed)
                PanelLine(
                    text = pluralStringResource(R.plurals.attestation_panel_more_others, others.size, others.size),
                    action = toggle,
                    modifier = Modifier
                        .clickable(role = Role.Button) { showOthers = !showOthers }
                        .semantics { stateDescription = if (showOthers) expanded else collapsed }
                )
                if (showOthers) others.take(OTHER_ROWS).forEach { AttestationRow(it, eventRepo, onOpen) }
            }
        }
    }
}

@Composable
private fun PanelLine(text: String, modifier: Modifier = Modifier, action: String? = null) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outline, thickness = 1.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        if (action != null) {
            Text(text = action, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun AttestationRow(event: NostrEvent, eventRepo: EventRepository, onOpen: (String) -> Unit) {
    val parsed = remember(event.id) { Attestation.parse(event) } ?: return
    val profile = rememberProfile(eventRepo, event.pubkey)
    val name = profile?.displayString ?: (event.pubkey.take(8) + "…")
    val locale = appLocale()
    val trust = remember(event.pubkey) { eventRepo.trustOf(event.pubkey) }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline, thickness = 1.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { onOpen(event.id) }
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            Text(
                statusLabel(parsed.status, parsed.compromised),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = statusColor(parsed.status),
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            Text(
                compactAge(event.created_at, locale),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            trustLabel(trust)?.let { TrustChip(it) }
        }
        if (parsed.note.isNotEmpty()) {
            Text(
                parsed.note,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Vouch for someone, withdraw it, or say their key was compromised (#81). Saying a key was
 * compromised asks once more: it's a public claim that apps like Nevermore turn into a warning.
 * [onSend] gets what to publish and the optional reason.
 */
@Composable
internal fun VouchDialog(
    name: String,
    current: Attestation.Vouch?,
    onSend: (Attestation.Vouch, String) -> Unit,
    onDismiss: () -> Unit
) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    var reason by rememberSaveable { mutableStateOf("") }
    val title: String
    val hint: String
    val placeholder: String
    when {
        confirming -> {
            title = stringResource(R.string.vouch_title_confirm, name)
            hint = stringResource(R.string.vouch_hint_confirm)
            placeholder = stringResource(R.string.vouch_placeholder_confirm)
        }
        current == Attestation.Vouch.VOUCH -> {
            title = stringResource(R.string.vouch_title_change, name)
            hint = stringResource(R.string.vouch_hint_change)
            placeholder = stringResource(R.string.vouch_placeholder_change)
        }
        current == Attestation.Vouch.COMPROMISED -> {
            title = stringResource(R.string.vouch_title_compromised_now, name)
            hint = stringResource(R.string.vouch_hint_compromised_now)
            placeholder = stringResource(R.string.vouch_placeholder_why)
        }
        else -> {
            title = stringResource(R.string.vouch_title_new, name)
            hint = stringResource(R.string.vouch_hint_new)
            placeholder = stringResource(R.string.vouch_placeholder_new)
        }
    }
    val (primaryLabel, primary) = when {
        confirming -> stringResource(R.string.vouch_btn_compromised) to Attestation.Vouch.COMPROMISED
        current == Attestation.Vouch.VOUCH -> stringResource(R.string.vouch_btn_withdraw) to Attestation.Vouch.WITHDRAW
        else -> stringResource(R.string.vouch_btn_vouch) to Attestation.Vouch.VOUCH
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(hint, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text(stringResource(R.string.vouch_reason_label)) },
                    placeholder = { Text(placeholder) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                if (current == Attestation.Vouch.COMPROMISED && !confirming) {
                    TextButton(onClick = { onSend(Attestation.Vouch.WITHDRAW, reason) }) {
                        Text(stringResource(R.string.vouch_btn_take_back))
                    }
                }
                if (!confirming && current != Attestation.Vouch.COMPROMISED) {
                    Text(
                        text = stringResource(R.string.vouch_link_compromised),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SatoriThemeColors.linkColor,
                        textDecoration = SatoriThemeColors.linkDecoration,
                        modifier = Modifier
                            .clickable(role = Role.Button) { confirming = true }
                            .padding(vertical = 4.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSend(primary, reason) }) { Text(primaryLabel) }
        },
        dismissButton = {
            TextButton(onClick = { if (confirming) confirming = false else onDismiss() }) {
                Text(stringResource(if (confirming) R.string.cd_back else R.string.btn_cancel))
            }
        }
    )
}
