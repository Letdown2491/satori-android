package io.github.letdown2491.satori.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.Blossom
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.repo.BlossomRepository
import io.github.letdown2491.satori.nostr.TagEdits
import io.github.letdown2491.satori.repo.EditResult
import io.github.letdown2491.satori.repo.KeyRepository
import io.github.letdown2491.satori.repo.ListDrafts
import io.github.letdown2491.satori.repo.Replacement
import io.github.letdown2491.satori.repo.ReplaceableEventEditor
import io.github.letdown2491.satori.repo.ReplaceableEventSaver
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.uiText
import io.github.letdown2491.satori.ui.util.uiTextOr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class BlossomServersViewModel(app: Application) : AndroidViewModel(app) {
    private val keyRepo = KeyRepository(app)
    val blossomRepo = BlossomRepository(app, keyRepo.getPubkeyHex())

    val servers: StateFlow<List<String>> = blossomRepo.servers

    private val _newServerUrl = MutableStateFlow("")
    val newServerUrl: StateFlow<String> = _newServerUrl

    private val _error = MutableStateFlow<UiText?>(null)
    val error: StateFlow<UiText?> = _error

    private val _published = MutableStateFlow(false)
    val published: StateFlow<Boolean> = _published

    /** Re-point prefs at the current user's file so flows pick up their server data. */
    fun reload() {
        blossomRepo.reload(keyRepo.getPubkeyHex())
    }

    fun refreshServers() {
        blossomRepo.refreshFromPrefs()
    }

    fun updateNewServerUrl(url: String) {
        _newServerUrl.value = url
    }

    fun addServer() {
        val raw = _newServerUrl.value.trim().trimEnd('/')
        if (raw.isBlank()) return
        if (raw.startsWith("http://")) {
            _error.value = uiText(R.string.blossom_err_https)
            return
        }
        val url = if (raw.startsWith("https://")) raw else "https://$raw"
        val current = servers.value.toMutableList()
        if (current.contains(url)) {
            _error.value = uiText(R.string.blossom_err_duplicate)
            return
        }
        current.add(url)
        saveDraft(current)
        _newServerUrl.value = ""
        _error.value = null
    }

    fun removeServer(url: String) {
        val current = servers.value.toMutableList()
        current.remove(url)
        saveDraft(current)
    }

    fun moveServer(from: Int, to: Int) {
        val current = servers.value.toMutableList()
        if (from !in current.indices || to !in current.indices) return
        val item = current.removeAt(from)
        current.add(to, item)
        saveDraft(current)
    }

    private val drafts get() = ListDrafts(getApplication(), keyRepo.getPubkeyHex())

    private fun saveDraft(updated: List<String>) {
        drafts.begin(Blossom.KIND_SERVER_LIST, Blossom.buildServerListTags(servers.value))
        blossomRepo.saveBlossomServers(updated)
        _published.value = false
    }

    fun publishServerList(editor: ReplaceableEventEditor, saver: ReplaceableEventSaver, signer: NostrSigner?) {
        // Never publish the account's servers with another key
        if (signer == null || !keyRepo.identity.ownsAccountSettings(signer.pubkeyHex)) return
        val drafts = drafts
        val chosen = Blossom.buildServerListTags(servers.value)
        val before = drafts.shown(Blossom.KIND_SERVER_LIST) ?: chosen
        _published.value = false
        saver.launch {
            val result = editor.edit(signer, Blossom.KIND_SERVER_LIST, create = true) { current ->
                if (current.event == null) Replacement(chosen)
                else TagEdits.applyOrderedChanges(current, before, chosen)
            }
            val published = when (result) {
                is EditResult.Saved -> result.event
                is EditResult.Unchanged -> result.event
                else -> null
            }
            if (published != null && keyRepo.getPubkeyHex() == signer.pubkeyHex &&
                Blossom.buildServerListTags(servers.value) == chosen) {
                drafts.clear(Blossom.KIND_SERVER_LIST)
                blossomRepo.updateFromEvent(published)
                _published.value = true
            }
            saver.report(result)
        }
    }
}
