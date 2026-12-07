package io.github.letdown2491.satori.repo

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import io.github.letdown2491.satori.nostr.BunkerConnection
import io.github.letdown2491.satori.nostr.Keys
import io.github.letdown2491.satori.nostr.Nip19
import io.github.letdown2491.satori.nostr.hexToByteArray
import io.github.letdown2491.satori.nostr.toHex
import io.github.letdown2491.satori.relay.LocalRelayConfig
import io.github.letdown2491.satori.relay.RelayConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

/** Saved by name, so don't rename these. [REMOTE] is a signer app, and [BUNKER] is a remote signer. */
enum class SigningMode {
    LOCAL, REMOTE, READ_ONLY, BUNKER;

    /** True if signing and decrypting may have to wait for the user or a network. */
    val usesSigner: Boolean get() = this == REMOTE || this == BUNKER
}

@Serializable
data class AccountInfo(
    val pubkeyHex: String,
    val signingMode: SigningMode,
    val displayName: String? = null,
    val picture: String? = null
)

class KeyRepository(context: Context) {
    private val context: Context = context.applicationContext
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val encPrefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "satori_keys",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private val accountStore = AccountStore(encPrefs)

    private var prefs: SharedPreferences =
        context.getSharedPreferences(prefsName(getPubkeyHex()), Context.MODE_PRIVATE)

    private val json = Json { ignoreUnknownKeys = true }

    // Observable flows so UI (RelayViewModel) sees updates immediately.
    // SharedPreferences instances are cached per file name within the same process,
    // so the listener fires for writes from ANY KeyRepository instance (e.g. EventRouter's).
    private val _relays = MutableStateFlow(loadRelays())
    val relaysFlow: StateFlow<List<RelayConfig>> = _relays

    private val _dmRelays = MutableStateFlow(loadDmRelays())
    val dmRelaysFlow: StateFlow<List<String>> = _dmRelays

    private val _searchRelays = MutableStateFlow(loadSearchRelays())
    val searchRelaysFlow: StateFlow<List<String>> = _searchRelays

    private val _blockedRelays = MutableStateFlow(loadBlockedRelays())
    val blockedRelaysFlow: StateFlow<List<String>> = _blockedRelays

    private val _localRelay = MutableStateFlow(loadLocalRelay())
    val localRelayFlow: StateFlow<LocalRelayConfig?> = _localRelay

