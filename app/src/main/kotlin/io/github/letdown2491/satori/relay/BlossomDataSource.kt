package io.github.letdown2491.satori.relay

import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import io.github.letdown2491.satori.nostr.BlossomUri
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.io.InterruptedIOException

/** Finds where a `blossom:` video or audio file can be played or downloaded from (#85). */
interface BlossomStreams {
    /** A web address for [link], or null if no server has it. */
    suspend fun stream(link: String): String?

    /** [url] didn't work after all, so the next [stream] looks elsewhere. */
    fun failed(link: String, url: String)
}

/** Lets a player open `blossom:` links, and move on to another server when one stops working. */
@OptIn(UnstableApi::class)
internal class BlossomDataSource(
    private val upstream: DataSource,
    private val streams: () -> BlossomStreams?
) : DataSource by upstream {

    // The defaults of a Java interface aren't delegated.
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun open(spec: DataSpec): Long {
        val link = spec.uri.toString()
        if (!link.startsWith(BlossomUri.SCHEME, ignoreCase = true)) return upstream.open(spec)
        var last: IOException? = null
        repeat(TRIES) {
            val url = find(link) ?: throw last ?: IOException("No server has this file")
            try {
                return upstream.open(spec.withUri(url.toUri()))
            } catch (e: InterruptedIOException) {
                // Too slow to answer, or the player was released.
                if (Thread.currentThread().isInterrupted) throw e
                last = e
            } catch (e: IOException) {
                // Asking past the end isn't the server's fault.
                if ((e as? HttpDataSource.InvalidResponseCodeException)?.responseCode == 416) throw e
                last = e
            }
            upstream.close()
            streams()?.failed(link, url)
        }
        throw last ?: IOException("No server has this file")
    }

    /** Called on the player's loading thread, which it interrupts when the player is released. */
    private fun find(link: String): String? = try {
        runBlocking { streams()?.stream(link) }
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw InterruptedIOException().initCause(e)
    }

    private companion object { const val TRIES = 3 }
}
