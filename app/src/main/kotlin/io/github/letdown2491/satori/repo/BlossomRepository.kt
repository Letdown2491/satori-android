package io.github.letdown2491.satori.repo

import android.content.Context
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.Blossom
import io.github.letdown2491.satori.nostr.EncryptedMedia
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.relay.LimitedBody
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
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

    private val httpClient
        get() = io.github.letdown2491.satori.relay.HttpClientFactory.createHttpClient(
            connectTimeoutSeconds = 30,
            readTimeoutSeconds = 60,
            writeTimeoutSeconds = 60
        )

    fun updateFromEvent(event: NostrEvent) {
        if (event.kind != Blossom.KIND_SERVER_LIST) return
        if (ListDrafts(context, event.pubkey).hasDraft(event.kind)) return
        val urls = Blossom.parseServerList(event)
        saveBlossomServers(urls)
    }

    fun saveBlossomServers(urls: List<String>) {
        val list = urls.ifEmpty { listOf(Blossom.DEFAULT_SERVER) }
        prefs.edit().putString("blossom_servers", json.encodeToString(list)).apply()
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

    suspend fun uploadMedia(
        fileBytes: ByteArray,
        mimeType: String,
        ext: String,
        signer: NostrSigner? = null
    ): String = withContext(Dispatchers.IO) {
        val sha256Hex = Blossom.sha256Hex(fileBytes)
        val mediaAuthHeader = if (signer != null) {
            Blossom.createMediaAuth(signer, sha256Hex)
        } else {
            val keypair = keyRepo.identity.keypair ?: throw IllegalStateException("Not logged in")
            Blossom.createMediaAuth(keypair.privkey, keypair.pubkey, sha256Hex)
        }
        var uploadAuthHeader: String? = null
        suspend fun getUploadAuthHeader(): String {
            uploadAuthHeader?.let { return it }
            val header = if (signer != null) {
                Blossom.createUploadAuth(signer, sha256Hex)
            } else {
                val keypair = keyRepo.identity.keypair ?: throw IllegalStateException("Not logged in")
                Blossom.createUploadAuth(keypair.privkey, keypair.pubkey, sha256Hex)
            }
            uploadAuthHeader = header
            return header
        }
        val mediaType = mimeType.toMediaType()
        val body = fileBytes.toRequestBody(mediaType)

        // Build ordered server list with Primal as final fallback
        val candidates = (keyRepo.identity.accountOnly(loadServers()) + Blossom.DEFAULT_SERVER).distinct()

        val failures = mutableListOf<String>()
        var lastException: Exception? = null
        for (server in candidates) {
            try {
                return@withContext uploadToServer(
                    server, body, mediaAuthHeader, sha256Hex, mimeType, ::getUploadAuthHeader
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += "${server.substringAfter("://").trimEnd('/')}: ${e.message}"
                lastException = e
            }
        }
        throw Exception(failures.joinToString("\n"), lastException)
    }

    private suspend fun uploadToServer(
        server: String,
        body: okhttp3.RequestBody,
        mediaAuthHeader: String,
        sha256Hex: String,
        mimeType: String,
        getUploadAuthHeader: suspend () -> String
    ): String {
        // /media lets the server remove photo metadata, which can include location. Only use
        // /upload, with its own token, if the server has no /media, never after a 401.
        val mediaUrl = server.trimEnd('/') + "/media"
        val mediaResult = uploadToEndpoint(
            mediaUrl,
            body,
            mediaAuthHeader,
            sha256Hex,
            mimeType,
            unsupportedStatusCodes = setOf(404, 405, 501)
        )
        if (mediaResult != null) return mediaResult

        val uploadUrl = server.trimEnd('/') + "/upload"
        return uploadToEndpoint(uploadUrl, body, getUploadAuthHeader(), sha256Hex, mimeType)
            ?: throw Exception("unsupported /upload endpoint")
    }

    private fun uploadToEndpoint(
        url: String,
        body: okhttp3.RequestBody,
        authHeader: String,
        sha256Hex: String,
        mimeType: String,
        unsupportedStatusCodes: Set<Int> = emptySet()
    ): String? {
        val request = Request.Builder()
            .url(url)
            .put(body)
            .header("Authorization", authHeader)
            .header("Content-Type", mimeType)
            .header("X-SHA-256", sha256Hex)
            .build()

        return httpClient.newCall(request).execute().use { response ->
            when {
                response.isSuccessful -> {
                    val responseBody = response.body?.let { LimitedBody.string(it, 64 * LimitedBody.KB) }
                        ?: throw Exception("Empty response")
                    val responseJson = json.parseToJsonElement(responseBody)
                    (responseJson as? kotlinx.serialization.json.JsonObject)
                        ?.get("url")
                        ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                        ?: throw Exception("No url in response")
                }
                response.code in unsupportedStatusCodes -> null
                else -> throw Exception("${response.code} ${response.message}".trim())
            }
        }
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
        fileBytes: ByteArray,
        mimeType: String,
        signer: NostrSigner? = null
    ): EncryptedUploadResult = withContext(Dispatchers.IO) {
        val encrypted = EncryptedMedia.encryptFile(fileBytes)
        val sha256Hex = encrypted.encryptedSha256Hex
        val authHeader = if (signer != null) {
            Blossom.createUploadAuth(signer, sha256Hex)
        } else {
            val keypair = keyRepo.identity.keypair ?: throw IllegalStateException("Not logged in")
            Blossom.createUploadAuth(keypair.privkey, keypair.pubkey, sha256Hex)
        }
        val body = encrypted.encryptedBytes.toRequestBody("application/octet-stream".toMediaType())

        val candidates = (keyRepo.identity.accountOnly(loadServers()) + Blossom.DEFAULT_SERVER).distinct()

        val failures = mutableListOf<String>()
        var lastException: Exception? = null
        for (server in candidates) {
            try {
                val url = uploadToServerRaw(server, body, authHeader, sha256Hex)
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
                failures += "${server.substringAfter("://").trimEnd('/')}: ${e.message}"
                lastException = e
            }
        }
        throw Exception(failures.joinToString("\n"), lastException)
    }

    /**
     * Upload directly to /upload endpoint only (no /media fallback).
     * Used for encrypted blobs where media processing would corrupt the data.
     */
    private fun uploadToServerRaw(
        server: String,
        body: okhttp3.RequestBody,
        authHeader: String,
        sha256Hex: String
    ): String {
        val url = server.trimEnd('/') + "/upload"
        val request = Request.Builder()
            .url(url)
            .put(body)
            .header("Authorization", authHeader)
            .header("Content-Type", "application/octet-stream")
            .header("X-SHA-256", sha256Hex)
            .build()

        val response = httpClient.newCall(request).execute()
        if (response.isSuccessful) {
            val responseBody = response.body?.let { LimitedBody.string(it, 64 * LimitedBody.KB) }
                ?: throw Exception("Empty response")
            val responseJson = json.parseToJsonElement(responseBody)
            val urlField = (responseJson as? kotlinx.serialization.json.JsonObject)
                ?.get("url")
                ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                ?: throw Exception("No url in response")
            return urlField
        }
        throw Exception("${response.code} ${response.message}".trim())
    }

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
