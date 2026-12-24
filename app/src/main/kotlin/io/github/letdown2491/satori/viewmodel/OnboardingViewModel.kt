package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.uiText
import kotlinx.coroutines.CancellationException
import io.github.letdown2491.satori.util.CleanMedia
import io.github.letdown2491.satori.util.PickedFile
import io.github.letdown2491.satori.util.uploadFailure
import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.Keys
import io.github.letdown2491.satori.nostr.Nip65
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.nostr.ProfileData
import io.github.letdown2491.satori.nostr.toHex
import io.github.letdown2491.satori.relay.OnboardingPhase
import io.github.letdown2491.satori.relay.RelayConfig
import io.github.letdown2491.satori.relay.RelayPool
import io.github.letdown2491.satori.relay.RelayProber
import io.github.letdown2491.satori.repo.BlossomRepository
import io.github.letdown2491.satori.repo.ContactRepository
import io.github.letdown2491.satori.repo.EditResult
import io.github.letdown2491.satori.repo.KeyRepository
import io.github.letdown2491.satori.repo.NewContent
import io.github.letdown2491.satori.repo.Replacement
import io.github.letdown2491.satori.repo.ReplaceableEventEditor
import io.github.letdown2491.satori.repo.ReplaceableEventSaver
import io.github.letdown2491.satori.nostr.TagEdits
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

data class SuggestionSection(
    val profiles: List<ProfileData> = emptyList(),
    val isLoading: Boolean = true
)

enum class SectionType { ACTIVE_NOW, CREATORS }

class OnboardingViewModel(app: Application) : AndroidViewModel(app) {
    private val keyRepo = KeyRepository(app)
    private val blossomRepo = BlossomRepository(app)

    // Relay discovery state (background)
    private val _phase = MutableStateFlow(OnboardingPhase.DISCOVERING)
    val phase: StateFlow<OnboardingPhase> = _phase

    private val _discoveredRelays = MutableStateFlow<List<RelayConfig>?>(null)
    val discoveredRelays: StateFlow<List<RelayConfig>?> = _discoveredRelays

    private val _probingUrl = MutableStateFlow<String?>(null)
    val probingUrl: StateFlow<String?> = _probingUrl

    // Profile form state (foreground)
    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name

    private val _about = MutableStateFlow("")
    val about: StateFlow<String> = _about

    private val _picture = MutableStateFlow("")
    val picture: StateFlow<String> = _picture

    /** True while the profile picture uploads. */
    private val _uploading = MutableStateFlow(false)
    val uploading: StateFlow<Boolean> = _uploading

    private val _publishing = MutableStateFlow(false)
    val publishing: StateFlow<Boolean> = _publishing

    private val _error = MutableStateFlow<UiText?>(null)
    val error: StateFlow<UiText?> = _error

    // Suggestion sections
    private val _activeNow = MutableStateFlow(SuggestionSection())
    val activeNow: StateFlow<SuggestionSection> = _activeNow

    private val _creators = MutableStateFlow(SuggestionSection())
    val creators: StateFlow<SuggestionSection> = _creators

    private val _selectedPubkeys = MutableStateFlow<Set<String>>(emptySet())
    val selectedPubkeys: StateFlow<Set<String>> = _selectedPubkeys

    val followSave = SingleSave()

    private var suggestionsJob: Job? = null

    companion object {
        private const val TAG = "OnboardingSuggestions"
        val CREATOR_PUBKEYS = listOf(
            "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d" // fiatjaf
        )
        private val ACTIVE_RELAYS = listOf("wss://premium.primal.net", "wss://nostr.wine", "wss://pyramid.fiatjaf.com")
    }

    fun updateName(value: String) { _name.value = value }
    fun updateAbout(value: String) { _about.value = value }

    fun uploadImage(contentResolver: ContentResolver, uri: Uri, signer: NostrSigner? = null) {
        viewModelScope.launch {
            try {
                _uploading.value = true
                val file = CleanMedia.of(PickedFile.read(contentResolver, uri), CleanMedia.Use.KEEP_FORMAT, getApplication())
                val url = blossomRepo.uploadMedia(file, signer)
                _picture.value = url
                _uploading.value = false
            } catch (e: CancellationException) {
                _uploading.value = false
                throw e
            } catch (e: Exception) {
                _error.value = uploadFailure(e)
                _uploading.value = false
            }
        }
    }

