package io.github.letdown2491.satori.repo

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.Blossom
import io.github.letdown2491.satori.nostr.EncryptedMedia
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.relay.HttpClientFactory
import io.github.letdown2491.satori.util.CleanMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class BlossomRepository(private val context: Context, pubkeyHex: String? = null) {
    private var activePubkey = pubkeyHex
    private var prefs: SharedPreferences =
        context.getSharedPreferences(prefsName(pubkeyHex), Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val keyRepo = KeyRepository(context)

    private val _servers = MutableStateFlow(loadServers())
    val servers: StateFlow<List<String>> = _servers

    // Strong reference to prevent GC — syncs flow when prefs change from any instance
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "blossom_servers") _servers.value = loadServers()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
    }

    // Asks for the client each time, so a Tor change picks up the new client
    private val uploader = BlossomUploader({ HttpClientFactory.getUploadClient() })

    fun updateFromEvent(event: NostrEvent) {
        if (event.kind != Blossom.KIND_SERVER_LIST) return
        if (ListDrafts(context, event.pubkey).hasDraft(event.kind)) return
        val urls = Blossom.parseServerList(event)
        saveBlossomServers(urls)
    }

    fun saveBlossomServers(urls: List<String>) {
        val list = urls.ifEmpty { listOf(Blossom.DEFAULT_SERVER) }
        prefs.edit { putString("blossom_servers", json.encodeToString(list)) }
        _servers.value = list
    }

    // In-memory reset only. `prefs` is shared with KeyRepository
    // (`satori_prefs_{pubkey}`), so `prefs.edit().clear()` would also wipe
    // `local_relay`, `relays`, `dm_relays`, etc. `reload(newPubkey)` below
    // repoints to the new account's file.
    fun clear() {
        _servers.value = listOf(Blossom.DEFAULT_SERVER)
    }

    fun reload(pubkeyHex: String?) {
        clear()
        activePubkey = pubkeyHex
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        prefs = context.getSharedPreferences(prefsName(pubkeyHex), Context.MODE_PRIVATE)
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        _servers.value = loadServers()
    }

    fun refreshFromPrefs() {
        _servers.value = loadServers()
    }

    private fun loadServers(): List<String> = readServersFromPrefs(context, activePubkey)

    suspend fun uploadMedia(file: CleanMedia, signer: NostrSigner? = null): String = withContext(Dispatchers.IO) {
        val fileBytes = file.bytes
        val sha256Hex = Blossom.sha256Hex(fileBytes)
        val mediaAuth = if (signer != null) {
            Blossom.createMediaAuth(signer, sha256Hex)
        } else {
            val keypair = keyRepo.identity.keypair ?: throw IllegalStateException("Not logged in")
            Blossom.createMediaAuth(keypair.privkey, keypair.pubkey, sha256Hex)
        }
        var uploadAuth: List<String>? = null
        suspend fun getUploadAuth(): List<String> {
            uploadAuth?.let { return it }
            val headers = if (signer != null) {
                Blossom.createUploadAuth(signer, sha256Hex)
            } else {
                val keypair = keyRepo.identity.keypair ?: throw IllegalStateException("Not logged in")
                Blossom.createUploadAuth(keypair.privkey, keypair.pubkey, sha256Hex)
            }
            uploadAuth = headers
            return headers
        }
        val mediaType = file.mime.toMediaType()
        val body = fileBytes.toRequestBody(mediaType)

        val candidates = uploadServers()

        val failures = mutableListOf<String>()
        var lastException: Exception? = null
        for (server in candidates) {
            try {
                return@withContext uploader.uploadMedia(server, body, sha256Hex, mediaAuth, ::getUploadAuth)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                failures += "${server.substringAfter("://").trimEnd('/')}: ${e.message}"
                lastException = e
            }
        }
        throw Exception(failures.joinToString("\n"), lastException)
    }

    data class EncryptedUploadResult(
        val url: String,
        val keyHex: String,
        val nonceHex: String,
        val originalSha256Hex: String,
        val encryptedSha256Hex: String,
        val originalSize: Long
    )

    /**
     * Encrypt a file with AES-256-GCM and upload the encrypted blob to Blossom.
     * Always uses /upload (not /media) since media processing would corrupt the ciphertext.
     */
    suspend fun uploadEncryptedMedia(
        file: CleanMedia,
        signer: NostrSigner? = null
    ): EncryptedUploadResult = withContext(Dispatchers.IO) {
        val fileBytes = file.bytes
        val encrypted = EncryptedMedia.encryptFile(fileBytes)
        val sha256Hex = encrypted.encryptedSha256Hex
        val auth = if (signer != null) {
            Blossom.createUploadAuth(signer, sha256Hex)
        } else {
            val keypair = keyRepo.identity.keypair ?: throw IllegalStateException("Not logged in")
            Blossom.createUploadAuth(keypair.privkey, keypair.pubkey, sha256Hex)
        }
        val body = encrypted.encryptedBytes.toRequestBody("application/octet-stream".toMediaType())

        val candidates = uploadServers()

        val failures = mutableListOf<String>()
        var lastException: Exception? = null
        for (server in candidates) {
            try {
                val url = uploader.upload(server, body, sha256Hex, auth)
                return@withContext EncryptedUploadResult(
                    url = url,
                    keyHex = encrypted.keyHex,
                    nonceHex = encrypted.nonceHex,
                    originalSha256Hex = encrypted.originalSha256Hex,
                    encryptedSha256Hex = encrypted.encryptedSha256Hex,
                    originalSize = fileBytes.size.toLong()
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                failures += "${server.substringAfter("://").trimEnd('/')}: ${e.message}"
                lastException = e
            }
        }
        throw Exception(failures.joinToString("\n"), lastException)
    }

    /**
     * The user's own servers, in order. The default is only for people who haven't chosen any, so
     * a file never goes to a server they didn't pick. An anonymous session can't use the account's.
     */
    private fun uploadServers(): List<String> =
        keyRepo.identity.accountOnly(loadServers()).ifEmpty { listOf(Blossom.DEFAULT_SERVER) }.distinct()

    companion object {
        private fun prefsName(pubkeyHex: String?): String =
            if (pubkeyHex != null) "satori_prefs_$pubkeyHex" else "satori_prefs"

        private val serversJson = Json { ignoreUnknownKeys = true }

        /**
         * The account's configured Blossom servers straight from its prefs
         * file — for readers without a repository instance (the BUD-10
         * resolver), so an account switch is picked up without constructing
         * anything.
         */
        fun readServersFromPrefs(context: Context, pubkeyHex: String?): List<String> {
            val prefs = context.getSharedPreferences(prefsName(pubkeyHex), Context.MODE_PRIVATE)
            val str = prefs.getString("blossom_servers", null) ?: return listOf(Blossom.DEFAULT_SERVER)
            return try {
                serversJson.decodeFromString<List<String>>(str).ifEmpty { listOf(Blossom.DEFAULT_SERVER) }
            } catch (_: Exception) {
                listOf(Blossom.DEFAULT_SERVER)
            }
        }
    }
}
