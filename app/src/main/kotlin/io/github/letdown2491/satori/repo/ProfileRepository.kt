package io.github.letdown2491.satori.repo

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.ProfileData
import io.github.letdown2491.satori.relay.HttpClientFactory
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ProfileRepository internal constructor(prefs: SharedPreferences, val avatarDir: File) : AutoCloseable {
    private companion object {
        /** Bump when ProfileData gains fields that need a cache re-parse. */
        const val SCHEMA_VERSION = 1

        /**
         * Cached ProfileData is parsed JSON, so profiles stored before a new
         * field existed deserialize without it: and the
         * timestamp guard in [PersistedMetadataCache.update] blocks re-parsing an
         * unchanged kind-0. On schema bump, drop the stored timestamps (keeping the
         * profiles) so the next received event re-parses with the new fields.
         * Runs before the cache is constructed so the migration is visible on load.
         */
        private fun migratedPrefs(context: Context): SharedPreferences {
            val prefs = context.getSharedPreferences("satori_profiles", Context.MODE_PRIVATE)
            if (prefs.getInt("schema_version", 0) >= SCHEMA_VERSION) return prefs
            prefs.edit {
                prefs.all.keys.filter { it.startsWith("p_ts_") }.forEach { remove(it) }
                putInt("schema_version", SCHEMA_VERSION)
            }
            return prefs
        }
    }

    constructor(context: Context) : this(
        migratedPrefs(context),
        File(context.filesDir, "avatars").also { it.mkdirs() }
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val cache = PersistedMetadataCache<ProfileData>(
        prefs, "p_",
        encode = { json.encodeToString(it) },
        decode = { json.decodeFromString<ProfileData>(it) },
        onFailure = { Log.w("ProfileRepository", "Metadata write failed", it) }
    )

    fun updateFromEvent(event: NostrEvent): ProfileData? {
        if (event.kind != 0) return null
        val profile = ProfileData.fromEvent(event) ?: return null
        return if (cache.update(event.pubkey, profile, event.created_at)) profile else null
    }

    fun get(pubkey: String): ProfileData? = cache.get(pubkey)

    fun has(pubkey: String): Boolean = get(pubkey) != null

    fun search(query: String, limit: Int = 10): List<ProfileData> {
        if (query.isBlank()) return emptyList()
        val lowerQuery = query.lowercase()
        return cache.values().filter { profile ->
            profile.name?.lowercase()?.contains(lowerQuery) == true ||
            profile.displayName?.lowercase()?.contains(lowerQuery) == true ||
            profile.nip05?.lowercase()?.contains(lowerQuery) == true
        }.take(limit)
    }

    suspend fun flush() = cache.flush()

    override fun close() = cache.close()

    suspend fun shutdown() = cache.shutdown()

    /**
     * Returns a local File for the user's cached avatar, or null if not cached.
     */
    fun getLocalAvatar(pubkey: String): File? {
        val file = File(avatarDir, pubkey)
        return if (file.exists() && file.length() > 0) file else null
    }

    /** Downloads the avatar. Returns false, and keeps the old one, if that fails. */
    suspend fun cacheAvatar(pubkey: String, url: String): Boolean = withContext(Dispatchers.IO) {
        try {
            HttpClientFactory.download(url, File(avatarDir, pubkey))
            true
        } catch (e: Exception) {
            Log.e("ProfileRepository", "Failed to cache avatar for ${pubkey.take(8)}", e)
            false
        }
    }
}
