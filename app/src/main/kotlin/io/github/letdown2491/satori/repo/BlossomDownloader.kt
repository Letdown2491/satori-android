package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.relay.HttpClientFactory
import io.github.letdown2491.satori.relay.LimitedBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * Downloads a Blossom blob, within one size cap, over the Tor-aware image client. This is the one
 * place a picture is fetched for checking (#82, #83), so a `blossom:` link and a healed link are
 * held to the same limit and the same routing.
 *
 * The client is built per call so a Tor toggle applies to the next fetch without an app restart,
 * and the timeouts leave room for a multi-MB image on a slow server, since a whole blob is
 * downloaded before its hash is checked.
 */
class BlossomDownloader(
    private val client: () -> OkHttpClient = HttpClientFactory::getImageClient,
    private val maxBytes: Long = MAX_PICTURE_BYTES,
) {
    /** Cancelling closes the connection, so a picture scrolled past stops and frees its place. */
    suspend fun download(url: String): ByteArray? = get(url) { response ->
        if (response.isSuccessful) LimitedBody.bytes(response.body, maxBytes) else null
    }

    /** Whether [url] answers with a file rather than an error or a web page. Only asks for its first byte. */
    suspend fun plays(url: String): Boolean = get(url, firstByte = true) { response ->
        val page = response.header("Content-Type").orEmpty().startsWith("text/html", ignoreCase = true)
        response.isSuccessful && !page
    } ?: false

    private suspend fun <R> get(url: String, firstByte: Boolean = false, read: (Response) -> R?): R? = withContext(Dispatchers.IO) {
        val call = runCatching {
            val request = Request.Builder().url(url).get()
            if (firstByte) request.header("Range", "bytes=0-0")
            client().newBuilder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .callTimeout(20, TimeUnit.SECONDS)
                .build()
                .newCall(request.build())
        }.getOrNull() ?: return@withContext null
        // The read below blocks its thread, so something else has to notice the cancellation.
        val watcher = launch { try { awaitCancellation() } finally { call.cancel() } }
        try {
            runCatching {
                call.execute().use(read)
            }.getOrNull()
        } finally {
            watcher.cancel()
        }
    }

    companion object {
        /**
         * As desktop caps a picture: the servers come from the poster's list, and shouldn't make
         * every reader download something huge.
         */
        const val MAX_PICTURE_BYTES = 20L * 1024 * 1024
    }
}
