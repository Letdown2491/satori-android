package io.github.letdown2491.satori.nostr

import io.github.letdown2491.satori.relay.LimitedBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

enum class Nip05Result {
    /** Pubkey matches the NIP-05 record. */
    VERIFIED,
    /** Server responded but pubkey does not match — possible impersonation. */
    MISMATCH,
    /** Could not reach server or parse response — temporary/unknown failure. */
    ERROR
}

object Nip05 {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Verify a NIP-05 identifier against a pubkey.
     * Parses "local@domain", fetches https://domain/.well-known/nostr.json?name=local,
     * and checks that names[local] matches the given pubkey hex.
     *
     * Returns [Nip05Result.VERIFIED] on match, [Nip05Result.MISMATCH] when the server
     * responds with a different pubkey, or [Nip05Result.ERROR] on network/parse failures.
     */
    suspend fun verify(identifier: String, pubkeyHex: String, httpClient: OkHttpClient): Nip05Result =
        withContext(Dispatchers.IO) {
            try {
                val parts = identifier.split("@", limit = 2)
                if (parts.size != 2) return@withContext Nip05Result.ERROR

                val local = parts[0].ifEmpty { return@withContext Nip05Result.ERROR }
                val domain = parts[1].ifEmpty { return@withContext Nip05Result.ERROR }

                val url = "https://$domain/.well-known/nostr.json?name=$local"
                val request = Request.Builder().url(url).build()
                val response = httpClient.newCall(request).execute()

                response.use {
                    if (!it.isSuccessful) return@withContext Nip05Result.ERROR

                    val body = it.body?.let { b -> LimitedBody.string(b, LimitedBody.MB) } ?: return@withContext Nip05Result.ERROR
                    val root = json.parseToJsonElement(body).jsonObject
                    val names = root["names"]?.jsonObject ?: return@withContext Nip05Result.MISMATCH
                    // Case-insensitive lookup per NIP-05 spec (servers may return capitalized keys)
                    val registeredPubkey = (names[local] ?: names.entries.firstOrNull { entry ->
                        entry.key.equals(local, ignoreCase = true)
                    }?.value)?.jsonPrimitive?.content
                        ?: return@withContext Nip05Result.MISMATCH

                    if (registeredPubkey.equals(pubkeyHex, ignoreCase = true))
                        Nip05Result.VERIFIED
                    else
                        Nip05Result.MISMATCH
                }
            } catch (_: Exception) {
                Nip05Result.ERROR
            }
        }

    /**
     * Looks up the public key a NIP-05 address such as alice@example.com points to. Returns null
     * when the address can't be read, isn't registered or doesn't give a valid key.
     */
    suspend fun resolve(identifier: String, httpClient: OkHttpClient): String? =
        withContext(Dispatchers.IO) {
            try {
                val parts = identifier.split("@", limit = 2)
                if (parts.size != 2 || parts[0].isEmpty() || parts[1].isEmpty()) return@withContext null
                val (local, domain) = parts
                val url = okhttp3.HttpUrl.Builder()
                    .scheme("https")
                    .host(domain)
                    .addPathSegments(".well-known/nostr.json")
                    .addQueryParameter("name", local)
                    .build()
                httpClient.newCall(Request.Builder().url(url).build()).execute().use {
                    if (!it.isSuccessful) return@withContext null
                    val body = it.body?.let { b -> LimitedBody.string(b, LimitedBody.MB) } ?: return@withContext null
                    val names = json.parseToJsonElement(body).jsonObject["names"]?.jsonObject ?: return@withContext null
                    val key = (names[local] ?: names.entries.firstOrNull { e -> e.key.equals(local, ignoreCase = true) }?.value)
                        ?.jsonPrimitive?.content?.lowercase()
                    key?.takeIf { k -> k.length == 64 && k.all { c -> c in '0'..'9' || c in 'a'..'f' } }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
}
