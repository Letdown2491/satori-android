package io.github.letdown2491.satori.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.Nip51
import io.github.letdown2491.satori.nostr.Nip65
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.relay.LocalRelayConfig
import io.github.letdown2491.satori.relay.LocalRelayWritePolicy
import io.github.letdown2491.satori.relay.RelayConfig
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.relay.RelaySetType
import io.github.letdown2491.satori.nostr.TagEdits
import io.github.letdown2491.satori.repo.EditResult
import io.github.letdown2491.satori.repo.KeyRepository
import io.github.letdown2491.satori.repo.ListDrafts
import io.github.letdown2491.satori.repo.Replacement
import io.github.letdown2491.satori.repo.ReplaceableEventEditor
import io.github.letdown2491.satori.repo.ReplaceableEventSaver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class RelayViewModel(app: Application) : AndroidViewModel(app) {
    private val keyRepo = KeyRepository(app)
    var relayPool: RelayPool? = null

    private val _selectedTab = MutableStateFlow(RelaySetType.GENERAL)
    val selectedTab: StateFlow<RelaySetType> = _selectedTab

    val relays: StateFlow<List<RelayConfig>> = keyRepo.relaysFlow
    val dmRelays: StateFlow<List<String>> = keyRepo.dmRelaysFlow
    val searchRelays: StateFlow<List<String>> = keyRepo.searchRelaysFlow
    val blockedRelays: StateFlow<List<String>> = keyRepo.blockedRelaysFlow
    val localRelay: StateFlow<LocalRelayConfig?> = keyRepo.localRelayFlow

    /** Re-point prefs at the current user's file so flows pick up their relay data. */
    fun reload() {
        keyRepo.reloadPrefs(keyRepo.getPubkeyHex())
        refreshDraft()
    }

    private val _newRelayUrl = MutableStateFlow("")
    val newRelayUrl: StateFlow<String> = _newRelayUrl

    /** Why the typed address couldn't be added, as a string resource, or null. */
    private val _addError = MutableStateFlow<Int?>(null)
    val addError: StateFlow<Int?> = _addError

    /** Whether the selected tab has changes that aren't published yet. */
    private val _hasDraft = MutableStateFlow(false)
    val hasDraft: StateFlow<Boolean> = _hasDraft

    private fun refreshDraft() {
        val tab = _selectedTab.value
        _hasDraft.value = tab != RelaySetType.LOCAL && drafts.hasDraft(tab.eventKind)
    }

    fun selectTab(tab: RelaySetType) {
        _selectedTab.value = tab
        _newRelayUrl.value = ""
        _addError.value = null
        refreshDraft()
    }

    fun updateNewRelayUrl(value: String) {
        _newRelayUrl.value = value
        _addError.value = null
    }

    /** Adds the typed address, or says why it can't. The typed text stays when it can't. */
    fun addRelay(): Boolean {
        val tab = _selectedTab.value
        val typed = _newRelayUrl.value.trim().trimEnd('/')
        if (typed.isBlank()) return false

        if (tab == RelaySetType.LOCAL) {
            if (!RelayConfig.isLocalRelayUrl(typed)) return fail(R.string.relay_add_not_local)
            if (localRelay.value != null) return false
            keyRepo.saveLocalRelay(LocalRelayConfig(typed))
        } else {
            val url = RelayConfig.normalizeInput(typed)
            when (RelayConfig.rejection(url)) {
                RelayConfig.Companion.Rejection.NOT_WSS -> return fail(R.string.relay_add_not_wss)
                RelayConfig.Companion.Rejection.HAS_PORT -> return fail(R.string.relay_add_has_port)
                RelayConfig.Companion.Rejection.PRIVATE_HOST -> return fail(R.string.relay_add_private_host)
                null -> {}
            }
            val already = when (tab) {
                RelaySetType.GENERAL -> relays.value.any { it.url == url }
                RelaySetType.DM -> url in dmRelays.value
                RelaySetType.SEARCH -> url in searchRelays.value
                RelaySetType.BLOCKED -> url in blockedRelays.value
                RelaySetType.LOCAL -> false
            }
            if (already) return fail(R.string.relay_add_duplicate)
            // Only start a draft once the list really changes.
            beginDraft()
            when (tab) {
                RelaySetType.GENERAL -> keyRepo.saveRelays(relays.value + RelayConfig(url))
                RelaySetType.DM -> keyRepo.saveDmRelays(dmRelays.value + url)
                RelaySetType.SEARCH -> keyRepo.saveSearchRelays(searchRelays.value + url)
                RelaySetType.BLOCKED -> {
                    val updated = blockedRelays.value + url
                    keyRepo.saveBlockedRelays(updated)
                    relayPool?.updateBlockedUrls(updated)
                }
                RelaySetType.LOCAL -> {}
            }
        }
        _newRelayUrl.value = ""
        _addError.value = null
        return true
    }

    private fun fail(message: Int): Boolean {
        _addError.value = message
        return false
    }

    /**
     * Drops the selected tab's unpublished changes and shows the published list again: the newest
     * one that arrived while there were changes, or else the list as it was before them.
     */
    fun discardDraft() {
        val tab = _selectedTab.value
        if (tab == RelaySetType.LOCAL || _publishing.value) return
        val drafts = drafts
        val published = drafts.published(tab.eventKind)
        val before = drafts.shown(tab.eventKind)
        drafts.clear(tab.eventKind)
        when {
            published != null -> showPublished(tab, published)
            before != null -> showTags(tab, before)
        }
        if (tab == RelaySetType.DM) relayPool?.updateDmRelays(dmRelays.value)
        refreshDraft()
    }

    private fun showTags(tab: RelaySetType, tags: List<List<String>>) {
        val event = NostrEvent(id = "", pubkey = "", created_at = 0L, kind = tab.eventKind, tags = tags, content = "", sig = "")
        showPublished(tab, event)
    }

    fun removeRelay(url: String) {
        beginDraft()
        when (_selectedTab.value) {
            RelaySetType.GENERAL -> {
                keyRepo.saveRelays(relays.value.filter { it.url != url })
            }
            RelaySetType.DM -> {
                keyRepo.saveDmRelays(dmRelays.value.filter { it != url })
            }
            RelaySetType.SEARCH -> {
                keyRepo.saveSearchRelays(searchRelays.value.filter { it != url })
            }
            RelaySetType.BLOCKED -> {
                val updated = blockedRelays.value.filter { it != url }
                keyRepo.saveBlockedRelays(updated)
                relayPool?.updateBlockedUrls(updated)
            }
            RelaySetType.LOCAL -> {
                keyRepo.saveLocalRelay(null)
            }
        }
    }

    fun toggleRead(url: String) {
        beginDraft()
        val updated = relays.value.map {
            if (it.url == url) it.copy(read = !it.read) else it
        }
        keyRepo.saveRelays(updated)
    }

    fun toggleWrite(url: String) {
        beginDraft()
        val updated = relays.value.map {
            if (it.url == url) it.copy(write = !it.write) else it
        }
        keyRepo.saveRelays(updated)
    }

    fun toggleAuth(url: String) {
        val updated = relays.value.map {
            if (it.url == url) it.copy(auth = !it.auth) else it
        }
        keyRepo.saveRelays(updated)
    }

    fun toggleLocalRelayEnabled() {
        val current = localRelay.value ?: return
        keyRepo.saveLocalRelay(current.copy(enabled = !current.enabled))
    }

    fun updateLocalRelayPolicy(writePolicy: LocalRelayWritePolicy) {
        val current = localRelay.value ?: return
        keyRepo.saveLocalRelay(current.copy(writePolicy = writePolicy))
    }

    fun updateLocalRelayKinds(kinds: Set<Int>) {
        val current = localRelay.value ?: return
        keyRepo.saveLocalRelay(current.copy(kinds = kinds))
    }

    private val drafts get() = ListDrafts(getApplication(), keyRepo.getPubkeyHex())

    private fun shownTags(tab: RelaySetType): List<List<String>> = when (tab) {
        RelaySetType.GENERAL -> Nip65.buildRelayTags(relays.value)
        RelaySetType.DM -> Nip51.buildRelaySetTags(dmRelays.value)
        RelaySetType.SEARCH -> Nip51.buildRelaySetTags(searchRelays.value)
        RelaySetType.BLOCKED -> Nip51.buildRelaySetTags(blockedRelays.value)
        RelaySetType.LOCAL -> emptyList()
    }

    /** Call before changing a list, so publishing sends only the user's changes. */
    private fun beginDraft() {
        val tab = _selectedTab.value
        if (tab != RelaySetType.LOCAL) drafts.begin(tab.eventKind, shownTags(tab))
        refreshDraft()
    }

    private val _publishing = MutableStateFlow(false)
    val publishing: StateFlow<Boolean> = _publishing

    fun publishRelayList(
        editor: ReplaceableEventEditor,
        saver: ReplaceableEventSaver,
        signer: NostrSigner?,
        onSaved: () -> Unit
    ) {
        val tab = _selectedTab.value
        if (signer == null || tab == RelaySetType.LOCAL || _publishing.value) return
        // Never publish the account's relays with another key
        if (!keyRepo.identity.ownsAccountSettings(signer.pubkeyHex)) return
        val drafts = drafts
        val chosen = shownTags(tab)
        val before = drafts.shown(tab.eventKind) ?: chosen
        _publishing.value = true
        saver.launch {
            val result = editor.edit(signer, tab.eventKind, create = true) { current ->
                // With nothing published, the user is choosing to publish the list they see.
                if (current.event == null) Replacement(chosen)
                else TagEdits.applyChanges(current, before, chosen)
            }
            val published = when (result) {
                is EditResult.Saved -> result.event
                is EditResult.Unchanged -> result.event
                else -> null
            }
            if (published != null && keyRepo.getPubkeyHex() == signer.pubkeyHex && shownTags(tab) == chosen) {
                drafts.clear(tab.eventKind)
                showPublished(tab, published)
                refreshDraft()
                onSaved()
            }
            saver.report(result)
        }.invokeOnCompletion { _publishing.value = false }
    }

    private fun showPublished(tab: RelaySetType, event: NostrEvent) {
        when (tab) {
            RelaySetType.GENERAL -> {
                val auth = relays.value.associate { it.url to it.auth }
                keyRepo.saveRelays(Nip65.parseRelayList(event).map { it.copy(auth = auth[it.url] ?: it.auth) })
            }
            RelaySetType.DM -> keyRepo.saveDmRelays(Nip51.parseRelaySet(event))
            RelaySetType.SEARCH -> keyRepo.saveSearchRelays(Nip51.parseRelaySet(event))
            RelaySetType.BLOCKED -> {
                val urls = Nip51.parseRelaySet(event)
                keyRepo.saveBlockedRelays(urls)
                relayPool?.updateBlockedUrls(urls)
            }
            RelaySetType.LOCAL -> {}
        }
    }
}
