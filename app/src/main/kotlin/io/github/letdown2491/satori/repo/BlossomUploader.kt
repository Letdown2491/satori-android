package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.relay.LimitedBody
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody

/**
 * Sends a file to one Blossom server and returns its address. Tokens come as the same signed
 * event in each encoding to try, see [io.github.letdown2491.satori.nostr.Blossom.authHeaders].
 */
internal class BlossomUploader(private val client: () -> OkHttpClient) {

    private class Refused(val code: Int, message: String) : Exception(message)

    /**
     * /media lets the server remove photo metadata, which can include location. Only use /upload,
     * with its own token, if the server has no /media, never after a 401.
     */
    suspend fun uploadMedia(
        server: String,
        body: RequestBody,
        sha256Hex: String,
        mediaAuth: List<String>,
        uploadAuth: suspend () -> List<String>
    ): String = try {
        put(server, "/media", body, sha256Hex, mediaAuth)
    } catch (e: Refused) {
        if (e.code !in NO_ENDPOINT) throw e
        upload(server, body, sha256Hex, uploadAuth())
    }

    /** Straight to /upload, for encrypted files, which media processing would corrupt. */
    fun upload(server: String, body: RequestBody, sha256Hex: String, auth: List<String>): String =
        put(server, "/upload", body, sha256Hex, auth)

    private fun put(server: String, path: String, body: RequestBody, sha256Hex: String, auth: List<String>): String {
        var first: Refused? = null
        for (header in auth) {
            try {
                return putOnce(server.trimEnd('/') + path, body, sha256Hex, header)
            } catch (e: Refused) {
                // Any other answer means the server read the token, so another encoding won't help
                if (e.code !in TOKEN_REFUSED) throw e
                if (first == null) first = e
            }
        }
        throw first ?: IllegalArgumentException("No token to send")
    }

    private fun putOnce(url: String, body: RequestBody, sha256Hex: String, auth: String): String {
        val request = Request.Builder()
            .url(url)
            .put(body)
            .header("Authorization", auth)
            .header("X-SHA-256", sha256Hex)
            .build()
        return client().newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                // HTTP/2 has no status text, so the server's own reason is often all there is
                val reason = response.header("X-Reason")?.trim()?.take(MAX_REASON)?.ifEmpty { null } ?: response.message
                throw Refused(response.code, "${response.code} $reason".trim())
            }
            val answer = Json.parseToJsonElement(LimitedBody.string(response.body, 64 * LimitedBody.KB))
            ((answer as? JsonObject)?.get("url") as? JsonPrimitive)?.content ?: throw Exception("No url in response")
        }
    }

    private companion object {
        val TOKEN_REFUSED = setOf(400, 401)
        val NO_ENDPOINT = setOf(404, 405, 501)
        const val MAX_REASON = 200
    }
}
