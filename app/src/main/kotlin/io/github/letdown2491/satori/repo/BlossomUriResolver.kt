package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.BlossomAddress
import io.github.letdown2491.satori.nostr.BlossomUri
import io.github.letdown2491.satori.relay.BlossomStreams
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Finds the file a BUD-10 `blossom:` link names (#83, #85). It is looked for on the servers that
 * might hold it, on the BUD-01 route (`https://<server>/<sha256>`): the link's own `xs` servers,
 * then the media servers of the people it names with `as`, then the signed-in account's. Each group
 * is only looked up once the one before it has failed.
 */
class BlossomUriResolver(
    private val copies: CheckedCopies,
    /** Someone's media servers, from their kind 10063 list. */
    private val serversOf: suspend (pubkey: String) -> List<String>,
    /** Whether a server has something to play at an address. */
    private val plays: suspend (url: String) -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
    /** The signed-in account's configured Blossom servers, read per resolution. */
    private val accountServers: () -> List<String>,
) : BlossomStreams {
    /** What was found to play, or null for nothing, and when. */
    private val playing = lru<Pair<String?, Long>>(KEPT)

    /** Addresses that stopped working, and when. */
    private val dead = lru<Long>(KEPT)

    /** One search per link at a time, since two players can ask for the same one. */
    private val searching = lru<Mutex>(KEPT)

    /**
     * A picture to load. The link says what the file hashes to, so only bytes that match count, and
     * [copies] keeps those bytes: the loader shows what was checked.
     */
    suspend fun resolve(rawUri: String): String? {
        val uri = BlossomUri.parse(rawUri) ?: return null
        val name = uri.sha256 + (uri.ext?.let { ".$it" } ?: "")
        return copies.find(rawUri, uri.sha256, name) { candidates(uri) }
    }

    /**
     * The web address of a video or audio file, for a player or a download. It is the first server
     * that answers with one. The hash isn't checked, because that takes the whole file and videos
     * are played while they load, as with any other video link.
     */
    override suspend fun stream(link: String, except: Set<String>): String? {
        val uri = BlossomUri.parse(link) ?: return null
        val search = synchronized(searching) { searching.getOrPut(link) { Mutex() } }
        return search.withLock {
            synchronized(playing) { playing[link] }?.let { (url, at) ->
                val fresh = now() - at < if (url != null) FOUND_TTL_MS else MISS_TTL_MS
                if (fresh && url !in except) return url
            }
            val url = candidates(uri).firstOrNull { it !in except && !isDead(it) && plays(it) }
            if (url != null || except.isEmpty()) synchronized(playing) { playing[link] = url to now() }
            url
        }
    }

    override fun failed(link: String, url: String) {
        synchronized(dead) { dead[url] = now() }
        synchronized(playing) { if (playing[link]?.first == url) playing.remove(link) }
    }

    private fun isDead(url: String): Boolean =
        synchronized(dead) { dead[url] }?.let { now() - it < DEAD_TTL_MS } == true

    private fun candidates(uri: BlossomUri): Flow<String> = flow {
        val seen = mutableSetOf<String>()
        suspend fun offer(servers: List<String>) {
            for (server in servers) uri.candidateUrls(server).let { if (seen.add(it)) emit(it) }
        }
        offer(uri.serverHints.distinct().take(MAX_HINTS))
        var left = MAX_AUTHOR_SERVERS
        for (author in uri.authors.distinct().take(MAX_AUTHORS)) {
            val servers = serversOf(author).filter { it.startsWith("https://", ignoreCase = true) }.take(left)
            offer(servers)
            left -= servers.size
            if (left == 0) break
        }
        offer(accountServers())
    }

    companion object {
        /** The most of a link's own servers tried: whoever wrote the post chose them. */
        const val MAX_HINTS = BlossomAddress.MAX_ALTERNATES

        /** The most people whose servers are looked up, and the most of those servers tried. */
        const val MAX_AUTHORS = 2
        const val MAX_AUTHOR_SERVERS = BlossomAddress.MAX_ALTERNATES

        private const val KEPT = 200
        private const val FOUND_TTL_MS = 30 * 60 * 1000L
        private const val MISS_TTL_MS = 60 * 1000L
        private const val DEAD_TTL_MS = 5 * 60 * 1000L
    }
}