    fun startDiscovery() {
        // Reset state from any previous onboarding run (ViewModel survives logout)
        suggestionsJob?.cancel()
        suggestionsJob = null
        _activeNow.value = SuggestionSection()
        _creators.value = SuggestionSection()
        _selectedPubkeys.value = emptySet()
        _publishing.value = false
        _error.value = null

        // Use real keypair if available, otherwise generate a throwaway for probing
        val realKeypair = keyRepo.getKeypair()
        val keypair = realKeypair ?: Keys.generate()
        val pubHex = keyRepo.getPubkeyHex() ?: keypair.pubkey.toHex()
        keyRepo.reloadPrefs(pubHex)
        blossomRepo.reload(pubHex)

        viewModelScope.launch {
            val relays = RelayProber.discoverAndSelect(
                keypair = keypair,
                onPhase = { phase -> _phase.value = phase },
                onProbing = { url -> _probingUrl.value = url }
            )
            _probingUrl.value = null
            _discoveredRelays.value = relays
        }
    }

    /**
     * Finish profile step: save relays, init relay pool, publish kind 0.
     * Returns true if successful.
     */
    /** Creates the relay list and profile, but never changes ones that already exist. */
    suspend fun finishProfile(
        relayPool: RelayPool,
        editor: ReplaceableEventEditor,
        saver: ReplaceableEventSaver,
        signer: NostrSigner?
    ): Boolean {
        if (signer == null) return false
        val relays = _discoveredRelays.value ?: RelayConfig.DEFAULTS
        _publishing.value = true
        try {
            relayPool.updateRelays(relays)
            _phase.value = OnboardingPhase.BROADCASTING

            val relayResult = editor.edit(signer, 10002, create = true) { current ->
                if (current.event != null) null else Replacement(Nip65.buildRelayTags(relays))
            }
            val relayList = published(relayResult) ?: return false.also { saver.report(relayResult) }
            val published = Nip65.parseRelayList(relayList).ifEmpty { relays }
            keyRepo.saveRelays(published)
            relayPool.updateRelays(published)

            val content = buildJsonObject {
                if (_name.value.isNotBlank()) put("name", JsonPrimitive(_name.value))
                if (_about.value.isNotBlank()) put("about", JsonPrimitive(_about.value))
                if (_picture.value.isNotBlank()) put("picture", JsonPrimitive(_picture.value))
            }.toString()
            if (content != "{}") {
                val profileResult = editor.edit(signer, 0, create = true) { current ->
                    if (current.event != null) null else Replacement(emptyList(), NewContent.Plain(content))
                }
                if (published(profileResult) == null) {
                    saver.report(profileResult)
                    return false
                }
            }
            return true
        } finally {
            _publishing.value = false
        }
    }

    private fun published(result: EditResult): NostrEvent? = when (result) {
        is EditResult.Saved -> result.event
        is EditResult.Unchanged -> result.event
        else -> null
    }

    /**
     * Load follow suggestions from relays in three parallel sections.
     */
    fun loadSuggestions(relayPool: RelayPool) {
        if (suggestionsJob != null) return
        _selectedPubkeys.value = emptySet()

        suggestionsJob = viewModelScope.launch {
            // Wait for at least one relay to connect
            relayPool.awaitAnyConnected(minCount = 1, timeoutMs = 5_000)

            // Launch both sections in parallel
            launch { loadActiveNow(relayPool) }
            launch { loadCreators(relayPool) }
        }
    }

    /**
     * Collect events for a subscription until EOSE or timeout, whichever comes first.
     * Returns immediately when the expected number of EOSE signals arrive.
     */
    private suspend fun collectUntilEose(
        relayPool: RelayPool,
        subId: String,
        expectedEose: Int,
        timeoutMs: Long,
        onEvent: (NostrEvent) -> Unit
    ) {
        val done = CompletableDeferred<Unit>()
        val eoseCount = java.util.concurrent.atomic.AtomicInteger(0)

        val collectJob = viewModelScope.launch {
            relayPool.relayEvents.collect { relayEvent ->
                if (relayEvent.subscriptionId == subId) onEvent(relayEvent.event)
            }
        }
        val eoseJob = viewModelScope.launch {
            relayPool.eoseSignals.collect { id ->
                if (id == subId && eoseCount.incrementAndGet() >= expectedEose) {
                    done.complete(Unit)
                }
            }
        }

        withTimeoutOrNull(timeoutMs) { done.await() }
        collectJob.cancel()
        eoseJob.cancel()
        relayPool.closeOnAllRelays(subId)
    }

