package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.uiText
import io.github.letdown2491.satori.ui.util.uiTextOr
import kotlinx.coroutines.CancellationException
import io.github.letdown2491.satori.util.PickedFile
import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.repo.BlossomRepository
import io.github.letdown2491.satori.repo.EditResult
import io.github.letdown2491.satori.repo.EventRepository
import io.github.letdown2491.satori.repo.NewContent
import io.github.letdown2491.satori.repo.Replacement
import io.github.letdown2491.satori.repo.ReplaceableEventEditor
import io.github.letdown2491.satori.repo.ReplaceableEventSaver
import io.github.letdown2491.satori.repo.KeyRepository
import io.github.letdown2491.satori.ui.util.GifToMp4Converter
import io.github.letdown2491.satori.ui.util.MediaCompressor
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class ProfileViewModel(app: Application) : AndroidViewModel(app) {
    private val keyRepo = KeyRepository(app)
    private val blossomRepo = BlossomRepository(app, keyRepo.getPubkeyHex())

    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name

    private val _about = MutableStateFlow("")
    val about: StateFlow<String> = _about

    private val _picture = MutableStateFlow("")
    val picture: StateFlow<String> = _picture

    private val _nip05 = MutableStateFlow("")
    val nip05: StateFlow<String> = _nip05

    private val _banner = MutableStateFlow("")
    val banner: StateFlow<String> = _banner

    private val _lud16 = MutableStateFlow("")
    val lud16: StateFlow<String> = _lud16

    private val _publishing = MutableStateFlow(false)
    val publishing: StateFlow<Boolean> = _publishing

    private val _error = MutableStateFlow<UiText?>(null)
    val error: StateFlow<UiText?> = _error

    fun updateName(value: String) { _name.value = value }
    fun updateAbout(value: String) { _about.value = value }
    fun updatePicture(value: String) { _picture.value = value }
    fun updateNip05(value: String) { _nip05.value = value }
    fun updateBanner(value: String) { _banner.value = value }
    fun updateLud16(value: String) { _lud16.value = value }

    private val _uploading = MutableStateFlow<String?>(null)
    val uploading: StateFlow<String?> = _uploading

    private var refreshJob: Job? = null

    fun uploadImage(contentResolver: ContentResolver, uri: Uri, target: ImageTarget, signer: NostrSigner? = null) {
        viewModelScope.launch {
            try {
                _uploading.value = when (target) {
                    ImageTarget.PICTURE -> "Uploading avatar..."
                    ImageTarget.BANNER -> "Uploading banner..."
                }
                val picked = PickedFile.read(contentResolver, uri)
                val raw = picked.bytes
                val srcMime = picked.mime
                val (bytes, mime, ext) = when {
                    srcMime == "image/gif" -> GifToMp4Converter.convert(raw, getApplication())
                    srcMime.startsWith("image/") -> MediaCompressor.compressForProfile(raw, srcMime).asTriple()
                    else -> Triple(raw, srcMime, picked.ext)
                }
                val url = blossomRepo.uploadMedia(bytes, mime, ext, signer)
                when (target) {
                    ImageTarget.PICTURE -> _picture.value = url
                    ImageTarget.BANNER -> _banner.value = url
                }
                _uploading.value = null
            } catch (e: CancellationException) {
                _uploading.value = null
                throw e
            } catch (e: Exception) {
                _error.value = uiText(R.string.upload_failed_reason, e.message.orEmpty())
                _uploading.value = null
            }
        }
    }

    enum class ImageTarget { PICTURE, BANNER }

    fun loadCurrentProfile(eventRepo: EventRepository, relayPool: RelayPool? = null) {
        val pubkeyHex = keyRepo.identity.pubkeyHex ?: return
        eventRepoRef = eventRepo
        // Opening the form starts a new edit
        shown = emptyMap()
        fields.values.forEach { it.value = "" }
        eventRepo.getProfileData(pubkeyHex)?.let(::show)

        // Request fresh profile from relays
        if (relayPool == null) return
        val subId = "editprofile"
        relayPool.closeOnAllRelays(subId)
        val filter = Filter(kinds = listOf(0), authors = listOf(pubkeyHex), limit = 1)
        relayPool.sendToAll(ClientMessage.req(subId, filter))

        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            relayPool.relayEvents.collect { (event, _, subscriptionId) ->
                if (subscriptionId != subId) return@collect
                if (event.kind == 0 && event.pubkey == pubkeyHex) {
                    eventRepo.addEvent(event)
                    eventRepo.getProfileData(pubkeyHex)?.let(::show)
                }
            }
        }
    }

    /** Publishes only the fields the user changed. [onSaved] runs once a relay accepts it. */
    fun publishProfile(saver: ReplaceableEventSaver, editor: ReplaceableEventEditor, signer: NostrSigner?, onSaved: () -> Unit) {
        if (signer == null) {
            _error.value = uiText(R.string.read_only_account)
            return
        }
        val changed = fields.filter { (key, field) -> field.value != shown[key].orEmpty() }
            .mapValues { it.value.value }
        _publishing.value = true
        saver.launch {
            val result = editor.edit(signer, 0, create = true) { current ->
                if (changed.isEmpty()) return@edit null
                val content = current.event?.content?.let { Json.parseToJsonElement(it).jsonObject }.orEmpty().toMutableMap()
                for ((key, value) in changed) {
                    val names = if (key == "name") listOf("name", "display_name") else listOf(key)
                    for (name in names) {
                        if (value.isBlank()) content.remove(name) else content[name] = JsonPrimitive(value)
                    }
                }
                Replacement(current.tags, NewContent.Plain(JsonObject(content).toString()))
            }
            if (result is EditResult.Saved || result is EditResult.Unchanged) {
                (result as? EditResult.Saved)?.let { eventRepoRef?.addEvent(it.event) }
                shown = fields.mapValues { it.value.value }
                onSaved()
            }
            saver.report(result)
        }.invokeOnCompletion { _publishing.value = false }
    }

    private val fields by lazy {
        mapOf("name" to _name, "about" to _about, "picture" to _picture,
            "nip05" to _nip05, "banner" to _banner, "lud16" to _lud16)
    }

    /** What the form showed before the user's changes. */
    private var shown: Map<String, String> = emptyMap()
    private var eventRepoRef: EventRepository? = null

    /** Updates the form from a loaded profile, without replacing anything the user has typed. */
    private fun show(profile: io.github.letdown2491.satori.nostr.ProfileData) {
        val loaded = mapOf(
            "name" to (profile.displayName?.ifBlank { null } ?: profile.name.orEmpty()),
            "about" to profile.about.orEmpty(), "picture" to profile.picture.orEmpty(),
            "nip05" to profile.nip05.orEmpty(), "banner" to profile.banner.orEmpty(),
            "lud16" to profile.lud16.orEmpty()
        )
        val untouched = fields.filter { (key, field) -> field.value == shown[key].orEmpty() }
        for ((key, field) in untouched) field.value = loaded.getValue(key)
        shown = shown + loaded.filterKeys { it in untouched }
    }
}
