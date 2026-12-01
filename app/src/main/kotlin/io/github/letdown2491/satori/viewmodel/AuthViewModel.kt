package io.github.letdown2491.satori.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.BunkerClient
import io.github.letdown2491.satori.nostr.BunkerConnection
import io.github.letdown2491.satori.nostr.Keys
import io.github.letdown2491.satori.nostr.Nip19
import io.github.letdown2491.satori.nostr.Nip46
import io.github.letdown2491.satori.nostr.SignerUnavailableException
import io.github.letdown2491.satori.nostr.hexToByteArray
import io.github.letdown2491.satori.nostr.toHex
import io.github.letdown2491.satori.repo.AccountInfo
import io.github.letdown2491.satori.repo.KeyRepository
import io.github.letdown2491.satori.repo.SigningMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** A sign-in that would delete the key saved for [pubkeyHex], waiting for the user to decide. */
class KeyRemovalRequest(
    val pubkeyHex: String,
    val mode: SigningMode,
    val signerPackage: String? = null,
    /** Kept until the user decides, because its link may only work once. */
    val bunker: BunkerConnection? = null
)

class AuthViewModel(app: Application) : AndroidViewModel(app) {
    val keyRepo = KeyRepository(app)

    private val _loginInput = MutableStateFlow("")
    val loginInput: StateFlow<String> = _loginInput

    private val _error = MutableStateFlow<Int?>(null)
    /** A string resource. */
    val error: StateFlow<Int?> = _error

    /** True while waiting for a remote signer to approve a sign-in. */
    private val _connecting = MutableStateFlow(false)
    val connecting: StateFlow<Boolean> = _connecting
    private var bunkerJob: Job? = null

    private val _signedIn = MutableStateFlow(false)
    val signedIn: StateFlow<Boolean> = _signedIn

    /** Changes with each sign-in, because the same account can sign in again with a new connection. */
    private val _signInCount = MutableStateFlow(0)
    val signInCount: StateFlow<Int> = _signInCount

    private val _npub = MutableStateFlow<String?>(keyRepo.getNpub())
    val npub: StateFlow<String?> = _npub

    private val _signingMode = MutableStateFlow(if (keyRepo.isLoggedIn()) keyRepo.getSigningMode() else null)
    val signingModeFlow: StateFlow<SigningMode?> = _signingMode

    val accountsFlow: StateFlow<List<AccountInfo>> = keyRepo.accountsFlow

    private val _keyRemovalRequest = MutableStateFlow<KeyRemovalRequest?>(null)
    val keyRemovalRequest: StateFlow<KeyRemovalRequest?> = _keyRemovalRequest

    var isAddingAccount: Boolean = false
    var previousAccountPubkey: String? = null

    val isLoggedIn: Boolean get() = keyRepo.isLoggedIn()

    fun updateLoginInput(value: String) {
        _loginInput.value = value
        _error.value = null
    }

    fun signUp(): Boolean {
        return try {
            val keypair = Keys.generate()
            keyRepo.saveKeypair(keypair)
            keyRepo.reloadPrefs(keypair.pubkey.toHex())
            _npub.value = Nip19.npubEncode(keypair.pubkey)
            _signingMode.value = SigningMode.LOCAL
            _error.value = null
            true
        } catch (e: Exception) {
            Log.e("AuthViewModel", "Could not create an account: ${e.javaClass.simpleName}")
            _error.value = R.string.save_failed
            false
        }
    }

    /** Sets [signedIn] when it's done, or [error] if it fails. */
    fun logIn() {
        if (_connecting.value) return
        val input = _loginInput.value.trim()
        if (Nip46.isBunkerUri(input)) {
            val uri = Nip46.parseUri(input)
            if (uri != null) loginWithBunker(uri) else _error.value = R.string.auth_error_bunker_link
            return
        }
        val pubkeyHex = when {
            Nip46.isPubkey(input) -> input
            input.startsWith("npub1") -> try { Nip19.npubDecode(input).toHex() } catch (_: Exception) { null }
            else -> null
        }
        if (pubkeyHex == null) _error.value = R.string.auth_error_invalid
        else signInWithoutKey(KeyRemovalRequest(pubkeyHex, SigningMode.READ_ONLY))
    }

