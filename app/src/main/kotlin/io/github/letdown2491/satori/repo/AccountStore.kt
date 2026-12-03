package io.github.letdown2491.satori.repo

import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.BunkerConnection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Saved accounts and their keys. The active account is also stored under separate names
 * ("pubkey", "privkey"), which came before support for several accounts.
 *
 * Nothing here deletes more than one account, or deletes a key to change how an account
 * signs in unless the caller says the user agreed.
 */
class AccountStore(private val prefs: SharedPreferences) {
    private val json = Json { ignoreUnknownKeys = true }

    // The active public key and signing mode are read for many incoming events. Reading them
    // from encrypted settings each time used several percent of the CPU, so they're kept in
    // memory and updated whenever the active account changes. The private key isn't.
    @Volatile private var cachedPubkey: String? = prefs.getString("pubkey", null)
    @Volatile private var cachedSigningMode: SigningMode = readSigningMode()

    private val _accounts = MutableStateFlow(load())
    val accounts: StateFlow<List<AccountInfo>> = _accounts

    init {
        migrateSingleAccount()
    }

    val activePubkey: String? get() = cachedPubkey
    val activePrivkey: String? get() = prefs.getString("privkey", null)
    val signerPackage: String? get() = prefs.getString("signer_package", null)
    val signingMode: SigningMode get() = cachedSigningMode

    private fun readSigningMode(): SigningMode =
        prefs.getString("signing_mode", null)
            ?.let { name -> SigningMode.entries.find { it.name == name } }
            ?: SigningMode.LOCAL

    /** The saved private key (hex) for this account, whether or not it's the active one. */
    fun savedKey(pubkeyHex: String): String? =
        prefs.getString("privkey_$pubkeyHex", null)
            ?: activePrivkey?.takeIf { activePubkey == pubkeyHex }

    fun signInWithKey(pubkeyHex: String, privkeyHex: String) =
        save(AccountInfo(pubkeyHex, SigningMode.LOCAL), privkeyHex, null)

    /**
     * Signs in with a signer app, a remote signer ([bunker]) or as read-only. This deletes any key
     * saved for the account, so if there is one, nothing changes and this returns false unless
     * [deleteSavedKey] is true.
     */
    fun signInWithoutKey(
        pubkeyHex: String,
        mode: SigningMode,
        signerPackage: String? = null,
        deleteSavedKey: Boolean = false,
        bunker: BunkerConnection? = null
    ): Boolean {
        require(mode != SigningMode.LOCAL)
        require((mode == SigningMode.BUNKER) == (bunker != null))
        if (!deleteSavedKey && savedKey(pubkeyHex) != null) return false
        save(AccountInfo(pubkeyHex, mode), null, signerPackage, bunker)
        return true
    }

    fun bunker(pubkeyHex: String): BunkerConnection? = try {
        prefs.getString("bunker_$pubkeyHex", null)?.let { json.decodeFromString<BunkerConnection>(it) }
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Does nothing if the account has signed out or connected again since [connection] was made. */
    fun updateBunkerRelays(pubkeyHex: String, connection: BunkerConnection, relays: List<String>) {
        val saved = bunker(pubkeyHex)
        if (saved?.clientKey != connection.clientKey) return
        prefs.edit().putString("bunker_$pubkeyHex", json.encodeToString(saved.copy(relays = relays))).apply()
    }

    private fun save(
        account: AccountInfo,
        privkeyHex: String?,
        signerPackage: String?,
        bunker: BunkerConnection? = null
    ) {
        val pubkey = account.pubkeyHex
        val updated = load().filterNot { it.pubkeyHex == pubkey } + account
        prefs.edit()
            .putString("accounts", json.encodeToString(updated))
            .putOrRemove("privkey_$pubkey", privkeyHex)
            .putOrRemove("signer_package_$pubkey", signerPackage)
            .putOrRemove("bunker_$pubkey", bunker?.let { json.encodeToString(it) })
            .setActive(account, privkeyHex, signerPackage)
            .apply()
        cacheActive(account)
        _accounts.value = updated
    }

    fun switchTo(pubkeyHex: String) {
        val account = load().find { it.pubkeyHex == pubkeyHex } ?: return
        val privkey = prefs.getString("privkey_$pubkeyHex", null)
            .takeIf { account.signingMode == SigningMode.LOCAL }
        val signer = prefs.getString("signer_package_$pubkeyHex", null)
            .takeIf { account.signingMode == SigningMode.REMOTE }
        prefs.edit().setActive(account, privkey, signer).apply()
        cacheActive(account)
    }

    /** Removes one account and its key. Other accounts aren't changed. */
    fun remove(pubkeyHex: String) {
        val updated = load().filterNot { it.pubkeyHex == pubkeyHex }
        val editor = prefs.edit()
            .putString("accounts", json.encodeToString(updated))
            .remove("privkey_$pubkeyHex")
            .remove("signer_package_$pubkeyHex")
            .remove("bunker_$pubkeyHex")
        val wasActive = activePubkey == pubkeyHex
        if (wasActive) ACTIVE_KEYS.forEach { editor.remove(it) }
        editor.apply()
        if (wasActive) {
            cachedPubkey = null
            cachedSigningMode = SigningMode.LOCAL
        }
        _accounts.value = updated
    }

    fun updateMetadata(pubkeyHex: String, displayName: String?, picture: String?) {
        val accounts = load()
        val updated = accounts.map {
            if (it.pubkeyHex == pubkeyHex) it.copy(displayName = displayName, picture = picture) else it
        }
        if (updated != accounts) saveList(updated)
    }

    /** Moves an account earlier (-1) or later (+1), unless it's already at that end. */
    fun move(pubkeyHex: String, offset: Int) {
        val accounts = load().toMutableList()
        val index = accounts.indexOfFirst { it.pubkeyHex == pubkeyHex }
        val target = index + offset
        if (index < 0 || target !in accounts.indices) return
        accounts.add(target, accounts.removeAt(index))
        saveList(accounts)
    }

    private fun saveList(accounts: List<AccountInfo>) {
        prefs.edit().putString("accounts", json.encodeToString(accounts)).apply()
        _accounts.value = accounts
    }

    private fun load(): List<AccountInfo> {
        val saved = prefs.getString("accounts", null) ?: return emptyList()
        return try {
            json.decodeFromString<List<AccountInfo>>(saved)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Adds the account from versions that only supported one to the account list. */
    private fun migrateSingleAccount() {
        if (prefs.contains("accounts")) return
        val pubkey = activePubkey ?: return
        save(AccountInfo(pubkey, signingMode), activePrivkey, signerPackage)
    }

    private fun cacheActive(account: AccountInfo) {
        cachedSigningMode = account.signingMode
        cachedPubkey = account.pubkeyHex
    }

    private fun SharedPreferences.Editor.setActive(
        account: AccountInfo,
        privkeyHex: String?,
        signerPackage: String?
    ): SharedPreferences.Editor =
        putString("pubkey", account.pubkeyHex)
            .putString("active_pubkey", account.pubkeyHex)
            .putString("signing_mode", account.signingMode.name)
            .putOrRemove("privkey", privkeyHex)
            .putOrRemove("signer_package", signerPackage)

    private fun SharedPreferences.Editor.putOrRemove(key: String, value: String?): SharedPreferences.Editor =
        if (value != null) putString(key, value) else remove(key)

    private companion object {
        val ACTIVE_KEYS = listOf("pubkey", "privkey", "signing_mode", "signer_package", "active_pubkey")
    }
}
