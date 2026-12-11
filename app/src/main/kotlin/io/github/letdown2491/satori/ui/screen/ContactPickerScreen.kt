package io.github.letdown2491.satori.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.ProfileData
import io.github.letdown2491.satori.repo.ContactRepository
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.ui.component.OutlinedTextField
import io.github.letdown2491.satori.ui.component.ProfilePicture
import io.github.letdown2491.satori.ui.component.TopAppBar
import io.github.letdown2491.satori.ui.component.rememberProfile
import io.github.letdown2491.satori.viewmodel.ContactQuery
import io.github.letdown2491.satori.viewmodel.DmListViewModel
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactPickerScreen(
    viewModel: DmListViewModel,
    eventRepo: EventRepository,
    contactRepo: ContactRepository,
    onBack: () -> Unit,
    onConfirm: (conversationKey: String) -> Unit,
    myPubkey: String,
    /** Finds profiles on the Search tab's relays. */
    searchProfiles: suspend (String) -> List<ProfileData> = { emptyList() },
    /** Looks up the public key of a NIP-05 address, or null if there isn't one. */
    resolveAddress: suspend (String) -> String? = { null }
) {
    val followList by contactRepo.followList.collectAsState()
    val selected by viewModel.selectedContacts.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val parsed = remember(query) { ContactQuery.parse(query) }
    val followed = remember(followList) { followList.mapTo(HashSet()) { it.pubkey } }

    val filteredFollows = remember(followList, parsed) {
        when (parsed) {
            ContactQuery.Empty, ContactQuery.BadKey -> followList.map { it.pubkey }
            is ContactQuery.Key -> followList.map { it.pubkey }.filter { it == parsed.pubkey }
            is ContactQuery.Address -> followList.map { it.pubkey }.filter {
                eventRepo.getProfileData(it)?.nip05?.lowercase()?.removePrefix("_@") == parsed.identifier.removePrefix("_@")
            }
            is ContactQuery.Text -> {
                val q = parsed.text.lowercase()
                followList.map { it.pubkey }.filter { pubkey ->
                    val profile = eventRepo.getProfileData(pubkey)
                    profile?.displayString?.lowercase()?.contains(q) == true ||
                        profile?.nip05?.lowercase()?.contains(q) == true
                }
            }
        }
    }

    // People found beyond the follow list: a pasted key, a looked-up address or a profile search.
    var others by remember { mutableStateOf<List<String>>(emptyList()) }
    var otherHints by remember { mutableStateOf<List<String>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var notFound by remember { mutableStateOf(false) }
    LaunchedEffect(parsed) {
        others = emptyList()
        otherHints = emptyList()
        notFound = false
        searching = false
        when (parsed) {
            is ContactQuery.Key -> {
                if (parsed.pubkey != myPubkey) others = listOf(parsed.pubkey)
                otherHints = parsed.relayHints
            }
            is ContactQuery.Address -> {
                delay(400)
                searching = true
                val pubkey = resolveAddress(parsed.identifier)
                searching = false
                if (pubkey == null) notFound = true
                else if (pubkey != myPubkey) others = listOf(pubkey)
            }
            is ContactQuery.Text -> {
                if (parsed.text.length < 2) return@LaunchedEffect
                delay(400)
                searching = true
                others = searchProfiles(parsed.text).map { it.pubkey }.filter { it != myPubkey }
                searching = false
            }
            else -> {}
        }
    }

    val selectedOthers = selected.filter { it !in followed }
    val moreOthers = others.filter { it !in followed && it !in selected }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.new_group_dm)) },
                navigationIcon = {
                    IconButton(onClick = {
                        viewModel.clearContactSelection()
                        onBack()
                    }) {
                        Icon(painterResource(R.drawable.ic_satori_back), contentDescription = stringResource(R.string.cd_back))
                    }
                }
            )
        },
        bottomBar = {
            if (selected.isNotEmpty()) {
                Button(
                    onClick = {
                        val convKey = viewModel.createGroupConversation(selected.toList(), myPubkey)
                        viewModel.clearContactSelection()
                        onConfirm(convKey)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentWidth()
                        .padding(16.dp)
                ) {
                    Text(pluralStringResource(R.plurals.contact_start_group_dm, selected.size, selected.size))
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 64.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.picker_placeholder)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            val status = when {
                parsed == ContactQuery.BadKey -> stringResource(R.string.picker_bad_key)
                notFound -> stringResource(R.string.picker_address_not_found)
                searching -> stringResource(R.string.picker_searching)
                parsed == ContactQuery.Empty && followList.isEmpty() && selected.isEmpty() ->
                    stringResource(R.string.picker_hint_no_follows)
                parsed is ContactQuery.Text && parsed.text.length >= 2 && filteredFollows.isEmpty() &&
                    moreOthers.isEmpty() && selectedOthers.isEmpty() -> stringResource(R.string.picker_no_results)
                else -> null
            }
            if (status != null) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
            }
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(items = selectedOthers, key = { "sel_$it" }) { pubkey ->
                    PersonRow(eventRepo, pubkey, emptyList(), selected = true) { viewModel.toggleContactSelection(pubkey) }
                }
                items(items = filteredFollows, key = { it }) { pubkey ->
                    PersonRow(eventRepo, pubkey, emptyList(), selected = pubkey in selected) { viewModel.toggleContactSelection(pubkey) }
                }
                if (moreOthers.isNotEmpty()) {
                    item(key = "more_header") {
                        Text(
                            text = stringResource(R.string.picker_more_people),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                        )
                    }
                    items(items = moreOthers, key = { "more_$it" }) { pubkey ->
                        PersonRow(eventRepo, pubkey, otherHints, selected = false) { viewModel.toggleContactSelection(pubkey) }
                    }
                }
            }
        } // end Column
    }
}

@Composable
private fun PersonRow(
    eventRepo: EventRepository,
    pubkey: String,
    relayHints: List<String>,
    selected: Boolean,
    onToggle: () -> Unit
) {
    val profile = rememberProfile(eventRepo, pubkey, relayHints)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        Spacer(Modifier.width(12.dp))
        ProfilePicture(url = profile?.picture, size = 40)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = profile?.displayString ?: pubkey.take(8) + "..." + pubkey.takeLast(4),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (profile?.nip05 != null) {
                Text(
                    text = profile.nip05,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
