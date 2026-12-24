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
    /** A web address for [link] that isn't in [except], or null if no server has it. */
    suspend fun stream(link: String, except: Set<String> = emptySet()): String?

    /** The server refused [url] or sent something else, so [stream] looks elsewhere for a while. */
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
        val tried = mutableSetOf<String>()
        repeat(TRIES) {
            val url = find(link, tried) ?: throw last ?: IOException("No server has this file")
            try {
                return upstream.open(spec.withUri(url.toUri()))
            } catch (e: IOException) {
                if (isReleased(e)) throw e
                // Asking past the end isn't the server's fault, and losing the network isn't either.
                val refused = (e as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                if (refused == 416) throw e
                if (refused != null) streams()?.failed(link, url)
                last = e
            }
            upstream.close()
            tried += url
        }
        throw last ?: IOException("No server has this file")
    }

    /** Called on the player's loading thread, which it interrupts when the player is released. */
    private fun find(link: String, except: Set<String>): String? = try {
        runBlocking { streams()?.stream(link, except) }
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw InterruptedIOException().initCause(e)
    }

    /** OkHttp reports the interrupt as this exact type and clears it from the thread. A timeout is a subtype. */
    private fun isReleased(e: IOException): Boolean = Thread.currentThread().isInterrupted ||
        generateSequence<Throwable>(e) { it.cause }.any { it.javaClass == InterruptedIOException::class.java }

    private companion object { const val TRIES = 3 }
}
