package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.relay.HttpClientFactory
import io.github.letdown2491.satori.relay.LimitedBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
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
    private val maxBytes: Long = MAX_PICTURE_BYTES,
) {
    suspend fun download(url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val client = HttpClientFactory.getImageClient().newBuilder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .callTimeout(20, TimeUnit.SECONDS)
                .build()
            client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                if (response.isSuccessful) LimitedBody.bytes(response.body, maxBytes) else null
            }
        }.getOrNull()
    }

    companion object {
        /**
         * As desktop caps a picture: the servers come from the poster's list, and shouldn't make
         * every reader download something huge.
         */
        const val MAX_PICTURE_BYTES = 20L * 1024 * 1024
    }
}