    // Strong reference to prevent GC — listener syncs flows when prefs change from any instance
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "relays" -> _relays.value = loadRelays()
            "dm_relays" -> _dmRelays.value = loadDmRelays()
            "search_relays" -> _searchRelays.value = loadSearchRelays()
            "blocked_relays" -> _blockedRelays.value = loadBlockedRelays()
            "local_relay" -> _localRelay.value = loadLocalRelay()
        }
    }

    // --- Accounts and keys (see AccountStore) ---

    val accountsFlow: StateFlow<List<AccountInfo>> = accountStore.accounts

    init {
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
    }

    fun getAccountList(): List<AccountInfo> = accountStore.accounts.value

    fun switchToAccount(pubkeyHex: String) = accountStore.switchTo(pubkeyHex)

    fun removeAccount(pubkeyHex: String) = accountStore.remove(pubkeyHex)

    fun updateAccountMetadata(pubkeyHex: String, displayName: String?, picture: String?) =
        accountStore.updateMetadata(pubkeyHex, displayName, picture)

    fun moveAccount(pubkeyHex: String, offset: Int) = accountStore.move(pubkeyHex, offset)

    fun saveKeypair(keypair: Keys.Keypair) =
        accountStore.signInWithKey(keypair.pubkey.toHex(), keypair.privkey.toHex())

    /** See [AccountStore.signInWithoutKey]. */
    fun signInWithoutKey(
        pubkeyHex: String,
        mode: SigningMode,
        signerPackage: String?,
        deleteSavedKey: Boolean,
        bunker: BunkerConnection? = null
    ): Boolean = accountStore.signInWithoutKey(pubkeyHex, mode, signerPackage, deleteSavedKey, bunker)

    /** The remote signer connection saved for any account. */
    fun getBunker(pubkeyHex: String): BunkerConnection? = accountStore.bunker(pubkeyHex)

    /** See [AccountStore.updateBunkerRelays]. */
    fun updateBunkerRelays(pubkeyHex: String, connection: BunkerConnection, relays: List<String>) =
        accountStore.updateBunkerRelays(pubkeyHex, connection, relays)

    /** The signed-in account's key, even during an anonymous session. To sign, use [identity]. */
    fun getKeypair(): Keys.Keypair? {
        val privHex = accountStore.activePrivkey ?: return null
        val pubHex = accountStore.activePubkey ?: return null
        return Keys.Keypair(privHex.hexToByteArray(), pubHex.hexToByteArray())
    }

    /** The nsec saved for any account. Ask for the screen lock before showing or copying it. */
    fun getSavedNsec(pubkeyHex: String): String? =
        accountStore.savedKey(pubkeyHex)?.let { Nip19.nsecEncode(it.hexToByteArray()) }

    fun getSigningMode(): SigningMode = accountStore.signingMode

    fun isReadOnly(): Boolean = getSigningMode() == SigningMode.READ_ONLY

    fun getSignerPackage(): String? = accountStore.signerPackage

    /** The signed-in account, even during an anonymous session. Use this to open saved data. */
    fun getPubkeyHex(): String? = accountStore.activePubkey

    fun isLoggedIn(): Boolean = getPubkeyHex() != null

    /** Who the user is acting as. See [UserIdentity] for when to use this or [getPubkeyHex]. */
    val identity = UserIdentity(accountStore, anonymousIdentity)

    fun startAnonSession(keypair: Keys.Keypair, name: String) {
        anonymousIdentity.session = AnonymousIdentity.Session(keypair, name)
    }

    fun endAnonSession() {
        anonymousIdentity.session = null
    }

    /** Older versions saved the anonymous public key and name on the phone. */
    fun deleteSavedAnonSession() =
        context.getSharedPreferences("satori_anon", Context.MODE_PRIVATE).edit { clear() }

    fun getNpub(): String? {
        val pubHex = encPrefs.getString("pubkey", null) ?: return null
        return Nip19.npubEncode(pubHex.hexToByteArray())
    }

    fun reloadPrefs(pubkeyHex: String?) {
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        prefs = context.getSharedPreferences(prefsName(pubkeyHex), Context.MODE_PRIVATE)
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        _relays.value = loadRelays()
        _dmRelays.value = loadDmRelays()
        _searchRelays.value = loadSearchRelays()
        _blockedRelays.value = loadBlockedRelays()
        _localRelay.value = loadLocalRelay()
    }

    /** True while the user has unpublished changes to this list. */
    /**
     * True while the user has unpublished changes to this list. The published version is then
     * remembered instead of shown, so discarding the changes can show it.
     */
    fun hasListDraft(event: io.github.letdown2491.satori.nostr.NostrEvent): Boolean {
        val drafts = ListDrafts(context, event.pubkey)
        if (!drafts.hasDraft(event.kind)) return false
        drafts.notePublished(event.kind, event)
        return true
    }

    fun saveRelays(relays: List<RelayConfig>) {
        prefs.edit { putString("relays", json.encodeToString(relays)) }
        _relays.value = relays
    }

    fun getRelays(): List<RelayConfig> = _relays.value

    private fun loadRelays(): List<RelayConfig> {
        val str = prefs.getString("relays", null) ?: return RelayConfig.DEFAULTS
        return try {
            json.decodeFromString<List<RelayConfig>>(str)
        } catch (_: Exception) {
            RelayConfig.DEFAULTS
        }
    }

    fun saveDmRelays(urls: List<String>) {
        prefs.edit { putString("dm_relays", json.encodeToString(urls)) }
        _dmRelays.value = urls
    }

    fun getDmRelays(): List<String> = _dmRelays.value

    private fun loadDmRelays(): List<String> {
        val str = prefs.getString("dm_relays", null) ?: return emptyList()
        return try { json.decodeFromString(str) } catch (_: Exception) { emptyList() }
    }

    fun saveSearchRelays(urls: List<String>) {
        prefs.edit { putString("search_relays", json.encodeToString(urls)) }
        _searchRelays.value = urls
    }

    fun getSearchRelays(): List<String> = _searchRelays.value

    private fun loadSearchRelays(): List<String> {
        val str = prefs.getString("search_relays", null) ?: return emptyList()
        return try { json.decodeFromString(str) } catch (_: Exception) { emptyList() }
    }

    fun saveBlockedRelays(urls: List<String>) {
        prefs.edit { putString("blocked_relays", json.encodeToString(urls)) }
        _blockedRelays.value = urls
    }

    fun getBlockedRelays(): List<String> = _blockedRelays.value

    private fun loadBlockedRelays(): List<String> {
        val str = prefs.getString("blocked_relays", null) ?: return emptyList()
        return try { json.decodeFromString(str) } catch (_: Exception) { emptyList() }
    }

    fun saveLocalRelay(config: LocalRelayConfig?) {
        if (config != null) {
            prefs.edit { putString("local_relay", json.encodeToString(config)) }
        } else {
            prefs.edit { remove("local_relay") }
        }
        _localRelay.value = config
    }

    fun getLocalRelay(): LocalRelayConfig? = _localRelay.value

    private fun loadLocalRelay(): LocalRelayConfig? {
        val str = prefs.getString("local_relay", null) ?: return null
        return try { json.decodeFromString(str) } catch (_: Exception) { null }
    }

    fun isOnboardingComplete(): Boolean {
        if (prefs.getBoolean("onboarding_done", false)) return true
        // Migration for existing users who had the app before onboarding was added:
        // They'll have contacts data saved from previous sessions. New key users won't.
        val pubkeyHex = getPubkeyHex() ?: return false
        val contactPrefs = context.getSharedPreferences("satori_contacts_$pubkeyHex", Context.MODE_PRIVATE)
        if (contactPrefs.contains("follows")) {
            markOnboardingComplete()
            return true
        }
        return false
    }

    fun markOnboardingComplete() =
        prefs.edit { putBoolean("onboarding_done", true) }

    companion object {
        /** Shared because several view models create their own [KeyRepository]. */
        private val anonymousIdentity = AnonymousIdentity()

        private fun prefsName(pubkeyHex: String?): String =
            if (pubkeyHex != null) "satori_prefs_$pubkeyHex" else "satori_prefs"
    }
}