    private fun loginWithBunker(uri: Nip46.BunkerUri) {
        _error.value = null
        _connecting.value = true
        bunkerJob = viewModelScope.launch {
            try {
                val result = BunkerClient.signIn(uri)
                signInWithoutKey(
                    KeyRemovalRequest(result.userPubkey, SigningMode.BUNKER, bunker = result.connection)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignerUnavailableException) {
                _error.value = if (e.sent) R.string.auth_error_no_reply else R.string.auth_error_unreachable
            } catch (e: Exception) {
                // The message could include the link's secret, so don't log or show it
                Log.w("AuthViewModel", "Bunker sign-in failed: ${e.javaClass.simpleName}")
                _error.value = R.string.auth_error_refused
            } finally {
                _connecting.value = false
            }
        }
    }

    fun cancelConnecting() {
        bunkerJob?.cancel()
    }

    fun loginWithSigner(pubkeyHex: String, signerPackage: String?) =
        signInWithoutKey(KeyRemovalRequest(pubkeyHex, SigningMode.REMOTE, signerPackage))

    /** Sets [keyRemovalRequest] instead if this would delete a saved key. */
    private fun signInWithoutKey(request: KeyRemovalRequest, deleteSavedKey: Boolean = false) {
        val pubkeyHex = request.pubkeyHex
        _error.value = null
        val oldBunker = keyRepo.getBunker(pubkeyHex)
        val saved = keyRepo.signInWithoutKey(
            pubkeyHex, request.mode, request.signerPackage, deleteSavedKey, request.bunker
        )
        if (!saved) {
            _keyRemovalRequest.value = request
            return
        }
        // Its key is already deleted, so this connection can't be used again
        oldBunker?.let { BunkerClient.logOut(it) }
        keyRepo.reloadPrefs(pubkeyHex)
        _npub.value = Nip19.npubEncode(pubkeyHex.hexToByteArray())
        _signingMode.value = request.mode
        _signInCount.value++
        _loginInput.value = ""
        _signedIn.value = true
    }

    /** Deletes the saved key and finishes signing in. */
    fun confirmKeyRemoval() {
        val request = _keyRemovalRequest.value ?: return
        _keyRemovalRequest.value = null
        signInWithoutKey(request, deleteSavedKey = true)
    }

    fun cancelKeyRemoval() {
        val request = _keyRemovalRequest.value ?: return
        _keyRemovalRequest.value = null
        request.bunker?.let { BunkerClient.logOut(it) }
    }

    /** Call when the sign-in page closes, so nothing typed or still connecting is kept. */
    fun leaveLogin() {
        cancelConnecting()
        cancelKeyRemoval()
        updateLoginInput("")
    }

    /** Returns true once after each sign-in. */
    fun takeSignedIn(): Boolean = _signedIn.compareAndSet(expect = true, update = false)

    fun switchAccount(pubkeyHex: String) {
        keyRepo.switchToAccount(pubkeyHex)
        keyRepo.reloadPrefs(pubkeyHex)
        _npub.value = Nip19.npubEncode(pubkeyHex.hexToByteArray())
        _signingMode.value = keyRepo.getSigningMode()
    }

    /** Reorder the account list in the switcher — offset -1 moves it up, +1 moves it down. */
    fun moveAccount(pubkeyHex: String, offset: Int) {
        keyRepo.moveAccount(pubkeyHex, offset)
    }

    /**
     * Removes the current account and its key. Other accounts are kept, and the first one
     * becomes active, or [preferred] if it's still saved. Returns false if none are left.
     */
    fun logOut(preferred: String? = null): Boolean {
        keyRepo.getPubkeyHex()?.let { pubkeyHex ->
            val bunker = keyRepo.getBunker(pubkeyHex)
            keyRepo.removeAccount(pubkeyHex)
            bunker?.let { BunkerClient.logOut(it) }
        }
        _npub.value = null
        _signingMode.value = null

        val remaining = keyRepo.getAccountList()
        val next = remaining.find { it.pubkeyHex == preferred } ?: remaining.firstOrNull() ?: return false
        switchAccount(next.pubkeyHex)
        return true
    }

    /** Call once the added account is ready to use. */
    fun finishAddingAccount() {
        isAddingAccount = false
        previousAccountPubkey = null
    }

    /** Removes the account being set up, then returns to the one used before it. */
    fun discardNewAccount(): Boolean {
        val previous = previousAccountPubkey
        isAddingAccount = false
        previousAccountPubkey = null
        return logOut(preferred = previous)
    }
}