    private suspend fun loadActiveNow(relayPool: RelayPool) {
        try {
            val subId = "onb-active"
            val since = System.currentTimeMillis() / 1000 - 20 * 60
            val filter = Filter(kinds = listOf(1), since = since, limit = 200)
            val reqMsg = ClientMessage.req(subId, filter)
            for (url in ACTIVE_RELAYS) relayPool.sendToRelayOrEphemeral(url, reqMsg)

            val authors = mutableSetOf<String>()
            collectUntilEose(relayPool, subId, ACTIVE_RELAYS.size, 8_000) { event ->
                authors.add(event.pubkey)
            }

            if (authors.isEmpty()) {
                _activeNow.value = SuggestionSection(isLoading = false)
                return
            }

            val selected = authors.shuffled().take(20)
            val profiles = fetchProfiles(relayPool, selected, "onb-active-p", ACTIVE_RELAYS)
            _activeNow.value = SuggestionSection(profiles = profiles, isLoading = false)
        } catch (e: Exception) {
            Log.e(TAG, "loadActiveNow failed: ${e.message}")
            _activeNow.value = SuggestionSection(isLoading = false)
        }
    }

    private suspend fun loadCreators(relayPool: RelayPool) {
        try {
            val profiles = fetchProfiles(relayPool, CREATOR_PUBKEYS, "onb-creators", ACTIVE_RELAYS)
            _creators.value = SuggestionSection(profiles = profiles, isLoading = false)
        } catch (e: Exception) {
            Log.e(TAG, "loadCreators failed: ${e.message}")
            _creators.value = SuggestionSection(isLoading = false)
        }
    }

    /**
     * Fetch kind 0 profiles for a list of pubkeys. Returns as soon as EOSE arrives or timeout.
     */
    private suspend fun fetchProfiles(
        relayPool: RelayPool,
        pubkeys: List<String>,
        subId: String,
        relayUrls: List<String>?
    ): List<ProfileData> {
        if (pubkeys.isEmpty()) return emptyList()

        val filter = Filter(kinds = listOf(0), authors = pubkeys)
        val reqMsg = ClientMessage.req(subId, filter)
        val expectedEose: Int

        if (relayUrls != null) {
            for (url in relayUrls) relayPool.sendToRelayOrEphemeral(url, reqMsg)
            expectedEose = relayUrls.size
        } else {
            relayPool.sendToReadRelays(reqMsg)
            expectedEose = 1
        }

        val profiles = mutableMapOf<String, ProfileData>()
        collectUntilEose(relayPool, subId, expectedEose, 8_000) { event ->
            if (event.kind == 0) {
                val profile = ProfileData.fromEvent(event)
                if (profile != null) {
                    val existing = profiles[profile.pubkey]
                    if (existing == null || profile.updatedAt > existing.updatedAt) {
                        profiles[profile.pubkey] = profile
                    }
                }
            }
        }

        return profiles.values.toList()
    }

    fun toggleFollowAll(section: SectionType) {
        val profiles = when (section) {
            SectionType.ACTIVE_NOW -> _activeNow.value.profiles
            SectionType.CREATORS -> _creators.value.profiles
        }
        val pubkeys = profiles.map { it.pubkey }.toSet()
        val current = _selectedPubkeys.value
        val allSelected = pubkeys.all { it in current }
        _selectedPubkeys.value = if (allSelected) {
            current - pubkeys
        } else {
            current + pubkeys
        }
    }

    fun togglePubkey(pubkey: String) {
        val current = _selectedPubkeys.value
        _selectedPubkeys.value = if (pubkey in current) {
            current - pubkey
        } else {
            current + pubkey
        }
    }

    /** Adds the chosen accounts, and the user, to the follow list. False if it wasn't saved. */
    suspend fun finishOnboarding(
        editor: ReplaceableEventEditor,
        saver: ReplaceableEventSaver,
        contactRepo: ContactRepository,
        selectedPubkeys: Set<String>,
        signer: NostrSigner?
    ): Boolean {
        if (signer == null) {
            saver.report(EditResult.Failed(IllegalStateException("No signer")))
            return false
        }
        val result = editor.edit(signer, 3, create = true) { current ->
            TagEdits.addPublic(current, (selectedPubkeys + signer.pubkeyHex).map { listOf("p", it) })
        }
        val event = published(result) ?: return false.also { saver.report(result) }
        contactRepo.updateFromEvent(event)
        keyRepo.markOnboardingComplete()
        return true
    }

    /** Continues without a follow list. The first follow creates one if none exists. */
    fun skipFollows() = keyRepo.markOnboardingComplete()
}
