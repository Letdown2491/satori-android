package io.github.letdown2491.satori.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import io.github.letdown2491.satori.nostr.Keys
import io.github.letdown2491.satori.nostr.Nip19
import io.github.letdown2491.satori.nostr.hexToByteArray
import io.github.letdown2491.satori.nostr.toHex
import io.github.letdown2491.satori.repo.AccountInfo
import io.github.letdown2491.satori.repo.KeyRepository
import io.github.letdown2491.satori.repo.SigningMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A sign-in that would delete the key saved for [pubkeyHex], waiting for the user to decide. */
data class KeyRemovalRequest(val pubkeyHex: String, val mode: SigningMode, val signerPackage: String?)

class AuthViewModel(app: Application) : AndroidViewModel(app) {
    val keyRepo = KeyRepository(app)

    private val _nsecInput = MutableStateFlow("")
    val nsecInput: StateFlow<String> = _nsecInput

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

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

    fun updateNsecInput(value: String) {
        _nsecInput.value = value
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
            _error.value = "Failed to generate keys: ${e.message}"
            false
        }
    }

    fun logIn(): Boolean {
        val input = _nsecInput.value.trim()
        if (input.isBlank()) {
            _error.value = "Please enter your key"
            return false
        }
        return when {
            input.startsWith("nsec1") -> loginWithNsec(input)
            input.startsWith("npub1") -> loginWithNpub(input)
            input.length == 64 && input.all { it in '0'..'9' || it in 'a'..'f' } -> loginWithPubkeyHex(input)
            else -> {
                _error.value = "Invalid key format. Enter an nsec or npub"
                false
            }
        }
    }

    private fun loginWithNsec(nsec: String): Boolean {
        return try {
            val privkey = Nip19.nsecDecode(nsec)
            val keypair = Keys.fromPrivkey(privkey)
            keyRepo.saveKeypair(keypair)
            keyRepo.reloadPrefs(keypair.pubkey.toHex())
            _npub.value = Nip19.npubEncode(keypair.pubkey)
            _signingMode.value = SigningMode.LOCAL
            _nsecInput.value = ""
            _error.value = null
            true
        } catch (e: Exception) {
            _error.value = "Invalid nsec key: ${e.message}"
            false
        }
    }

    private fun loginWithNpub(npub: String): Boolean {
        return try {
            signInWithoutKey(KeyRemovalRequest(Nip19.npubDecode(npub).toHex(), SigningMode.READ_ONLY, null))
        } catch (e: Exception) {
            _error.value = "Invalid npub: ${e.message}"
            false
        }
    }

    private fun loginWithPubkeyHex(hex: String): Boolean {
        return try {
            signInWithoutKey(KeyRemovalRequest(hex, SigningMode.READ_ONLY, null))
        } catch (e: Exception) {
            _error.value = "Invalid pubkey: ${e.message}"
            false
        }
    }

    fun loginWithSigner(pubkeyHex: String, signerPackage: String?): Boolean =
        signInWithoutKey(KeyRemovalRequest(pubkeyHex, SigningMode.REMOTE, signerPackage))

    /** Returns false and sets [keyRemovalRequest] if this would delete a saved key. */
    private fun signInWithoutKey(request: KeyRemovalRequest, deleteSavedKey: Boolean = false): Boolean {
        val pubkeyHex = request.pubkeyHex
        _error.value = null
        if (!keyRepo.signInWithoutKey(pubkeyHex, request.mode, request.signerPackage, deleteSavedKey)) {
            _keyRemovalRequest.value = request
            return false
        }
        keyRepo.reloadPrefs(pubkeyHex)
        _npub.value = Nip19.npubEncode(pubkeyHex.hexToByteArray())
        _signingMode.value = request.mode
        _nsecInput.value = ""
        return true
    }

    /** Deletes the saved key and finishes signing in. Returns false if nothing was waiting. */
    fun confirmKeyRemoval(): Boolean {
        val request = _keyRemovalRequest.value ?: return false
        _keyRemovalRequest.value = null
        return signInWithoutKey(request, deleteSavedKey = true)
    }

    fun cancelKeyRemoval() {
        _keyRemovalRequest.value = null
    }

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
        keyRepo.getPubkeyHex()?.let { keyRepo.removeAccount(it) }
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
